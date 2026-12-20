package com.example.engine

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.example.model.PerformanceMode
import com.example.model.ThermalLevel
import com.example.model.ThermalSnapshot

/**
 * Reads real device thermal state via Android PowerManager (API 29+) and BatteryManager
 * battery temperature sensor (API 24+, zero permissions) to pace GPU/CPU frame throughput
 * and prevent overheating.
 */
class ThermalMonitor(private val context: Context) {

    private val powerManager: PowerManager? =
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    fun readSnapshot(
        mode: PerformanceMode,
        autoThermalGuard: Boolean,
        powerSaveMode: Boolean = false
    ): ThermalSnapshot {
        val tempC = readBatteryTemperatureCelsius()
        val level = resolveThermalLevel(tempC)
        val cooldownMs = computeFrameCooldownMs(mode, autoThermalGuard, level, powerSaveMode)
        val isThrottling = cooldownMs > 0L || powerSaveMode || mode != PerformanceMode.MAX_SPEED
        return ThermalSnapshot(
            temperatureCelsius = tempC,
            thermalLevel = level,
            activeCooldownMs = cooldownMs,
            isActivelyThrottling = isThrottling
        )
    }

    fun computeFrameCooldownMs(
        mode: PerformanceMode,
        autoThermalGuard: Boolean,
        level: ThermalLevel,
        powerSaveMode: Boolean = false
    ): Long {
        val effectiveBaseMs = if (powerSaveMode) {
            maxOf(
                when (mode) {
                    PerformanceMode.MAX_SPEED -> 0L
                    PerformanceMode.BALANCED -> 0L
                    PerformanceMode.ECO_COOL -> 18L
                },
                16L
            ) + com.example.model.ProcessingPowerProfile.POWER_SAVE_EXTRA_COOLDOWN_MS
        } else {
            when (mode) {
                PerformanceMode.MAX_SPEED -> 0L
                PerformanceMode.BALANCED -> 0L
                PerformanceMode.ECO_COOL -> 18L
            }
        }
        if (!autoThermalGuard) return effectiveBaseMs

        val thermalBonusMs = when (level) {
            ThermalLevel.COOL -> 0L
            ThermalLevel.WARM -> if (powerSaveMode || mode == PerformanceMode.ECO_COOL) 10L else 0L
            ThermalLevel.HOT -> if (mode == PerformanceMode.MAX_SPEED) 18L else 36L
            ThermalLevel.CRITICAL -> 80L
        }
        return effectiveBaseMs + thermalBonusMs
    }

    private fun readBatteryTemperatureCelsius(): Float? {
        return runCatching {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                ?: Int.MIN_VALUE
            if (tenths != Int.MIN_VALUE && tenths > 0) {
                tenths / 10f
            } else {
                null
            }
        }.getOrNull()
    }

    private fun resolveThermalLevel(tempC: Float?): ThermalLevel {
        var levelFromOs = ThermalLevel.COOL
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
            levelFromOs = when (powerManager.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> ThermalLevel.COOL
                PowerManager.THERMAL_STATUS_LIGHT -> ThermalLevel.WARM
                PowerManager.THERMAL_STATUS_MODERATE -> ThermalLevel.HOT
                PowerManager.THERMAL_STATUS_SEVERE,
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalLevel.CRITICAL
                else -> ThermalLevel.COOL
            }
        }

        val levelFromBattery = when {
            tempC == null -> ThermalLevel.COOL
            tempC >= 43.5f -> ThermalLevel.CRITICAL
            tempC >= 40.0f -> ThermalLevel.HOT
            tempC >= 37.0f -> ThermalLevel.WARM
            else -> ThermalLevel.COOL
        }

        return if (levelFromOs.ordinal >= levelFromBattery.ordinal) levelFromOs else levelFromBattery
    }
}
