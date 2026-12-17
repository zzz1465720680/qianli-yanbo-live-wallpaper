package com.qianli.wallpaper.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.qianli.wallpaper.data.EnvState
import com.qianli.wallpaper.night.NightPlan
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Renders the V2 Museum-Grade Frameless Song-Colophon (无框宋韵题跋风) 4x2 widget
 * onto a crisp, Binder-safe (<1 MB) transparent ARGB_8888 Bitmap:
 *
 * - Printed-onto-silk finish: ZERO glow, ZERO halo, ZERO drop shadow, ZERO seal bevel/border.
 * - Clean domain separation:
 *     LEFT  = TIME ONLY (SemiBold Noto Serif HH:mm / Gregorian Date / Lunar Date)
 *     RIGHT = PLACE + WEATHER (Song Woodblock Monoline Icon + SemiBold Temp / City·Weather / Poetic Phrase)
 *     SEAL  = SOLAR TERM (Flat solid cinnabar #B23A2B square 白文印 with vertical 2-char solar term e.g. 大/雪)
 */
object QianliWidgetRenderer {

    private const val DESIGN_W = 1080f
    private const val DESIGN_H = 480f

    @Volatile
    private var cachedSerifSemiBold: Typeface? = null

    @Volatile
    private var cachedSongRegular: Typeface? = null

    @Volatile
    private var cachedSansRegular: Typeface? = null

    @Volatile
    private var cachedSealBold: Typeface? = null

    private fun resolveSerifSemiBold(): Typeface {
        cachedSerifSemiBold?.let { return it }
        // Substantial SemiBold (600) Noto Serif — warm, authoritative, zero hairline OLED breakup
        val resolved = runCatching { Typeface.create(Typeface.SERIF, 600, false) }
            .getOrElse { Typeface.create(Typeface.SERIF, Typeface.BOLD) }
        cachedSerifSemiBold = resolved
        return resolved
    }

    private fun resolveSongRegular(): Typeface {
        cachedSongRegular?.let { return it }
        val resolved = runCatching { Typeface.create(Typeface.SERIF, 400, false) }
            .getOrDefault(Typeface.SERIF)
        cachedSongRegular = resolved
        return resolved
    }

    private fun resolveSansRegular(): Typeface {
        cachedSansRegular?.let { return it }
        // Maps natively to MiSans Regular on HyperOS 3.0
        val resolved = runCatching { Typeface.create("sans-serif", Typeface.NORMAL) }
            .getOrDefault(Typeface.SANS_SERIF)
        cachedSansRegular = resolved
        return resolved
    }

    private fun resolveSealBold(): Typeface {
        cachedSealBold?.let { return it }
        val resolved = runCatching { Typeface.create(Typeface.SERIF, 700, false) }
            .getOrElse { Typeface.create(Typeface.SERIF, Typeface.BOLD) }
        cachedSealBold = resolved
        return resolved
    }

    /**
     * Renders the transparent widget Bitmap sized safely under 1 MB IPC budget (~720x320 ARGB_8888 = 921 KB)
     * so HyperOS 3.0 / Android 16 RemoteViews never reject or OOM the widget host.
     */
    @JvmOverloads
    fun render(
        state: EnvState,
        calendar: Calendar = Calendar.getInstance(),
        targetWidthPx: Int = 720,
        targetHeightPx: Int = 320,
        nightMooring: Boolean = false
    ): Bitmap {
        val outW = targetWidthPx.coerceIn(480, 760)
        val outH = targetHeightPx.coerceIn(220, 350)
        val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.TRANSPARENT)

        val scale = minOf(outW / DESIGN_W, outH / DESIGN_H)
        val dx = (outW - DESIGN_W * scale) * 0.5f
        val dy = (outH - DESIGN_H * scale) * 0.5f

        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scale, scale)
        runCatching {
            drawCanonicalLayout(canvas, state, calendar, nightMooring && !state.isPreviewMode)
        }.onFailure {
            val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                textSize = 140f
                color = Color.rgb(31, 43, 45)
            }
            val (hh, mm) = resolveTimeStrings(state, calendar)
            canvas.drawText("$hh:$mm", 56f, 250f, fallbackPaint)
        }
        canvas.restore()

        return bitmap
    }

    private fun drawCanonicalLayout(canvas: Canvas, state: EnvState, calendar: Calendar, nightMooring: Boolean) {
        val isNight = state.isNight
        val isDarkSky = state.useLightInk

        // Printed-onto-silk palette: Day #1F2B2D | Night 月白 #EDE6D6 (ZERO glow / shadow!)
        val inkR = if (!isDarkSky) 31 else 237
        val inkG = if (!isDarkSky) 43 else 230
        val inkB = if (!isDarkSky) 45 else 214

        val c100 = Color.argb(255, inkR, inkG, inkB)
        val label = Color.argb(236, inkR, inkG, inkB)
        val secondary = Color.argb(200, inkR, inkG, inkB)
        val c14 = Color.argb(36, inkR, inkG, inkB)

        val (hhStr, mmStr) = resolveTimeStrings(state, calendar)
        val dateStr = LunarCalendarUtil.formatGregorianDate(calendar)
        val lunarStr = LunarCalendarUtil.formatLunarOnly(calendar)
        val city = state.cityName.ifBlank { "福州" }
        val shortWeather = LunarCalendarUtil.shortWeatherLabel(state.weatherType, isNight)
        val weatherText = when {
            state.isPreviewMode -> "试景 · $shortWeather"
            !state.hasWeather -> "待同步"
            state.isOldReading() -> "上次 · $shortWeather"
            else -> shortWeather
        }
        val cityWeatherStr = "$city · $weatherText"
        val verse = if (nightMooring) NightPlan.caption(calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)) else null
        val poemStr = verse ?: if (!state.hasWeather) "静候天时" else LunarCalendarUtil.poeticCaption(state.weatherType, isNight, state.temperatureC, state.season)
        val solarTerm = state.solarTerm.ifBlank { LunarCalendarUtil.getSolarTerm(calendar) }

        // =========================================================================
        // 1. LEFT ZONE (TIME ONLY): SemiBold Noto Serif HH:mm, Date, Lunar
        // =========================================================================
        val baseT = 210f // Cap height ~158px (~0.33H)
        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = resolveSerifSemiBold()
            textSize = baseT
            color = c100
            fontFeatureSettings = "tnum, lnum"
            letterSpacing = -0.01f
        }
        val xTime = 46f
        val colonSpace = 52f
        val maxTimeRight = 592f
        val rawTimeW = timePaint.measureText(hhStr) + colonSpace + timePaint.measureText(mmStr)
        if (xTime + rawTimeW > maxTimeRight) {
            val fitScale = (maxTimeRight - xTime) / rawTimeW.coerceAtLeast(1f)
            timePaint.textSize = (baseT * fitScale).coerceAtLeast(156f)
        }
        val effectiveT = timePaint.textSize
        val hhBounds = Rect()
        timePaint.getTextBounds(hhStr, 0, hhStr.length, hhBounds)
        val baselineTime = 242f
        canvas.drawText(hhStr, xTime, baselineTime, timePaint)

        // Optical circular colon dots (diameter ≈ digit stem width ~15.6px -> radius 7.8px)
        val hhAdv = timePaint.measureText(hhStr)
        val midY = baselineTime + (hhBounds.top + hhBounds.bottom) * 0.5f
        val colonX = xTime + hhAdv + colonSpace * 0.5f
        val dotRadius = (effectiveT * 0.037f).coerceIn(6.2f, 8.2f)
        val dotSpread = (hhBounds.height() * 0.21f).coerceIn(24f, 34f)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = c100
        }
        canvas.drawCircle(colonX, midY - dotSpread, dotRadius, dotPaint)
        canvas.drawCircle(colonX, midY + dotSpread, dotRadius, dotPaint)

        val xMm = xTime + hhAdv + colonSpace
        canvas.drawText(mmStr, xMm, baselineTime, timePaint)

        // Align both columns on shared baselines. Do not add a card over the sky.
        val primaryRow = 324f
        val secondaryRow = 388f
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = resolveSongRegular()
            textLocale = Locale.SIMPLIFIED_CHINESE
            textSize = 42f
            color = label
            letterSpacing = 0.03f
        }
        canvas.drawText(dateStr, 52f, primaryRow, datePaint)

        // Lunar date
        val lunarPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = resolveSongRegular()
            textLocale = Locale.SIMPLIFIED_CHINESE
            textSize = 36f
            color = secondary
            letterSpacing = 0.04f
        }
        canvas.drawText(lunarStr, 52f, secondaryRow, lunarPaint)

        // =========================================================================
        // 2. CENTER DIVIDER: Crisp 1.5px (~1px at 720x320), 14% alpha, 22% top/bottom inset
        // =========================================================================
        val xDiv = 620f
        val insetY = DESIGN_H * 0.22f
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            color = c14
        }
        canvas.drawLine(xDiv, insetY, xDiv, DESIGN_H - insetY, divPaint)

        // =========================================================================
        // 3. RIGHT ZONE (PLACE + WEATHER + FLAT SOLAR-TERM SEAL)
        // =========================================================================
        val tempInt = state.temperatureC.roundToInt()
        val tempStr = if (state.hasWeather) tempInt.toString() else "—"
        val tempBaseSize = 112f
        val tempPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = resolveSerifSemiBold()
            textSize = if (tempStr.length >= 3) tempBaseSize * 0.86f else tempBaseSize
            color = c100
            fontFeatureSettings = "tnum, lnum"
        }
        val tempBounds = Rect()
        tempPaint.getTextBounds(tempStr, 0, tempStr.length, tempBounds)
        val tempCapH = tempBounds.height().toFloat().coerceAtLeast(64f)

        // Song Woodblock Monoline icon: live area (20/24) matches temp digit cap height
        val iconSize = (tempCapH * 1.24f).coerceIn(82f, 102f)
        val iconX = 658f
        val iconY = midY - iconSize * 0.5f
        if (state.hasWeather) InkWeatherIconDrawer.draw(
            canvas = canvas,
            bounds = RectF(iconX, iconY, iconX + iconSize, iconY + iconSize),
            weatherType = state.weatherType,
            isNight = isNight,
            isDarkSky = isDarkSky
        )

        // Temperature placed right of icon with 0.25x gap, optically centered to icon
        val tx = iconX + iconSize + iconSize * 0.25f
        val iconCenterY = iconY + iconSize * 0.5f
        val tempBaseline = iconCenterY - (tempBounds.top + tempBounds.bottom) * 0.5f
        canvas.drawText(tempStr, tx, tempBaseline, tempPaint)

        // Refined small superscript ° ring (proportionate, crisp monoline)
        val degRadius = 8.0f
        val degX = tx + tempPaint.measureText(tempStr) + 12f
        val degY = tempBaseline + tempBounds.top + 10f
        val degPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.0f
            color = c100
        }
        if (state.hasWeather) canvas.drawCircle(degX, degY, degRadius, degPaint)

        // Location has the full weather column even for longer city names.
        val cityWeatherPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = resolveSansRegular()
            textLocale = Locale.SIMPLIFIED_CHINESE
            textSize = 42f
            color = label
            letterSpacing = 0.04f
        }
        val maxRightW = 1034f - iconX
        val cwW = cityWeatherPaint.measureText(cityWeatherStr)
        if (cwW > maxRightW) {
            cityWeatherPaint.textSize = (cityWeatherPaint.textSize * (maxRightW / cwW)).coerceAtLeast(24f)
        }
        // Keep the weather and its source visible even for long international city names.
        val place = if (cityWeatherPaint.measureText(cityWeatherStr) <= maxRightW) cityWeatherStr else {
            val suffix = "… · $weatherText"
            val room = (maxRightW - cityWeatherPaint.measureText(suffix)).coerceAtLeast(0f)
            val n = cityWeatherPaint.breakText(city, true, room, null)
            city.take(n).trimEnd { it.isHighSurrogate() } + suffix
        }
        canvas.drawText(place, iconX, primaryRow, cityWeatherPaint)

        // Four-character caption and solar-term seal
        val poemPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = resolveSongRegular()
            textLocale = Locale.SIMPLIFIED_CHINESE
            textSize = 36f
            color = secondary
            letterSpacing = 0.16f
        }
        canvas.drawText(poemStr, iconX, secondaryRow, poemPaint)

        // Bottom Row Right: Flattened Solar-Term Seal (solid cinnabar #B23A2B @ 90%, 2dp radius, vertical 2-char 白文印)
        val sealSize = (tempBaseSize * 0.62f).coerceIn(58f, 68f)
        drawFlatSolarTermSeal(canvas, 962f, 336f, sealSize, solarTerm)
    }

    private fun resolveTimeStrings(state: EnvState, cal: Calendar): Pair<String, String> {
        return if (state.isPreviewMode) {
            val wrapped = ((state.hourFloat % 24f) + 24f) % 24f
            val totalMin = (wrapped * 60f).roundToInt() % 1440
            val hh = totalMin / 60
            val mm = totalMin % 60
            String.format(Locale.US, "%02d", hh) to String.format(Locale.US, "%02d", mm)
        } else {
            val hh = cal.get(Calendar.HOUR_OF_DAY)
            val mm = cal.get(Calendar.MINUTE)
            String.format(Locale.US, "%02d", hh) to String.format(Locale.US, "%02d", mm)
        }
    }

    /**
     * Flattened solid cinnabar #B23A2B (90% alpha) square seal with 2dp radius (~6px on 1080 canvas),
     * ZERO gradient, ZERO border, ZERO bevel, ZERO drop shadow, and vertically stacked white NotoSerifCJK Bold solar term.
     */
    private fun drawFlatSolarTermSeal(
        canvas: Canvas,
        x: Float,
        y: Float,
        size: Float,
        solarTerm: String
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(230, 178, 58, 43) // #B23A2B at 90%
        }
        canvas.drawRoundRect(RectF(x, y, x + size, y + size), 6f, 6f, bgPaint)

        val chars = solarTerm.trim().take(2)
        if (chars.isEmpty()) return

        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = resolveSealBold()
            textLocale = Locale.SIMPLIFIED_CHINESE
            textSize = size * if (chars.length >= 2) 0.42f else 0.56f
            color = Color.argb(248, 250, 247, 240)
            textAlign = Paint.Align.CENTER
        }
        val cx = x + size * 0.5f
        val bounds = Rect()
        if (chars.length == 2) {
            val topChar = chars.substring(0, 1)
            val botChar = chars.substring(1, 2)
            glyphPaint.getTextBounds(topChar, 0, 1, bounds)
            val topCy = y + size * 0.28f - (bounds.top + bounds.bottom) * 0.5f
            canvas.drawText(topChar, cx, topCy, glyphPaint)

            glyphPaint.getTextBounds(botChar, 0, 1, bounds)
            val botCy = y + size * 0.72f - (bounds.top + bounds.bottom) * 0.5f
            canvas.drawText(botChar, cx, botCy, glyphPaint)
        } else {
            glyphPaint.getTextBounds(chars, 0, 1, bounds)
            val cy = y + size * 0.5f - (bounds.top + bounds.bottom) * 0.5f
            canvas.drawText(chars, cx, cy, glyphPaint)
        }
    }

    fun buildAccessibilitySummary(state: EnvState, calendar: Calendar = Calendar.getInstance()): String {
        val (hh, mm) = resolveTimeStrings(state, calendar)
        val dateLunar = LunarCalendarUtil.formatDateAndLunar(calendar)
        val city = state.cityName.ifBlank { "福州" }
        val isNight = state.isNight
        val shortW = LunarCalendarUtil.shortWeatherLabel(state.weatherType, isNight)
        val term = state.solarTerm.ifBlank { LunarCalendarUtil.getSolarTerm(calendar) }
        if (!state.hasWeather) return "$hh:$mm，$dateLunar，$city 天气待同步，节气$term"
        val source = when {
            state.isPreviewMode -> "试景，"
            state.isOldReading() -> "上次记录，"
            else -> ""
        }
        return "$source$hh:$mm，$dateLunar，$city $shortW ${state.temperatureC.roundToInt()}度，节气$term"
    }
}
