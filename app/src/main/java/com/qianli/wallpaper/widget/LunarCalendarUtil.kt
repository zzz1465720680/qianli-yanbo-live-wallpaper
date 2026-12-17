package com.qianli.wallpaper.widget

import com.qianli.wallpaper.data.Season
import com.qianli.wallpaper.data.WeatherType
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Self-contained Chinese Lunar Calendar (1900–2100), 24 Solar Terms fallback,
 * and Song-dynasty poetic weather/season captions for the 4x2 widget.
 */
object LunarCalendarUtil {

    data class LunarDate(
        val year: Int,
        val month: Int,
        val day: Int,
        val isLeapMonth: Boolean
    ) {
        fun formatChinese(): String {
            val leapPrefix = if (isLeapMonth) "闰" else ""
            val monthStr = MONTH_NAMES[(month - 1).coerceIn(0, 11)]
            val dayStr = formatLunarDay(day)
            return "农历$leapPrefix${monthStr}月$dayStr"
        }
    }

    // Verified 1900..2100 compact lunar bitmask table (0x10000 = leap 30d, bits 15..4 = months 1..12, bits 3..0 = leap month)
    private val LUNAR_INFO = intArrayOf(
        0x04bd8, 0x04ae0, 0x0a570, 0x054d5, 0x0d260, 0x0d950, 0x16554, 0x056a0, 0x09ad0, 0x055d2,
        0x04ae0, 0x0a5b6, 0x0a4d0, 0x0d250, 0x1d255, 0x0b540, 0x0d6a0, 0x0ada2, 0x095b0, 0x14977,
        0x04970, 0x0a4b0, 0x0b4b5, 0x06a50, 0x06d40, 0x1ab54, 0x02b60, 0x09570, 0x052f2, 0x04970,
        0x06566, 0x0d4a0, 0x0ea50, 0x06e95, 0x05ad0, 0x02b60, 0x186e3, 0x092e0, 0x1c8d7, 0x0c950,
        0x0d4a0, 0x1d8a6, 0x0b550, 0x056a0, 0x1a5b4, 0x025d0, 0x092d0, 0x0d2b2, 0x0a950, 0x0b557,
        0x06ca0, 0x0b550, 0x15355, 0x04da0, 0x0a5b0, 0x14573, 0x052b0, 0x0a9a8, 0x0e950, 0x06aa0,
        0x0aea6, 0x0ab50, 0x04b60, 0x0aae4, 0x0a570, 0x05260, 0x0f263, 0x0d950, 0x05b57, 0x056a0,
        0x096d0, 0x04dd5, 0x04ad0, 0x0a4d0, 0x0d4d4, 0x0d250, 0x0d558, 0x0b540, 0x0b6a0, 0x195a6,
        0x095b0, 0x049b0, 0x0a974, 0x0a4b0, 0x0b27a, 0x06a50, 0x06d40, 0x0af46, 0x0ab60, 0x09570,
        0x04af5, 0x04970, 0x064b0, 0x074a3, 0x0ea50, 0x06b58, 0x055c0, 0x0ab60, 0x096d5, 0x092e0,
        0x0c960, 0x0d954, 0x0d4a0, 0x0da50, 0x07552, 0x056a0, 0x0abb7, 0x025d0, 0x092d0, 0x0cab5,
        0x0a950, 0x0b4a0, 0x0baa4, 0x0ad50, 0x055d9, 0x04ba0, 0x0a5b0, 0x15176, 0x052b0, 0x0a930,
        0x07954, 0x06aa0, 0x0ad50, 0x05b52, 0x04b60, 0x0a6e6, 0x0a4e0, 0x0d260, 0x0ea65, 0x0d530,
        0x05aa0, 0x076a3, 0x096d0, 0x04afb, 0x04ad0, 0x0a4d0, 0x1d0b6, 0x0d250, 0x0d520, 0x0dd45,
        0x0b5a0, 0x056d0, 0x055b2, 0x049b0, 0x0a577, 0x0a4b0, 0x0aa50, 0x1b255, 0x06d20, 0x0ada0,
        0x14b63, 0x09370, 0x049f8, 0x04970, 0x064b0, 0x168a6, 0x0ea50, 0x06b20, 0x1a6c4, 0x0aae0,
        0x0a2e0, 0x0d2e3, 0x0c960, 0x0d557, 0x0d4a0, 0x0da50, 0x05d55, 0x056a0, 0x0a6d0, 0x055d4,
        0x052d0, 0x0a9b8, 0x0a950, 0x0b4a0, 0x0b6a6, 0x0ad50, 0x055a0, 0x0aba4, 0x0a5b0, 0x052b0,
        0x0b273, 0x06930, 0x07337, 0x06aa0, 0x0ad50, 0x14b55, 0x04b60, 0x0a570, 0x054e4, 0x0d160,
        0x0e968, 0x0d520, 0x0daa0, 0x16aa6, 0x056d0, 0x04ae0, 0x0a9d4, 0x0a2d0, 0x0d150, 0x0f252,
        0x0d520
    )

