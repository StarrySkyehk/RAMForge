package com.starryskyehk.ramforge.models

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppearanceMode(val rawValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    val localizationKey: String get() = "settings.appearance.$rawValue"

    companion object {
        fun fromRaw(raw: String?): AppearanceMode =
            entries.firstOrNull { it.rawValue == raw } ?: DARK
    }
}

enum class DashboardDensity(val rawValue: String) {
    SIMPLE("simple"),
    FULL("full");

    val localizationKey: String get() = "dashboard.density.$rawValue"

    companion object {
        fun fromRaw(raw: String?): DashboardDensity =
            entries.firstOrNull { it.rawValue == raw } ?: FULL
    }
}

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("ramforge_prefs", Context.MODE_PRIVATE)

    private val _appearanceMode = MutableStateFlow(AppearanceMode.fromRaw(prefs.getString(KEY_APPEARANCE, null)))
    val appearanceMode: StateFlow<AppearanceMode> = _appearanceMode.asStateFlow()

    private val _dashboardDensity = MutableStateFlow(DashboardDensity.fromRaw(prefs.getString(KEY_DENSITY, null)))
    val dashboardDensity: StateFlow<DashboardDensity> = _dashboardDensity.asStateFlow()

    private val _samplingInterval = MutableStateFlow(
        prefs.getFloat(KEY_SAMPLING, 0.5f).toDouble().let { if (it > 0.0) it else 0.5 }
    )
    val samplingInterval: StateFlow<Double> = _samplingInterval.asStateFlow()

    private val _keepScreenAwake = MutableStateFlow(prefs.getBoolean(KEY_KEEP_AWAKE, true))
    val keepScreenAwake: StateFlow<Boolean> = _keepScreenAwake.asStateFlow()

    private val _cumulativeOOMCount = MutableStateFlow(prefs.getInt(KEY_OOM_COUNT, 0))
    val cumulativeOOMCount: StateFlow<Int> = _cumulativeOOMCount.asStateFlow()

    private val _lastOOMFootprintMB = MutableStateFlow(prefs.getFloat(KEY_LAST_OOM_MB, 0f).toDouble())
    val lastOOMFootprintMB: StateFlow<Double> = _lastOOMFootprintMB.asStateFlow()

    fun setAppearanceMode(mode: AppearanceMode) {
        prefs.edit().putString(KEY_APPEARANCE, mode.rawValue).apply()
        _appearanceMode.value = mode
    }

    fun setDashboardDensity(density: DashboardDensity) {
        prefs.edit().putString(KEY_DENSITY, density.rawValue).apply()
        _dashboardDensity.value = density
    }

    fun setSamplingInterval(interval: Double) {
        prefs.edit().putFloat(KEY_SAMPLING, interval.toFloat()).apply()
        _samplingInterval.value = interval
    }

    fun setKeepScreenAwake(awake: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_AWAKE, awake).apply()
        _keepScreenAwake.value = awake
    }

    fun recordOOMCrash(footprintMB: Double) {
        val nextCount = _cumulativeOOMCount.value + 1
        prefs.edit()
            .putInt(KEY_OOM_COUNT, nextCount)
            .putFloat(KEY_LAST_OOM_MB, footprintMB.toFloat())
            .apply()
        _cumulativeOOMCount.value = nextCount
        _lastOOMFootprintMB.value = footprintMB
    }

    fun resetOOMStats() {
        prefs.edit()
            .putInt(KEY_OOM_COUNT, 0)
            .putFloat(KEY_LAST_OOM_MB, 0f)
            .apply()
        _cumulativeOOMCount.value = 0
        _lastOOMFootprintMB.value = 0.0
    }

    companion object {
        private const val KEY_APPEARANCE = "ramforge.settings.appearance"
        private const val KEY_DENSITY = "ramforge.settings.density"
        private const val KEY_SAMPLING = "ramforge.settings.samplingInterval"
        private const val KEY_KEEP_AWAKE = "ramforge.settings.keepScreenAwake"
        private const val KEY_OOM_COUNT = "ramforge.stats.oomCount"
        private const val KEY_LAST_OOM_MB = "ramforge.stats.lastOOMFootprintMB"
    }
}
