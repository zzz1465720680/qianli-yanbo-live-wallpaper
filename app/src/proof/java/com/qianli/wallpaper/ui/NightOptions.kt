package com.qianli.wallpaper.ui

import android.widget.LinearLayout
import android.widget.TextView

/** Deliberately no permission prompts, device administration, notifications, or alarms. */
@Suppress("UNUSED_PARAMETER")
internal object NightOptions {
    fun sync(activity: MainActivity) = Unit
    fun openUsageSettings(activity: MainActivity) = Unit
    fun populate(
        activity: MainActivity,
        nightStatus: TextView,
        nightActions: LinearLayout,
        refreshNight: Runnable,
        action: (String, () -> Unit) -> Unit
    ) = Unit
}
