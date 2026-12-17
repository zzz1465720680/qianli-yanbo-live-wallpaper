package com.qianli.wallpaper.widget

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.qianli.wallpaper.data.WeatherType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Contemporary "Song Woodblock Monoline" (宋版木刻单线) 7-state Oriental Weather Icon Suite.
 *
 * Strict Graphic Grammar:
 * - 24x24 canonical viewport (20-unit live area), 1.5-unit monoline stroke, round caps & joins.
 * - ZERO gradients, ZERO blur, ZERO drop shadow; strictly flat graphic strokes with ONE restrained
 *   accent element per icon so every glyph feels woodblock-printed onto Song silk.
 * - Day palette: line #2E3B3D, warm cinnabar #C0533A, celadon #6F9C90.
 * - Night palette: line #EAE3D3 (月白), warm ochre-gold #D9B872 (赭金), celadon #8FB8AC.
 */
object InkWeatherIconDrawer {

    private val DAY_LINE = Color.rgb(46, 59, 61)        // #2E3B3D
    private val DAY_WARM = Color.rgb(192, 83, 58)       // #C0533A cinnabar
    private val DAY_CELADON = Color.rgb(111, 156, 144)  // #6F9C90 celadon

    private val NIGHT_LINE = Color.rgb(234, 227, 211)    // #EAE3D3 月白
    private val NIGHT_WARM = Color.rgb(217, 184, 114)    // #D9B872 赭金
    private val NIGHT_CELADON = Color.rgb(143, 184, 172) // #8FB8AC celadon

    fun draw(
        canvas: Canvas,
        bounds: RectF,
        weatherType: WeatherType,
        isNight: Boolean,
        isDarkSky: Boolean
    ) {
        val size = min(bounds.width(), bounds.height())
        if (size <= 1f) return
        val u = size / 24f
        val ox = bounds.centerX() - size * 0.5f
        val oy = bounds.centerY() - size * 0.5f

        val lineCol = if (!isDarkSky) DAY_LINE else NIGHT_LINE
        val warmCol = if (!isDarkSky) DAY_WARM else NIGHT_WARM
        val celadonCol = if (!isDarkSky) DAY_CELADON else NIGHT_CELADON

        canvas.save()
        canvas.translate(ox, oy)
        when (weatherType) {
            WeatherType.CLEAR -> {
                if (isNight) drawClearNight(canvas, u, lineCol, warmCol)
                else drawClearDay(canvas, u, lineCol, warmCol)
            }
            WeatherType.CLOUDY -> drawCloudy(canvas, u, lineCol, celadonCol, showDayPeek = !isNight && !isDarkSky)
            WeatherType.FOG -> drawFog(canvas, u, lineCol, celadonCol)
            WeatherType.RAIN -> drawRain(canvas, u, lineCol, celadonCol)
            WeatherType.THUNDER -> drawThunder(canvas, u, lineCol, warmCol)
            WeatherType.SNOW -> drawSnow(canvas, u, lineCol, celadonCol)
        }
        canvas.restore()
    }

    private fun strokePaint(color: Int, widthPx: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = widthPx
        this.color = color
    }

    private fun fillPaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    /**
     * CLEAR DAY: Solid accent disc r=4 at (12,12) + open ink ring r=7.5 (240° sweep, upper-right gap).
     */
    private fun drawClearDay(canvas: Canvas, u: Float, lineCol: Int, warmCol: Int) {
        canvas.drawCircle(12f * u, 12f * u, 4.0f * u, fillPaint(warmCol))
        val ringRect = RectF((12f - 7.5f) * u, (12f - 7.5f) * u, (12f + 7.5f) * u, (12f + 7.5f) * u)
        // Screen coords: 15° -> 255° clockwise leaves 120° open gap centered at upper-right (315°)
        canvas.drawArc(ringRect, 15f, 240f, false, strokePaint(lineCol, 1.5f * u))
    }

