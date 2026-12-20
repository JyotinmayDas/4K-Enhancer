package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import com.example.model.HardwareTelemetryMath
import com.example.model.HardwareTelemetrySnapshot
import com.example.model.OfflineHardwareMode
import com.example.model.PerformanceMode
import com.example.model.PipelineWindowMetrics
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Lock-free frame timing recorder populated by [UltraEnhanceGlEffect] (GPU mode) and
 * [OfflineCpuRamVideoProcessor] (CPU/RAM modes) so the HUD overlay displays live FPS,
 * per-frame render time, and real shader/pipeline GPU duty cycle.
 */
object PipelineTelemetryTracker {

    private val totalFrames = AtomicLong(0L)
    private val windowFrames = AtomicInteger(0)
    private val windowDurationUs = AtomicLong(0L)
    private val lastWindowResetMs = AtomicLong(0L)

    @Volatile
    private var activeHardwareMode: OfflineHardwareMode = OfflineHardwareMode.GPU

    @Volatile
    private var activeTargetFps: Int = 30

    fun reset(hardwareMode: OfflineHardwareMode, targetFps: Int) {
        activeHardwareMode = hardwareMode
        activeTargetFps = targetFps.coerceIn(1, 240)
        totalFrames.set(0L)
        windowFrames.set(0)
        windowDurationUs.set(0L)
        lastWindowResetMs.set(SystemClock.elapsedRealtime())
    }

    fun recordFrameProcessed(
        renderDurationUs: Long,
        hardwareMode: OfflineHardwareMode,
        targetFps: Int
    ) {
        activeHardwareMode = hardwareMode
        activeTargetFps = targetFps.coerceIn(1, 240)
        totalFrames.incrementAndGet()
        windowFrames.incrementAndGet()
        windowDurationUs.addAndGet(renderDurationUs.coerceAtLeast(50L))
    }

    fun drainWindowMetrics(): PipelineWindowMetrics {
        val nowMs = SystemClock.elapsedRealtime()
        val prevMs = lastWindowResetMs.getAndSet(nowMs)
        val elapsedMs = if (prevMs > 0L) (nowMs - prevMs).coerceAtLeast(50L) else 650L
        val count = windowFrames.getAndSet(0)
        val sumUs = windowDurationUs.getAndSet(0L)
        val total = totalFrames.get()

        if (count <= 0) {
            return PipelineWindowMetrics(
                framesCompleted = total,
                windowFrames = 0,
                avgFrameTimeMs = null,
                measuredFps = null,
                estimatedGpuDutyPercent = null
            )
        }

        val avgMs = (sumUs.toDouble() / count.toDouble() / 1000.0).toFloat()
        val fps = ((count.toDouble() * 1000.0) / elapsedMs.toDouble()).toFloat()
        val duty = HardwareTelemetryMath.computeGpuDutyPercent(
            avgFrameTimeMs = avgMs,
            targetFps = activeTargetFps,
            hardwareMode = activeHardwareMode
        )

        return PipelineWindowMetrics(
            framesCompleted = total,
            windowFrames = count,
            avgFrameTimeMs = avgMs,
            measuredFps = fps,
            estimatedGpuDutyPercent = duty
        )
    }
}

/**
 * Samples real device hardware metrics with zero extra permissions:
 * - CPU%: `/proc/stat` aggregate delta, with seamless fallback to `Process.getElapsedCpuTime()`
 *   delta normalized across logical cores on SELinux-restricted Android versions.
 * - GPU%: Readable SoC sysfs busy node (`kgsl` / `mali` / `gpu_busy`) when available, otherwise
 *   measured GL/pipeline frame duty cycle reported by [PipelineTelemetryTracker].
 * - Thermals: [ThermalMonitor] (`PowerManager.currentThermalStatus` + `BatteryManager`).
 * - RAM: `ActivityManager.MemoryInfo` + native/JVM heap allocation tracking.
 */
class HardwareTelemetryMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val activityManager =
        appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    private val thermalMonitor = ThermalMonitor(appContext)
    private val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    private var prevSysTotalTicks: Long = -1L
    private var prevSysIdleTicks: Long = -1L
    private var prevProcCpuMs: Long = -1L
    private var prevProcWallMs: Long = -1L
    private var lastCpuPercent: Float? = null
    private var lastGpuPercent: Float? = null
    private var smoothedGpuPercent: Float? = null
    private var lastMeasuredFps: Float? = null
    private var lastAvgFrameMs: Float? = null
    private var procStatReadable: Boolean = true

    fun resetBaselines() {
        prevSysTotalTicks = -1L
        prevSysIdleTicks = -1L
        prevProcCpuMs = -1L
        prevProcWallMs = -1L
        lastCpuPercent = null
        lastGpuPercent = null
        smoothedGpuPercent = null
        lastMeasuredFps = null
        lastAvgFrameMs = null
        procStatReadable = true
        // Prime initial CPU reading so the second tick yields a crisp real delta
        sampleSystemCpuPercent()
        sampleProcessCpuPercent()
    }

    fun sample(
        hardwareMode: OfflineHardwareMode,
        performanceMode: PerformanceMode,
        autoThermalGuard: Boolean,
        powerSaveMode: Boolean,
        workerThreads: Int,
        targetFps: Int
    ): HardwareTelemetrySnapshot {
        val nowMs = SystemClock.elapsedRealtime()

        // 1. Real CPU utilization (/proc/stat or process CPU delta fallback)
        var cpuSource = "APP"
        var cpuPct: Float? = null
        if (procStatReadable) {
            val sysResult = sampleSystemCpuPercent()
            if (sysResult.readable) {
                cpuSource = "SYS"
                cpuPct = sysResult.percent
            } else {
                procStatReadable = false
            }
        }
        if (cpuPct == null && cpuSource != "SYS") {
            cpuPct = sampleProcessCpuPercent()
            cpuSource = "APP"
        }
        val effectiveCpuPct = cpuPct ?: lastCpuPercent
        if (cpuPct != null) {
            lastCpuPercent = cpuPct
        }

        // 2. Real GPU / pipeline utilization
        val sysfsGpu = readSysfsGpuBusyPercent()
        val windowMetrics = PipelineTelemetryTracker.drainWindowMetrics()
        if (windowMetrics.measuredFps != null) {
            lastMeasuredFps = windowMetrics.measuredFps
        }
        if (windowMetrics.avgFrameTimeMs != null) {
            lastAvgFrameMs = windowMetrics.avgFrameTimeMs
        }

        val gpuSource: String
        val rawGpuPct: Float?
        when {
            sysfsGpu != null -> {
                rawGpuPct = sysfsGpu
                gpuSource = "HW"
            }
            windowMetrics.estimatedGpuDutyPercent != null -> {
                rawGpuPct = windowMetrics.estimatedGpuDutyPercent
                gpuSource = if (hardwareMode == OfflineHardwareMode.GPU) "GL" else "ENC"
            }
            else -> {
                rawGpuPct = lastGpuPercent
                gpuSource = if (windowMetrics.framesCompleted > 0L) {
                    if (hardwareMode == OfflineHardwareMode.GPU) "GL" else "ENC"
                } else {
                    "WAIT"
                }
            }
        }
        if (rawGpuPct != null) {
            val prev = smoothedGpuPercent
            smoothedGpuPercent = if (prev == null) rawGpuPct else (prev * 0.35f + rawGpuPct * 0.65f)
            lastGpuPercent = smoothedGpuPercent
        }

        // 3. Real thermal status & battery temperature
        val thermal = thermalMonitor.readSnapshot(
            mode = performanceMode,
            autoThermalGuard = autoThermalGuard,
            powerSaveMode = powerSaveMode
        )

        // 4. Real system & app RAM consumption
        val (ramUsedMb, ramTotalMb, ramAvailMb, appRamMb) = readMemoryStats()
        val ramPct = HardwareTelemetryMath.computeRamUtilizationPercent(ramUsedMb, ramTotalMb)

        return HardwareTelemetrySnapshot(
            cpuPercent = smoothedValue(effectiveCpuPct),
            cpuSourceLabel = cpuSource,
            gpuPercent = smoothedGpuPercent,
            gpuSourceLabel = gpuSource,
            thermalSnapshot = thermal,
            ramUsedMb = ramUsedMb,
            ramTotalMb = ramTotalMb,
            ramAvailableMb = ramAvailMb,
            appRamMb = appRamMb,
            ramUtilizationPercent = ramPct,
            activeCores = cpuCores,
            workerThreads = workerThreads,
            hardwareMode = hardwareMode,
            targetFps = targetFps,
            measuredFps = lastMeasuredFps,
            avgFrameTimeMs = lastAvgFrameMs,
            framesProcessed = windowMetrics.framesCompleted,
            timestampMs = nowMs
        )
    }

    private fun smoothedValue(value: Float?): Float? = value?.coerceIn(0f, 100f)

    private data class CpuReadResult(val readable: Boolean, val percent: Float?)

    private fun sampleSystemCpuPercent(): CpuReadResult {
        return try {
            val file = File("/proc/stat")
            if (!file.canRead()) return CpuReadResult(readable = false, percent = null)
            val line = file.bufferedReader().use { it.readLine() } ?: return CpuReadResult(false, null)
            if (!line.startsWith("cpu ")) return CpuReadResult(false, null)
            val tokens = line.trim().split(Regex("\\s+"))
            if (tokens.size < 5) return CpuReadResult(false, null)

            var total = 0L
            for (i in 1 until tokens.size) {
                total += tokens[i].toLongOrNull() ?: 0L
            }
            val idle = (tokens[4].toLongOrNull() ?: 0L) +
                (tokens.getOrNull(5)?.toLongOrNull() ?: 0L)

            val prevTotal = prevSysTotalTicks
            val prevIdle = prevSysIdleTicks
            prevSysTotalTicks = total
            prevSysIdleTicks = idle

            if (prevTotal <= 0L) {
                CpuReadResult(readable = true, percent = null)
            } else {
                val pct = HardwareTelemetryMath.computeProcStatCpuPercent(
                    prevTotalTicks = prevTotal,
                    prevIdleTicks = prevIdle,
                    currTotalTicks = total,
                    currIdleTicks = idle
                )
                CpuReadResult(readable = true, percent = pct)
            }
        } catch (_: Throwable) {
            CpuReadResult(readable = false, percent = null)
        }
    }

    private fun sampleProcessCpuPercent(): Float? {
        val currCpuMs = runCatching { Process.getElapsedCpuTime() }.getOrDefault(-1L)
        val currWallMs = SystemClock.elapsedRealtime()
        if (currCpuMs < 0L) return null

        val prevCpu = prevProcCpuMs
        val prevWall = prevProcWallMs
        prevProcCpuMs = currCpuMs
        prevProcWallMs = currWallMs

        if (prevCpu < 0L || prevWall <= 0L) return null
        return HardwareTelemetryMath.computeProcessCpuPercent(
            prevCpuMs = prevCpu,
            currCpuMs = currCpuMs,
            prevWallMs = prevWall,
            currWallMs = currWallMs,
            cpuCores = cpuCores
        )
    }

    private fun readSysfsGpuBusyPercent(): Float? {
        for (path in GPU_BUSY_SYSFS_PATHS) {
            val file = File(path)
            if (!file.canRead()) continue
            val parsed = runCatching {
                val text = file.readText().trim()
                val match = GPU_NUM_REGEX.find(text) ?: return@runCatching null
                match.value.toFloatOrNull()?.coerceIn(0f, 100f)
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private data class MemoryStats(
        val usedMb: Long,
        val totalMb: Long,
        val availableMb: Long,
        val appRamMb: Long
    )

    private fun readMemoryStats(): MemoryStats {
        val rt = Runtime.getRuntime()
        val jvmUsedBytes = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
        val nativeUsedBytes = runCatching { Debug.getNativeHeapAllocatedSize() }.getOrDefault(0L)
        val appRamMb = ((jvmUsedBytes + nativeUsedBytes) / BYTES_PER_MB).coerceAtLeast(1L)

        val info = ActivityManager.MemoryInfo()
        val hasSysMem = runCatching {
            activityManager?.getMemoryInfo(info)
            info.totalMem > 0L
        }.getOrDefault(false)

        return if (hasSysMem) {
            val totalMb = (info.totalMem / BYTES_PER_MB).coerceAtLeast(1L)
            val availMb = (info.availMem / BYTES_PER_MB).coerceIn(0L, totalMb)
            val usedMb = (totalMb - availMb).coerceAtLeast(0L)
            MemoryStats(usedMb = usedMb, totalMb = totalMb, availableMb = availMb, appRamMb = appRamMb)
        } else {
            val maxHeapMb = (rt.maxMemory() / BYTES_PER_MB).coerceAtLeast(appRamMb)
            val availMb = (maxHeapMb - appRamMb).coerceAtLeast(0L)
            MemoryStats(usedMb = appRamMb, totalMb = maxHeapMb, availableMb = availMb, appRamMb = appRamMb)
        }
    }

    companion object {
        private const val BYTES_PER_MB = 1024L * 1024L
        private val GPU_NUM_REGEX = Regex("\\d+(?:\\.\\d+)?")
        private val GPU_BUSY_SYSFS_PATHS = listOf(
            "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
            "/sys/class/kgsl/kgsl-3d0/gpubusy",
            "/sys/kernel/gpu/gpu_busy",
            "/sys/devices/platform/mali.0/utilization"
        )
    }
}