    private val MONTH_NAMES = arrayOf(
        "正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "十一", "腊"
    )

    private val DAY_DIGITS = arrayOf("日", "一", "二", "三", "四", "五", "六", "七", "八", "九", "十")
    private val WEEKDAY_NAMES = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

    private data class TermAnchor(val month: Int, val day: Int, val name: String)

    private val SOLAR_TERMS = listOf(
        TermAnchor(1, 5, "小寒"), TermAnchor(1, 20, "大寒"),
        TermAnchor(2, 4, "立春"), TermAnchor(2, 19, "雨水"),
        TermAnchor(3, 6, "惊蛰"), TermAnchor(3, 21, "春分"),
        TermAnchor(4, 5, "清明"), TermAnchor(4, 20, "谷雨"),
        TermAnchor(5, 5, "立夏"), TermAnchor(5, 21, "小满"),
        TermAnchor(6, 6, "芒种"), TermAnchor(6, 21, "夏至"),
        TermAnchor(7, 7, "小暑"), TermAnchor(7, 23, "大暑"),
        TermAnchor(8, 7, "立秋"), TermAnchor(8, 23, "处暑"),
        TermAnchor(9, 8, "白露"), TermAnchor(9, 23, "秋分"),
        TermAnchor(10, 8, "寒露"), TermAnchor(10, 23, "霜降"),
        TermAnchor(11, 7, "立冬"), TermAnchor(11, 22, "小雪"),
        TermAnchor(12, 7, "大雪"), TermAnchor(12, 22, "冬至")
    )

    private fun leapMonth(year: Int): Int = LUNAR_INFO[year - 1900] and 0xf

    private fun leapDays(year: Int): Int {
        return if (leapMonth(year) != 0) {
            if ((LUNAR_INFO[year - 1900] and 0x10000) != 0) 30 else 29
        } else {
            0
        }
    }

    private fun monthDays(year: Int, month: Int): Int {
        return if ((LUNAR_INFO[year - 1900] and (0x10000 shr month)) != 0) 30 else 29
    }

    private fun yearDays(year: Int): Int {
        var sum = 348
        val info = LUNAR_INFO[year - 1900]
        var mask = 0x8000
        while (mask > 0x8) {
            if ((info and mask) != 0) sum += 1
            mask = mask shr 1
        }
        return sum + leapDays(year)
    }

    fun toLunar(year: Int, month: Int, day: Int): LunarDate {
        val utc = TimeZone.getTimeZone("UTC")
        val baseUtc = GregorianCalendar(utc).apply {
            clear()
            set(1900, Calendar.JANUARY, 31, 12, 0, 0)
        }.timeInMillis
        val targetUtc = GregorianCalendar(utc).apply {
            clear()
            set(year.coerceIn(1900, 2100), month - 1, day, 12, 0, 0)
        }.timeInMillis
        var offset = TimeUnit.MILLISECONDS.toDays(targetUtc - baseUtc).toInt().coerceAtLeast(0)

        var lunarYear = 1900
        while (lunarYear < 2100 && offset > 0) {
            val yd = yearDays(lunarYear)
            if (offset < yd) break
            offset -= yd
            lunarYear++
        }

        val leap = leapMonth(lunarYear)
        var isLeap = false
        var lunarMonth = 1
        while (lunarMonth <= 12) {
            val md = if (leap > 0 && lunarMonth == leap + 1 && !isLeap) {
                lunarMonth--
                isLeap = true
                leapDays(lunarYear)
            } else {
                monthDays(lunarYear, lunarMonth)
            }
            if (offset < md) break
            offset -= md
            if (isLeap && lunarMonth == leap) {
                isLeap = false
            }
            lunarMonth++
        }

        val lunarDay = (offset + 1).coerceIn(1, 30)
        return LunarDate(lunarYear, lunarMonth.coerceIn(1, 12), lunarDay, isLeap)
    }

