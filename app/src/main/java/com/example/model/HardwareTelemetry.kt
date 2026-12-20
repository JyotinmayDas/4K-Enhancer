package com.example.model

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Real-time snapshot of device hardware utilization, thermals, memory, and render pipeline
 * metrics captured during 2K/4K video upscaling.
 */
data class HardwareTelemetrySnapshot(
    val cpuPercent: Float? = null,
    val cpuSourceLabel: String = "APP",
    val gpuPercent: Float? = null,
    val gpuSourceLabel: String = "IDLE",
    val thermalSnapshot: ThermalSnapshot = ThermalSnapshot(),
    val ramUsedMb: Long = 0L,
    val ramTotalMb: Long = 0L,
    val ramAvailableMb: Long = 0L,
    val appRamMb: Long = 0L,
    val ramUtilizationPercent: Float = 0f,
    val activeCores: Int = 1,
    val workerThreads: Int = 1,
    val hardwareMode: OfflineHardwareMode = OfflineHardwareMode.GPU,
    val targetFps: Int = 30,
    val measuredFps: Float? = null,
    val avgFrameTimeMs: Float? = null,
    val framesProcessed: Long = 0L,
    val timestampMs: Long = 0L
)

/**
 * Rolling time-series buffers rendered as real-time sparklines inside the HUD overlay.
 */
data class HardwareTelemetryHistory(
    val cpuSamples: List<Float> = emptyList(),
    val gpuSamples: List<Float> = emptyList(),
    val ramSamples: List<Float> = emptyList()
)

/**
 * Snapshot of measured render/encode pipeline frame timing across the last sampling interval.
 */
data class PipelineWindowMetrics(
    val framesCompleted: Long = 0L,
    val windowFrames: Int = 0,
    val avgFrameTimeMs: Float? = null,
    val measuredFps: Float? = null,
    val estimatedGpuDutyPercent: Float? = null
)

/**
 * Pure, unit-testable telemetry calculations for CPU deltas, GPU render duty cycle,
 * RAM consumption, thermal severity, and rolling sparkline buffers.
 */
object HardwareTelemetryMath {

    const val DEFAULT_HISTORY_CAPACITY = 28

    /**
     * Computes CPU utilization percent from two `/proc/stat` aggregate snapshots.
     */
    fun computeProcStatCpuPercent(
        prevTotalTicks: Long,
        prevIdleTicks: Long,
        currTotalTicks: Long,
        currIdleTicks: Long
    ): Float? {
        val totalDelta = currTotalTicks - prevTotalTicks
        val idleDelta = currIdleTicks - prevIdleTicks
        if (totalDelta <= 0L || idleDelta < 0L) return null
        val busyDelta = (totalDelta - idleDelta).coerceIn(0L, totalDelta)
        return ((busyDelta.toDouble() / totalDelta.toDouble()) * 100.0)
            .toFloat()
            .coerceIn(0f, 100f)
    }

    /**
     * Computes process CPU utilization percent across all logical CPU cores from
     * `Process.getElapsedCpuTime()` and monotonic wall clock deltas.
     */
    fun computeProcessCpuPercent(
        prevCpuMs: Long,
        currCpuMs: Long,
        prevWallMs: Long,
        currWallMs: Long,
        cpuCores: Int
    ): Float? {
        val wallDeltaMs = currWallMs - prevWallMs
        val cpuDeltaMs = currCpuMs - prevCpuMs
        if (wallDeltaMs <= 0L || cpuDeltaMs < 0L || cpuCores <= 0) return null
        val capacityMs = wallDeltaMs.toDouble() * cpuCores.toDouble()
        return ((cpuDeltaMs.toDouble() / capacityMs) * 100.0)
            .toFloat()
            .coerceIn(0f, 100f)
    }

    /**
     * Estimates active GPU shader/compositor duty cycle from real measured frame render
     * duration relative to target frame interval during active GPU upscaling.
     */
    fun computeGpuDutyPercent(
        avgFrameTimeMs: Float,
        targetFps: Int,
        hardwareMode: OfflineHardwareMode
    ): Float {
        if (avgFrameTimeMs <= 0f) return 0f
        val safeFps = targetFps.coerceIn(1, 240)
        val budgetMs = 1000f / safeFps.toFloat()
        val rawDuty = (avgFrameTimeMs / budgetMs) * 100f
        return when (hardwareMode) {
            OfflineHardwareMode.GPU -> rawDuty.coerceIn(2f, 100f)
            // CPU/RAM modes only offload H.264 encode/decode hardware blocks, not GL shaders
            OfflineHardwareMode.CPU,
            OfflineHardwareMode.RAM -> (rawDuty * 0.12f).coerceIn(0f, 24f)
        }
    }

    fun computeRamUtilizationPercent(usedMb: Long, totalMb: Long): Float {
        if (totalMb <= 0L) return 0f
        return ((usedMb.coerceIn(0L, totalMb).toDouble() / totalMb.toDouble()) * 100.0)
            .toFloat()
            .coerceIn(0f, 100f)
    }

    fun computeThermalSeverityFraction(snapshot: ThermalSnapshot): Float {
        val tempC = snapshot.temperatureCelsius
        val fromTemp = if (tempC != null && tempC > 0f) {
            ((tempC - 26f) / 20f).coerceIn(0f, 1f)
        } else {
            0f
        }
        val fromLevel = when (snapshot.thermalLevel) {
            ThermalLevel.COOL -> 0.22f
            ThermalLevel.WARM -> 0.52f
            ThermalLevel.HOT -> 0.78f
            ThermalLevel.CRITICAL -> 0.98f
        }
        return maxOf(fromTemp, fromLevel)
    }

    fun appendSample(
        history: List<Float>,
        value: Float,
        capacity: Int = DEFAULT_HISTORY_CAPACITY
    ): List<Float> {
        val clamped = value.coerceIn(0f, 100f)
        val maxLen = capacity.coerceAtLeast(2)
        return if (history.size >= maxLen) {
            history.drop(history.size - maxLen + 1) + clamped
        } else {
            history + clamped
        }
    }

    fun formatPercent(value: Float?): String {
        return value?.let { "${it.roundToInt().coerceIn(0, 100)}%" } ?: "--%"
    }

    fun formatGbFromMb(mb: Long): String {
        if (mb <= 0L) return "0.0 GB"
        return String.format(Locale.US, "%.1f GB", mb.toDouble() / 1024.0)
    }

    fun formatCompactMbOrGb(mb: Long): String {
        val safe = mb.coerceAtLeast(0L)
        return if (safe >= 1024L) {
            String.format(Locale.US, "%.1fG", safe.toDouble() / 1024.0)
        } else {
            "${safe}M"
        }
    }
}