    /**
     * CLEAR NIGHT: Stroked crescent outline (r=7 at (11,12.5) minus r=6 at (14.6,9.6))
     * + filled 4-point accent star diamond (3x3) at (19,5).
     */
    private fun drawClearNight(canvas: Canvas, u: Float, lineCol: Int, warmCol: Int) {
        val c1x = 11.0
        val c1y = 12.5
        val r1 = 7.0
        val c2x = 14.6
        val c2y = 9.6
        val r2 = 6.0

        val dx = c2x - c1x
        val dy = c2y - c1y
        val dist = hypot(dx, dy)
        val a = (r1 * r1 - r2 * r2 + dist * dist) / (2.0 * dist)
        val h = sqrt(max(0.0, r1 * r1 - a * a))
        val px = c1x + a * dx / dist
        val py = c1y + a * dy / dist
        val i1x = px + h * (-dy / dist)
        val i1y = py + h * (dx / dist)
        val i2x = px - h * (-dy / dist)
        val i2y = py - h * (dx / dist)

        var a1Start = Math.toDegrees(atan2(i1y - c1y, i1x - c1x))
        var a1End = Math.toDegrees(atan2(i2y - c1y, i2x - c1x))
        if (a1End <= a1Start) a1End += 360.0

        var a2Start = Math.toDegrees(atan2(i2y - c2y, i2x - c2x))
        val a2End = Math.toDegrees(atan2(i1y - c2y, i1x - c2x))
        if (a2Start < a2End) a2Start += 360.0

        val path = Path()
        val rect1 = RectF(((c1x - r1) * u).toFloat(), ((c1y - r1) * u).toFloat(), ((c1x + r1) * u).toFloat(), ((c1y + r1) * u).toFloat())
        val rect2 = RectF(((c2x - r2) * u).toFloat(), ((c2y - r2) * u).toFloat(), ((c2x + r2) * u).toFloat(), ((c2y + r2) * u).toFloat())
        path.arcTo(rect1, a1Start.toFloat(), (a1End - a1Start).toFloat(), true)
        path.arcTo(rect2, a2Start.toFloat(), -(a2Start - a2End).toFloat(), false)
        path.close()
        canvas.drawPath(path, strokePaint(lineCol, 1.5f * u))

        // 4-point accent star diamond at (19, 5)
        val sx = 19.0f * u
        val sy = 5.0f * u
        val ro = 1.85f * u
        val ri = 0.55f * u
        val star = Path().apply {
            moveTo(sx, sy - ro)
            lineTo(sx + ri, sy - ri)
            lineTo(sx + ro, sy)
            lineTo(sx + ri, sy + ri)
            lineTo(sx, sy + ro)
            lineTo(sx - ri, sy + ri)
            lineTo(sx - ro, sy)
            lineTo(sx - ri, sy - ri)
            close()
        }
        canvas.drawPath(star, fillPaint(warmCol))
    }

    /**
     * CLOUDY: Monoline Xiangyun (祥云) cloud contour + left scroll curl;
     * Day adds a subtle celadon peeking arc behind the upper-right shoulder.
     */
    private fun drawCloudy(canvas: Canvas, u: Float, lineCol: Int, celadonCol: Int, showDayPeek: Boolean) {
        if (showDayPeek) {
            val r = 2.6f * u
            val cx = 17.4f * u
            val cy = 11.2f * u
            canvas.drawArc(
                RectF(cx - r, cy - r, cx + r, cy + r),
                205f, 165f, false,
                strokePaint(celadonCol, 1.5f * u)
            )
        }
        drawXiangyunCloud(canvas, u, scaleGeom = 1.0f, baseY = 18.0f, strokeWidth = 1.5f * u, color = lineCol)
    }

    /**
     * FOG (远山 bands): Three atmospheric-perspective strokes at 100% / 65% / 40% alpha
     * + celadon scroll curl r=1.5 at the left end of the middle band.
     */
    private fun drawFog(canvas: Canvas, u: Float, lineCol: Int, celadonCol: Int) {
        val sw = 1.5f * u
        val r = Color.red(lineCol)
        val g = Color.green(lineCol)
        val b = Color.blue(lineCol)

        canvas.drawLine(6f * u, 9f * u, 20f * u, 9f * u, strokePaint(Color.argb(255, r, g, b), sw))
        canvas.drawLine(3f * u, 13f * u, 17f * u, 13f * u, strokePaint(Color.argb(166, r, g, b), sw))
        canvas.drawLine(7f * u, 17f * u, 19f * u, 17f * u, strokePaint(Color.argb(102, r, g, b), sw))

        val curl = Path().apply {
            moveTo(3f * u, 13f * u)
            appendSvgArc(this, 3.0, 13.0, 1.5, 1.5, largeArc = true, sweep = true, dx = 1.5, dy = -1.5, u = u.toDouble())
        }
        canvas.drawPath(curl, strokePaint(celadonCol, sw))
    }

