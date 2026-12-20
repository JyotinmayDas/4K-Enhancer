package com.example.engine

import android.os.Process
import com.example.model.ProcessingPowerProfile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Enforces bounded worker thread counts and lowered OS background thread priorities
 * across all off-main video processing tasks (clarity analysis, single-frame GPU preview,
 * container remuxing, and GL shader pipeline threads) to prevent thermal throttling.
 */
object ProcessingThrottleController {

    private data class PoolKey(
        val threadCount: Int,
        val nicePriority: Int,
        val javaPriority: Int
    )

    private val threadIdCounter = AtomicInteger(1)
    private val dispatcherCache = ConcurrentHashMap<PoolKey, CoroutineDispatcher>()

    /**
     * Returns a bounded [CoroutineDispatcher] capped strictly to [profile.workerThreadCount]
     * threads, where every worker thread runs at [profile.threadNicePriority] and
     * [profile.javaThreadPriority].
     */
    fun dispatcherFor(profile: ProcessingPowerProfile): CoroutineDispatcher {
        val key = PoolKey(
            threadCount = profile.workerThreadCount.coerceAtLeast(1),
            nicePriority = profile.threadNicePriority,
            javaPriority = profile.javaThreadPriority.coerceIn(Thread.MIN_PRIORITY, Thread.MAX_PRIORITY)
        )
        return dispatcherCache.computeIfAbsent(key) { poolKey ->
            val executor = Executors.newFixedThreadPool(poolKey.threadCount) { runnable ->
                Thread(
                    {
                        runCatching { Process.setThreadPriority(poolKey.nicePriority) }
                        runnable.run()
                    },
                    "UltraEnhance-Worker-${poolKey.threadCount}T-P${poolKey.nicePriority}-${threadIdCounter.getAndIncrement()}"
                ).apply {
                    isDaemon = true
                    priority = poolKey.javaPriority
                }
            }
            executor.asCoroutineDispatcher()
        }
    }

    /**
     * Executes [block] on the power-throttled background worker pool matching [profile].
     */
    suspend fun <T> runBackgroundTask(
        profile: ProcessingPowerProfile,
        block: suspend () -> T
    ): T = withContext(dispatcherFor(profile)) {
        applyCurrentThreadPriority(profile)
        block()
    }

    /**
     * Applies the OS Linux nice level ([Process.setThreadPriority]) and JVM thread priority
     * to the currently executing worker thread (such as Media3's GL frame processor thread).
     */
    fun applyCurrentThreadPriority(profile: ProcessingPowerProfile) {
        runCatching {
            Process.setThreadPriority(profile.threadNicePriority)
        }
        runCatching {
            Thread.currentThread().priority = profile.javaThreadPriority
                .coerceIn(Thread.MIN_PRIORITY, Thread.MAX_PRIORITY)
        }
    }
}
