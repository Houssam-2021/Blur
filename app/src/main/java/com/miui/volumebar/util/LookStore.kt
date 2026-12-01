package com.miui.volumebar.util

import android.content.Context

/** Which look the volume bar uses: Blurify's own frosted look (the default) or glass. */
object LookStore {
    private const val PREFS = "look"
    private const val KEY_LIQUID = "liquid"
    private const val KEY_REALTIME = "realtime"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun glass(context: Context): Boolean = prefs(context).getBoolean(KEY_LIQUID, false)

    fun setGlass(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_LIQUID, value).apply()
    }

    /**
     * Real-time glass: the glass bends and tints what is behind the bar. Needs the screenshot of Android 11
     * and newer. Always on by default from Android 13, where the graphics chip does it; on Android 11 and 12
     * it is offered as a switch because the processor does the work there.
     */
    fun realtime(context: Context): Boolean =
        prefs(context).getBoolean(KEY_REALTIME, android.os.Build.VERSION.SDK_INT >= 33)

    fun setRealtime(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_REALTIME, value).apply()
    }
}