    /**
     * RAIN: Scaled 0.8x Xiangyun cloud (baseline y=13) + three 15°-slanted celadon rain dashes.
     */
    private fun drawRain(canvas: Canvas, u: Float, lineCol: Int, celadonCol: Int) {
        val sw = 1.5f * u
        drawXiangyunCloud(canvas, u, scaleGeom = 0.8f, baseY = 13.0f, strokeWidth = sw, color = lineCol)
        val rp = strokePaint(celadonCol, sw)
        canvas.drawLine(8.5f * u, 15.5f * u, 7.5f * u, 19.5f * u, rp)
        canvas.drawLine(12.5f * u, 15.5f * u, 11.3f * u, 20.5f * u, rp)
        canvas.drawLine(16.5f * u, 15.5f * u, 15.5f * u, 19.5f * u, rp)
    }

    /**
     * THUNDER: Scaled 0.8x Xiangyun cloud + stroked accent zigzag (cinnabar day / 赭金 night)
     * + one crisp ink rain dash at left.
     */
    private fun drawThunder(canvas: Canvas, u: Float, lineCol: Int, warmCol: Int) {
        val sw = 1.5f * u
        drawXiangyunCloud(canvas, u, scaleGeom = 0.8f, baseY = 13.0f, strokeWidth = sw, color = lineCol)
        val bolt = Path().apply {
            moveTo(13.0f * u, 14.0f * u)
            lineTo(10.6f * u, 18.0f * u)
            lineTo(13.4f * u, 18.0f * u)
            lineTo(11.0f * u, 22.5f * u)
        }
        canvas.drawPath(bolt, strokePaint(warmCol, sw))
        canvas.drawLine(7.8f * u, 15.5f * u, 6.8f * u, 19.5f * u, strokePaint(lineCol, sw))
    }

    /**
     * SNOW: Scaled 0.8x Xiangyun cloud + three 6-arm asterisks (0°/60°/120°, r=1.65)
     * with middle asterisk in accent celadon.
     */
    private fun drawSnow(canvas: Canvas, u: Float, lineCol: Int, celadonCol: Int) {
        val sw = 1.5f * u
        drawXiangyunCloud(canvas, u, scaleGeom = 0.8f, baseY = 13.0f, strokeWidth = sw, color = lineCol)
        val snowSw = 1.25f * u
        drawAsterisk(canvas, 8.0f * u, 17.0f * u, 1.65f * u, strokePaint(lineCol, snowSw))
        drawAsterisk(canvas, 16.0f * u, 17.0f * u, 1.65f * u, strokePaint(lineCol, snowSw))
        drawAsterisk(canvas, 12.0f * u, 20.5f * u, 1.65f * u, strokePaint(celadonCol, snowSw))
    }

