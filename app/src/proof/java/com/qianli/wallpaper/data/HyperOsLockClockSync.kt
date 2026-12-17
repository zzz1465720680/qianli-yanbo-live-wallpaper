package com.qianli.wallpaper.data

import android.content.Context

/** Proof has no HyperOS settings integration, not even a read path. */
@Suppress("UNUSED_PARAMETER")
object HyperOsLockClockSync {
    fun hasPermission(context: Context) = false
    fun sync(context: Context, state: EnvState, settings: InteractionSettings? = null) = false
}
