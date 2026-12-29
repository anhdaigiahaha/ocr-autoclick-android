package com.ocrautoclick.data

import android.content.Context
import android.content.SharedPreferences

class AppSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var activeScriptId: String?
        get() = prefs.getString(KEY_ACTIVE_SCRIPT, null)
        set(value) = prefs.edit().putString(KEY_ACTIVE_SCRIPT, value).apply()

    var ocrThreads: Int
        get() = prefs.getInt(KEY_OCR_THREADS, 4).coerceIn(1, 8)
        set(value) = prefs.edit().putInt(KEY_OCR_THREADS, value.coerceIn(1, 8)).apply()

    var detMaxSide: Int
        get() = prefs.getInt(KEY_DET_MAX_SIDE, 960).coerceIn(320, 1600)
        set(value) = prefs.edit().putInt(KEY_DET_MAX_SIDE, value.coerceIn(320, 1600)).apply()

    var pollIntervalMs: Long
        get() = prefs.getLong(KEY_POLL_INTERVAL_MS, 450L).coerceIn(150L, 5000L)
        set(value) = prefs.edit().putLong(KEY_POLL_INTERVAL_MS, value.coerceIn(150L, 5000L)).apply()

    var randomOffsetPx: Int
        get() = prefs.getInt(KEY_RANDOM_OFFSET_PX, 4).coerceIn(0, 40)
        set(value) = prefs.edit().putInt(KEY_RANDOM_OFFSET_PX, value.coerceIn(0, 40)).apply()

    var showTapIndicator: Boolean
        get() = prefs.getBoolean(KEY_SHOW_TAP_INDICATOR, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_TAP_INDICATOR, value).apply()

    var volumeDownEmergencyStop: Boolean
        get() = prefs.getBoolean(KEY_VOLUME_STOP, true)
        set(value) = prefs.edit().putBoolean(KEY_VOLUME_STOP, value).apply()

    var useCustomModel: Boolean
        get() = prefs.getBoolean(KEY_USE_CUSTOM_MODEL, false)
        set(value) = prefs.edit().putBoolean(KEY_USE_CUSTOM_MODEL, value).apply()

    companion object {
        private const val PREFS_NAME = "ocr_autoclick_settings"
        private const val KEY_ACTIVE_SCRIPT = "active_script_id"
        private const val KEY_OCR_THREADS = "ocr_threads"
        private const val KEY_DET_MAX_SIDE = "det_max_side"
        private const val KEY_POLL_INTERVAL_MS = "poll_interval_ms"
        private const val KEY_RANDOM_OFFSET_PX = "random_offset_px"
        private const val KEY_SHOW_TAP_INDICATOR = "show_tap_indicator"
        private const val KEY_VOLUME_STOP = "volume_down_emergency_stop"
        private const val KEY_USE_CUSTOM_MODEL = "use_custom_model"
    }
}
