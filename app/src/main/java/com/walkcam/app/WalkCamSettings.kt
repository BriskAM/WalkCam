package com.walkcam.app

import android.content.Context

class WalkCamSettings(context: Context) {
    private val prefs = context.getSharedPreferences("walkcam_prefs", Context.MODE_PRIVATE)

    var straightToPip: Boolean
        get() = prefs.getBoolean(KEY_STRAIGHT_TO_PIP, false)
        set(value) = prefs.edit().putBoolean(KEY_STRAIGHT_TO_PIP, value).apply()

    var batterySaver: Boolean
        get() = prefs.getBoolean(KEY_BATTERY_SAVER, true)
        set(value) = prefs.edit().putBoolean(KEY_BATTERY_SAVER, value).apply()

    var pipAutoRotate: Boolean
        get() = prefs.getBoolean(KEY_PIP_AUTO_ROTATE, true)
        set(value) = prefs.edit().putBoolean(KEY_PIP_AUTO_ROTATE, value).apply()

    var pipAspect: PipAspectOption
        get() {
            val name = prefs.getString(KEY_PIP_ASPECT, PipAspectOption.PORTRAIT_3_4.name)
            return PipAspectOption.entries.firstOrNull { it.name == name }
                ?: PipAspectOption.PORTRAIT_3_4
        }
        set(value) = prefs.edit().putString(KEY_PIP_ASPECT, value.name).apply()

    companion object {
        private const val KEY_STRAIGHT_TO_PIP = "straight_to_pip"
        private const val KEY_BATTERY_SAVER = "battery_saver"
        private const val KEY_PIP_ASPECT = "pip_aspect"
        private const val KEY_PIP_AUTO_ROTATE = "pip_auto_rotate"
    }
}
