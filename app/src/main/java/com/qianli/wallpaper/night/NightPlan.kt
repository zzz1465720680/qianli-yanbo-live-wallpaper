package com.qianli.wallpaper.night

import java.time.LocalTime
import java.time.ZonedDateTime

/** Phone-local wall time. No dependencies on the weather city or the preview slider. */
object NightPlan {
    const val END = 6 * 60 + 30
    const val DIM = 23 * 60 + 30
    const val VERSE = 23 * 60 + 45
    const val FIVE = 23 * 60 + 55
    const val ONE = 23 * 60 + 59
    const val LOCK = 0
    val daily = listOf(FIVE, ONE, LOCK, END)

    fun next(now: ZonedDateTime, minute: Int): ZonedDateTime {
        val time = LocalTime.of(minute / 60, minute % 60)
        val today = now.toLocalDate()
        val at = today.atTime(time).atZone(now.zone)
        return if (at.isAfter(now)) at else today.plusDays(1).atTime(time).atZone(now.zone)
    }

    fun minute(now: ZonedDateTime) = now.hour * 60 + now.minute

    fun caption(minute: Int): String? = when (minute) {
        in VERSE until 1440 -> "夜深宜眠"
        in 0 until END -> "且听江眠"
        else -> null
    }

    fun quiet(hour: Float): Float {
        val m = hour * 60f
        return when {
            m >= DIM -> (m - DIM) / 30f
            m < END -> (END - m) / 30f
            else -> 0f
        }.coerceIn(0f, 1f)
    }

    // Suppress delayed pre-sleep notices and stale alarms after travel or deep sleep.
    fun current(event: Int, minute: Int) = when (event) {
        FIVE, ONE -> event == minute
        LOCK -> minute in 0..4
        else -> false
    }
}