    private fun drawAsterisk(canvas: Canvas, cx: Float, cy: Float, r: Float, paint: Paint) {
        for (k in 0..2) {
            val rad = k * PI / 3.0
            val dx = (cos(rad) * r).toFloat()
            val dy = (sin(rad) * r).toFloat()
            canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, paint)
        }
    }

    /**
     * Draws the monoline Xiangyun (祥云) cloud using exact #38 SVG path primitives:
     * - Base:    M3 18 H21
     * - Curl:    M3 18 a1.7 1.7 0 1 1 1.7 -1.7
     * - Contour: M6 18 a3 3 0 0 1 3.2 -3 a4.6 4.6 0 0 1 8.7 1.1 a2.3 2.3 0 0 1 2.1 1.9
     */
    private fun drawXiangyunCloud(
        canvas: Canvas,
        u: Float,
        scaleGeom: Float,
        baseY: Float,
        strokeWidth: Float,
        color: Int
    ) {
        val paint = strokePaint(color, strokeWidth)

        fun mapX(x: Double): Double = 12.0 + (x - 12.0) * scaleGeom
        fun mapY(y: Double): Double = baseY + (y - 18.0) * scaleGeom

        // Base horizontal stroke
        canvas.drawLine(
            (mapX(3.0) * u).toFloat(), (mapY(18.0) * u).toFloat(),
            (mapX(21.0) * u).toFloat(), (mapY(18.0) * u).toFloat(),
            paint
        )

        // Left xiangyun scroll curl
        val curlPath = Path().apply {
            moveTo((mapX(3.0) * u).toFloat(), (mapY(18.0) * u).toFloat())
            appendSvgArc(
                this,
                mapX(3.0), mapY(18.0),
                1.7 * scaleGeom, 1.7 * scaleGeom,
                largeArc = true, sweep = true,
                dx = 1.7 * scaleGeom, dy = -1.7 * scaleGeom,
                u = u.toDouble()
            )
        }
        canvas.drawPath(curlPath, paint)

        // Upper 3-lobe organic cloud contour
        val contourPath = Path().apply {
            moveTo((mapX(6.0) * u).toFloat(), (mapY(18.0) * u).toFloat())
            appendSvgArc(
                this,
                mapX(6.0), mapY(18.0),
                3.0 * scaleGeom, 3.0 * scaleGeom,
                largeArc = false, sweep = true,
                dx = 3.2 * scaleGeom, dy = -3.0 * scaleGeom,
                u = u.toDouble()
            )
            appendSvgArc(
                this,
                mapX(9.2), mapY(15.0),
                4.6 * scaleGeom, 4.6 * scaleGeom,
                largeArc = false, sweep = true,
                dx = 8.7 * scaleGeom, dy = 1.1 * scaleGeom,
                u = u.toDouble()
            )
            appendSvgArc(
                this,
                mapX(17.9), mapY(16.1),
                2.3 * scaleGeom, 2.3 * scaleGeom,
                largeArc = false, sweep = true,
                dx = 2.1 * scaleGeom, dy = 1.9 * scaleGeom,
                u = u.toDouble()
            )
        }
        canvas.drawPath(contourPath, paint)
    }

    /**
     * Exact W3C SVG elliptical arc parameterization appended to Android Path.
     */
    private fun appendSvgArc(
        path: Path,
        x0: Double,
        y0: Double,
        rxIn: Double,
        ryIn: Double,
        largeArc: Boolean,
        sweep: Boolean,
        dx: Double,
        dy: Double,
        u: Double,
        steps: Int = 32
    ) {
        val x1 = x0 + dx
        val y1 = y0 + dy
        var rx = abs(rxIn)
        var ry = abs(ryIn)
        if (rx < 1e-6 || ry < 1e-6) {
            path.lineTo((x1 * u).toFloat(), (y1 * u).toFloat())
            return
        }
        val dx2 = (x0 - x1) * 0.5
        val dy2 = (y0 - y1) * 0.5
        val lam = (dx2 * dx2) / (rx * rx) + (dy2 * dy2) / (ry * ry)
        if (lam > 1.0) {
            val s = sqrt(lam)
            rx *= s
            ry *= s
        }
        val rx2 = rx * rx
        val ry2 = ry * ry
        val num = max(0.0, rx2 * ry2 - rx2 * dy2 * dy2 - ry2 * dx2 * dx2)
        val den = rx2 * dy2 * dy2 + ry2 * dx2 * dx2
        var coef = if (den > 1e-12) sqrt(num / den) else 0.0
        if (largeArc == sweep) coef = -coef
        val cxp = coef * (rx * dy2 / ry)
        val cyp = coef * (-ry * dx2 / rx)
        val cx = cxp + (x0 + x1) * 0.5
        val cy = cyp + (y0 + y1) * 0.5

        fun vecAngle(ux: Double, uy: Double, vx: Double, vy: Double): Double {
            val dot = ux * vx + uy * vy
            val mag = max(1e-12, hypot(ux, uy) * hypot(vx, vy))
            var ang = acos((dot / mag).coerceIn(-1.0, 1.0))
            if (ux * vy - uy * vx < 0.0) ang = -ang
            return ang
        }

        val ux = (dx2 - cxp) / rx
        val uy = (dy2 - cyp) / ry
        val vx = (-dx2 - cxp) / rx
        val vy = (-dy2 - cyp) / ry
        val theta1 = vecAngle(1.0, 0.0, ux, uy)
        var dTheta = vecAngle(ux, uy, vx, vy)
        if (!sweep && dTheta > 0.0) dTheta -= 2.0 * PI
        else if (sweep && dTheta < 0.0) dTheta += 2.0 * PI

        for (i in 1..steps) {
            val t = theta1 + dTheta * (i.toDouble() / steps)
            val px = (cx + rx * cos(t)) * u
            val py = (cy + ry * sin(t)) * u
            path.lineTo(px.toFloat(), py.toFloat())
        }
    }
}
