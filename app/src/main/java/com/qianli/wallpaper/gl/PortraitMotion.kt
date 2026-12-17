package com.qianli.wallpaper.gl

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Page and lock are independent. A screen-off event must never forget the home page. */
class PortraitMotion {
    data class Pose(val page: Float, val home: Float, val moving: Boolean) {
        val scroll: Float get() = 0.5f + (page - 0.5f) * home

        /** Centres measured on the 2960 × 2712 scroll. Keep the far pagoda inside the right crop. */
        fun crop(aspect: Float, artAspect: Float, zoom: Float, tiltX: Float, tiltY: Float): Crop {
            val height = 1f / (1.035f - 0.035f * home + 0.025f * zoom)
            val width = (height * aspect / artAspect).coerceIn(0.12f, 0.98f)
            // Keep the boat left of the launcher's centred page dots at ~76% screen height.
            val margin = min(0.5f, width * 0.5f + 0.012f)
            val left = max(0.202f + width * 0.174f, margin)
            val right = min(1f - margin, max(0.64f + width * 0.245f, 0.948f - width * 0.5f))
            val lock = 0.565f.coerceIn(left, right)
            val cx = lock + (left + (right - left) * page - lock) * home
            val cy = 0.5f - 0.022f * (1f - home) - 0.010f * home * (1f - page)
            return Crop(
                (cx + tiltX * 0.010f).coerceIn(width * 0.5f, 1f - width * 0.5f),
                min(cy + tiltY * 0.006f, 1f - height * 0.5f),
                width, height
            )
        }
    }

    data class Crop(val x: Float, val y: Float, val width: Float, val height: Float) {
        fun u(screenX: Float) = (x + (screenX - 0.5f) * width).coerceIn(0.001f, 0.999f)
        fun v(screenY: Float) = (y + (screenY - 0.5f) * height).coerceIn(0.001f, 0.999f)
    }

    private var page = 0f
    private var destination = 0f
    private var from = 0f
    private var settleTime = 0f
    private var duration = 0f
    private var home = 1f
    private var unlockTime = UNLOCK_SECONDS
    private var unlockFrom = 1f

    @Synchronized
    fun move(pos: Float, immediate: Boolean = false, settle: Boolean = false) {
        destination = pos.coerceIn(0f, 1f)
        settleTime = 0f
        duration = 0f
        if (immediate || home == 0f) {
            page = destination
        } else if (settle) {
            from = page
            duration = 0.13f + 0.23f * sqrt(abs(destination - from))
        }
    }

    @Synchronized
    fun setLock(locked: Boolean, immediate: Boolean) {
        if (locked || immediate) {
            home = if (locked) 0f else 1f
            unlockTime = UNLOCK_SECONDS
            page = destination
            duration = 0f
        } else if (home < 1f && unlockTime >= UNLOCK_SECONDS) {
            unlockFrom = home
            unlockTime = 0f
        }
    }

    @Synchronized
    fun advance(dt: Float): Pose {
        if (unlockTime < UNLOCK_SECONDS) {
            unlockTime = min(UNLOCK_SECONDS, unlockTime + dt)
            val t = unlockTime / UNLOCK_SECONDS
            home = unlockFrom + (1f - unlockFrom) * t * t * (3f - 2f * t)
        }
        if (duration > 0f) {
            settleTime = min(duration, settleTime + dt)
            val remaining = 1f - settleTime / duration
            page = destination + (from - destination) * remaining * remaining * remaining
            if (settleTime >= duration) duration = 0f
        } else {
            page += (destination - page) * (1f - exp(-dt * 38f))
        }
        if (abs(page - destination) < 0.0002f) page = destination
        return Pose(page, home, unlockTime < UNLOCK_SECONDS || page != destination)
    }

    companion object {
        private const val UNLOCK_SECONDS = 0.68f

        fun drag(page: Float, dx: Float, width: Float): Float =
            (page - dx / (width.coerceAtLeast(1f) * 0.87f)).coerceIn(0f, 1f)

        fun release(page: Float, dx: Float, vx: Float, width: Float, slop: Float): Float {
            val flick = abs(dx) >= slop * 1.25f && abs(vx) >= width * 0.32f && vx * dx > 0f
            if (abs(dx) < max(width * 0.085f, slop * 2f) && !flick) return page
            return if (dx < 0f) 1f else 0f
        }
    }
}