    fun formatLunarDay(day: Int): String = when {
        day <= 10 -> "初${DAY_DIGITS[day]}"
        day < 20 -> "十${DAY_DIGITS[day - 10]}"
        day == 20 -> "二十"
        day < 30 -> "廿${DAY_DIGITS[day - 20]}"
        else -> "三十"
    }

    fun formatGregorianDate(cal: Calendar): String {
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val week = WEEKDAY_NAMES[(cal.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)]
        return "${month}月${day}日 $week"
    }

    fun formatLunarOnly(cal: Calendar): String {
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        return toLunar(year, month, day).formatChinese()
    }

    fun formatDateAndLunar(cal: Calendar): String {
        return "${formatGregorianDate(cal)} · ${formatLunarOnly(cal)}"
    }

    fun getSolarTerm(cal: Calendar): String {
        val md = (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)
        var active = SOLAR_TERMS.last().name
        for (term in SOLAR_TERMS) {
            if (md >= term.month * 100 + term.day) {
                active = term.name
            }
        }
        return active
    }

    fun seasonSealChar(season: Season): String = when (season) {
        Season.SPRING -> "春"
        Season.SUMMER -> "夏"
        Season.AUTUMN -> "秋"
        Season.WINTER -> "冬"
    }

    fun shortWeatherLabel(weatherType: WeatherType, isNight: Boolean): String = when (weatherType) {
        WeatherType.CLEAR -> if (isNight) "晴夜" else "晴"
        WeatherType.CLOUDY -> "多云"
        WeatherType.FOG -> "轻雾"
        WeatherType.RAIN -> "烟雨"
        WeatherType.THUNDER -> "雷雨"
        WeatherType.SNOW -> "飞雪"
    }

    /**
     * Synthesizes a restrained 4-character Song-style poetic weather caption
     * combining weather, day/night, temperature, and season.
     */
    fun poeticCaption(
        weatherType: WeatherType,
        isNight: Boolean,
        tempC: Float,
        season: Season
    ): String = when (weatherType) {
        WeatherType.CLEAR -> if (isNight) {
            when {
                tempC < 8f -> "霜月清寒"
                season == Season.AUTUMN -> "秋月澄明"
                else -> "月朗风清"
            }
        } else {
            when {
                tempC < 10f -> "晴寒清朗"
                tempC > 26f -> "熏风晴朗"
                season == Season.SPRING -> "春和景明"
                season == Season.AUTUMN -> "秋高气爽"
                else -> "晴岚和煦"
            }
        }

        WeatherType.CLOUDY -> when {
            isNight -> "淡云微月"
            tempC < 10f -> "寒云淡抹"
            tempC > 26f -> "浮云舒卷"
            else -> "云卷青岚"
        }

        WeatherType.FOG -> when {
            tempC < 10f -> "寒烟空蒙"
            isNight -> "夜雾迷津"
            else -> "烟波缥缈"
        }

        WeatherType.RAIN -> when {
            tempC < 10f -> "寒江细雨"
            season == Season.SPRING -> "杏花春雨"
            isNight -> "夜雨清江"
            else -> "烟雨微凉"
        }

        WeatherType.THUNDER -> if (isNight) "夜云惊雷" else "云起听雷"

        WeatherType.SNOW -> if (tempC < 0f) "寒江飞雪" else "轻雪初霁"
    }
}
