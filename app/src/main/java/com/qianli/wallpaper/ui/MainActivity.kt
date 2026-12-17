package com.qianli.wallpaper.ui

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.app.admin.DevicePolicyManager
import android.net.Uri
import android.provider.Settings
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.view.VelocityTracker
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.qianli.wallpaper.QianliWallpaperService
import com.qianli.wallpaper.data.CityOption
import com.qianli.wallpaper.data.EnvRepository
import com.qianli.wallpaper.data.EnvState
import com.qianli.wallpaper.data.HyperOsLockClockSync
import com.qianli.wallpaper.data.InteractionSettings
import com.qianli.wallpaper.data.Season
import com.qianli.wallpaper.data.WeatherType
import com.qianli.wallpaper.gl.PortraitMotion
import com.qianli.wallpaper.gl.ScrollSceneRenderer
import com.qianli.wallpaper.night.NightScheduler
import com.qianli.wallpaper.widget.QianliWeatherWidgetProvider
import com.qianli.wallpaper.widget.QianliWidgetRenderer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Song-Silk Companion Preview Studio for 《千里烟波 · 青绿水墨长卷》.
 * Programmatic Material/Song-editorial UI — zero XML bloat, razor-sharp 520dpi layout.
 */
class MainActivity : AppCompatActivity(), EnvRepository.Listener {

    private companion object {
        val COL_SILK_BG = Color.parseColor("#F3EFE6")
        val COL_CARD_BG = Color.parseColor("#FAF7F0")
        val COL_BORDER = Color.parseColor("#E0D7C6")
        val COL_INK = Color.parseColor("#1E2B2E")
        val COL_INK_MUTED = Color.parseColor("#637070")
        val COL_CELADON = Color.parseColor("#4C756D")
        val COL_CELADON_SOFT = Color.parseColor("#E2ECE8")
        val COL_VERMILION = Color.parseColor("#B24A3B")
    }

    private lateinit var glView: GLSurfaceView
    private lateinit var renderer: ScrollSceneRenderer

    private var envState: EnvState = EnvState()
    private var settings: InteractionSettings = InteractionSettings()

    // UI references
    private lateinit var statusBanner: TextView
    private lateinit var liveSummaryText: TextView
    private lateinit var modeLiveChip: TextView
    private lateinit var modePreviewChip: TextView
    private lateinit var previewWidget: ImageView
    private lateinit var previewClock: TextView
    private lateinit var previewHint: TextView
    private lateinit var nightStatus: TextView
    private lateinit var nightActions: LinearLayout
    private lateinit var nightControls: LinearLayout
    private val refreshNight = Runnable { updateNightActions() }
    private lateinit var lockButton: TextView
    private lateinit var leftButton: TextView
    private lateinit var rightButton: TextView
    private lateinit var previewControlsBox: LinearLayout
    private lateinit var hourLabel: TextView
    private lateinit var hourSeek: SeekBar
    private lateinit var tempLabel: TextView
    private lateinit var tempSeek: SeekBar
    private val weatherChips = LinkedHashMap<WeatherType, TextView>()
    private val seasonChips = LinkedHashMap<Season, TextView>()

    private var previewScrollPos = 0.0f
    private var previewLocked = false
    private var suppressSeekCallback = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        envState = EnvRepository.load(this)
        settings = EnvRepository.loadSettings(this)
        renderer = ScrollSceneRenderer(this).apply {
            updateEnv(envState)
            updateSettings(settings)
            setLockState(locked = false, immediate = true)
            setScrollTarget(0.0f, immediate = true)
        }

        setContentView(buildRootView())
        if (settings.nightMooring) NightScheduler.sync(this)
        EnvRepository.addListener(this)
        refreshUiFromState()
        refreshSystemStatusBanner()

        // Immediately fetch live Fuzhou (or selected city) weather if cache is stale or widget requested refresh
        if (intent?.getBooleanExtra("extra_refresh_weather", false) == true) {
            EnvRepository.requestImmediateRefresh(this)
        } else {
            EnvRepository.refreshIfStale(this, maxAgeMs = 30L * 60_000L)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("extra_refresh_weather", false)) {
            EnvRepository.requestImmediateRefresh(this)
        }
    }

    override fun onResume() {
        super.onResume()
        glView.onResume()
        envState = EnvRepository.load(this)
        settings = EnvRepository.loadSettings(this)
        renderer.updateEnv(envState)
        renderer.updateSettings(settings)
        refreshUiFromState()
        refreshSystemStatusBanner()
        updateNightActions()
    }

    override fun onPause() {
        glView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        nightActions.removeCallbacks(refreshNight)
        renderer.onPoseChanged = null
        EnvRepository.removeListener(this)
        super.onDestroy()
    }

    override fun onEnvChanged(state: EnvState) {
        runOnUiThread {
            envState = state
            renderer.updateEnv(state)
            refreshUiFromState()
        }
    }

    override fun onSettingsChanged(settings: InteractionSettings) {
        runOnUiThread {
            this.settings = settings
            renderer.updateSettings(settings)
            refreshSystemStatusBanner()
        }
    }

    // =========================================================================
    // UI Construction (Song-Silk Editorial Studio)
    // =========================================================================
    @SuppressLint("ClickableViewAccessibility")
    private fun buildRootView(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(COL_SILK_BG)
            isVerticalScrollBarEnabled = false
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(46), dp(18), dp(36))
        }

        // 1. Editorial Header with Vermilion Seal
        root.addView(buildHeaderRow())

        // 2. Live Interactive GL Preview Stage (2-Screen Swipe + Lock->Home Demo + Tap Water Ripples)
        root.addView(buildPreviewStageCard(), marginTop(14))

        // 3. Primary Actions: Apply Wallpaper + Pin 4x2 Widget
        root.addView(buildPrimaryActionsRow(), marginTop(12))

        // 4. HyperOS Status / Lockscreen Hint Banner
        statusBanner = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(COL_INK_MUTED)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = roundedBox(COL_CARD_BG, COL_BORDER, 12)
        }
        root.addView(statusBanner, marginTop(10))
        root.addView(buildNightCard(), marginTop(14))

        // 5. Mode Card: Live City (Fuzhou) vs 4D Preview Studio
        root.addView(buildEnvironmentStudioCard(), marginTop(14))

        // 6. 雅致微交互 Interaction Toggles Card
        root.addView(buildInteractionCard(), marginTop(14))

        scroll.addView(root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        return scroll
    }

    private fun buildHeaderRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val title = TextView(this).apply {
            text = "千里烟波"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setTextColor(COL_INK)
            typeface = Typeface.SERIF
            letterSpacing = 0.14f
        }
        val subtitle = TextView(this).apply {
            text = "青绿山水长卷 · 随天色与四季流转"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(COL_INK_MUTED)
            setPadding(0, dp(2), 0, 0)
        }
        titleCol.addView(title)
        titleCol.addView(subtitle)

        // Small Song vermilion seal square
        val seal = TextView(this).apply {
            text = "烟波"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(Color.WHITE)
            typeface = Typeface.SERIF
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = roundedBox(COL_VERMILION, COL_VERMILION, 6)
        }

        row.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(seal)
        return row
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildPreviewStageCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = roundedBox(COL_CARD_BG, COL_BORDER, 20)
        }
        // Match the actual portrait display. Keep labels and controls outside the composition.
        val bounds = windowManager.currentWindowMetrics.bounds
        val ratio = bounds.width().toFloat() / bounds.height().coerceAtLeast(1)
        val width = minOf((bounds.width() * 0.48f).roundToInt(), (dp(418) * ratio).roundToInt())
        val height = (width / ratio).roundToInt()
        val stage = FrameLayout(this).apply {
            background = roundedBox(COL_INK, COL_INK, 13)
            clipToOutline = true
        }
        card.addView(stage, LinearLayout.LayoutParams(width, height))
        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        stage.addView(glView, FrameLayout.LayoutParams(width, height))
        previewWidget = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "首页时间天气预览"
        }
        val widgetW = (width * 0.91f).roundToInt()
        stage.addView(previewWidget, FrameLayout.LayoutParams(widgetW, widgetW * 4 / 9, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = (height * 0.072f).roundToInt()
        })
        previewClock = TextView(this).apply {
            typeface = Typeface.SERIF
            setTextSize(TypedValue.COMPLEX_UNIT_PX, width * 0.225f)
            gravity = Gravity.CENTER
            alpha = 0f
        }
        stage.addView(previewClock, FrameLayout.LayoutParams(width, (height * 0.15f).roundToInt(), Gravity.TOP).apply {
            topMargin = (height * 0.088f).roundToInt()
        })
        renderer.onPoseChanged = { pose ->
            glView.post {
                previewWidget.translationX = -width * pose.page
                previewWidget.alpha = pose.home
                previewClock.alpha = 1f - pose.home
            }
        }

        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(controls, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(12)
        })
        val heading = sectionMiniLabel("竖屏预览").apply {
            typeface = Typeface.SERIF
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(COL_INK)
            gravity = Gravity.CENTER
        }
        controls.addView(heading)
        fun showPage(page: Float) {
            renderer.setScrollTarget(page, immediate = previewLocked, animatedCommit = !previewLocked)
            renderer.setLockState(false)
            previewLocked = false
            previewScrollPos = page
            updateStageControls()
        }
        lockButton = buildPill("锁屏") {
            if (previewLocked) showPage(previewScrollPos) else {
                previewLocked = true
                renderer.setLockState(true, immediate = true)
                updateStageControls()
            }
        }
        leftButton = buildPill("江舟 · 首页") { showPage(0f) }
        rightButton = buildPill("松亭 · 次页") { showPage(1f) }
        for (button in listOf(lockButton, leftButton, rightButton)) {
            button.minimumHeight = dp(42)
            controls.addView(button, marginTop(10))
        }
        previewHint = sectionMiniLabel("").apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        controls.addView(previewHint, marginTop(14))
        updateStageControls()

        val slop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        var downX = 0f
        var downY = 0f
        var dragging = false
        var tracker: VelocityTracker? = null
        glView.setOnTouchListener { view, ev ->
            val dx = ev.x - downX
            val dy = ev.y - downY
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    tracker?.recycle()
                    tracker = VelocityTracker.obtain().apply { addMovement(ev) }
                    downX = ev.x
                    downY = ev.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(ev)
                    if (!previewLocked && (dragging || abs(dx) > slop && abs(dx) > 1.2f * abs(dy))) {
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                        dragging = true
                        renderer.setScrollTarget(PortraitMotion.drag(previewScrollPos, dx, width.toFloat()))
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    tracker?.addMovement(ev)
                    tracker?.computeCurrentVelocity(1000)
                    val vx = tracker?.xVelocity ?: 0f
                    tracker?.recycle()
                    tracker = null
                    if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                        if (dragging) renderer.setScrollTarget(previewScrollPos, animatedCommit = true)
                    } else if (dragging && !previewLocked) {
                        showPage(PortraitMotion.release(previewScrollPos, dx, vx, width.toFloat(), slop))
                    } else if (abs(dx) < slop && abs(dy) < slop && ev.eventTime - ev.downTime < 260L) {
                        if (previewLocked) showPage(previewScrollPos) else renderer.addWaterRipple(ev.x, ev.y)
                    }
                    dragging = false
                }
            }
            true
        }
        return card
    }

    private fun updateStageControls() {
        stylePill(lockButton, previewLocked)
        stylePill(leftButton, !previewLocked && previewScrollPos == 0f)
        stylePill(rightButton, !previewLocked && previewScrollPos == 1f)
        previewHint.text = if (previewLocked) "时钟位置示意\n轻触画面解锁" else "左右滑动换页\n轻点江面看水纹"
    }

    private fun buildPrimaryActionsRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val applyBtn = TextView(this).apply {
            text = "设为锁屏与桌面壁纸"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = roundedBox(COL_CELADON, COL_CELADON, 14)
            setOnClickListener { launchApplyLiveWallpaper() }
        }

        val widgetBtn = TextView(this).apply {
            text = "添加 4×2 小组件"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(COL_CELADON)
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = roundedBox(COL_CARD_BG, COL_CELADON, 14)
            setOnClickListener { requestPinWidget() }
        }

        row.addView(applyBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f))
        row.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        row.addView(widgetBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f))
        return row
    }

    private fun buildEnvironmentStudioCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = roundedBox(COL_CARD_BG, COL_BORDER, 18)
        }

        // Top mode switch row
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        modeLiveChip = buildPill("实时天象") { switchToLiveMode() }
        modePreviewChip = buildPill("意境试景") { switchToPreviewMode() }

        val cityBtn = TextView(this).apply {
            text = "切换城市"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(COL_CELADON)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = roundedBox(COL_CELADON_SOFT, Color.TRANSPARENT, 99)
            setOnClickListener { showCityPickerDialog() }
        }

        modeRow.addView(modeLiveChip)
        modeRow.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        modeRow.addView(modePreviewChip)
        modeRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        modeRow.addView(cityBtn)
        card.addView(modeRow)

        // Live weather summary line + manual refresh tap
        liveSummaryText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(COL_INK)
            setPadding(0, dp(12), 0, dp(4))
            setOnClickListener {
                Toast.makeText(this@MainActivity, "正在同步 ${envState.cityName} 实时气象…", Toast.LENGTH_SHORT).show()
                EnvRepository.requestImmediateRefresh(this@MainActivity) { updated ->
                    if (updated != null) {
                        Toast.makeText(this@MainActivity, "${updated.cityName} 已更新：${updated.temperatureC.roundToInt()}°C", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        card.addView(liveSummaryText)

        // Preview Studio controls (always accessible — dragging any slider auto-enters Preview Mode!)
        previewControlsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }

        // Quick poetic scene presets
        val presetScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val presets = listOf(
            Triple("月下渔灯", 22.0f, Pair(WeatherType.CLEAR, Season.WINTER)) to 14f,
            Triple("破晓微光", 6.2f, Pair(WeatherType.CLEAR, Season.SPRING)) to 15f,
            Triple("江南春雨", 14.5f, Pair(WeatherType.RAIN, Season.SPRING)) to 17f,
            Triple("盛夏萤夜", 21.5f, Pair(WeatherType.CLEAR, Season.SUMMER)) to 28f,
            Triple("秋山红叶", 17.2f, Pair(WeatherType.CLOUDY, Season.AUTUMN)) to 18f,
            Triple("寒江独雪", 9.0f, Pair(WeatherType.SNOW, Season.WINTER)) to -1f,
            Triple("烟雨惊雷", 19.5f, Pair(WeatherType.THUNDER, Season.SUMMER)) to 24f
        )
        for ((spec, temp) in presets) {
            val (label, hr, ws) = spec
            val chip = buildPill(label) {
                applyPreviewUpdate(
                    envState.copy(
                        isPreviewMode = true,
                        hourFloat = hr,
                        weatherType = ws.first,
                        season = ws.second,
                        temperatureC = temp,
                        cloudCover = EnvRepository.defaultCloudFor(ws.first)
                    )
                )
            }
            presetRow.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(8)
            })
        }
        presetScroll.addView(presetRow)
        previewControlsBox.addView(presetScroll, marginTop(4))

        // Time slider (0..24h)
        hourLabel = sectionMiniLabel("时辰 · 10:00")
        hourSeek = SeekBar(this).apply {
            max = 240
            setOnSeekBarChangeListener(simpleSeek { p ->
                if (!suppressSeekCallback) {
                    applyPreviewUpdate(envState.copy(isPreviewMode = true, hourFloat = p / 10f))
                }
            })
        }
        previewControlsBox.addView(hourLabel, marginTop(12))
        previewControlsBox.addView(hourSeek)

        // Weather chips
        previewControlsBox.addView(sectionMiniLabel("天象"), marginTop(8))
        val wRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val wLabels = listOf(
            WeatherType.CLEAR to "晴",
            WeatherType.CLOUDY to "云",
            WeatherType.FOG to "雾",
            WeatherType.RAIN to "雨",
            WeatherType.THUNDER to "雷",
            WeatherType.SNOW to "雪"
        )
        for ((wt, lbl) in wLabels) {
            val c = buildPill(lbl) {
                applyPreviewUpdate(
                    envState.copy(
                        isPreviewMode = true,
                        weatherType = wt,
                        cloudCover = EnvRepository.defaultCloudFor(wt)
                    )
                )
            }
            weatherChips[wt] = c
            wRow.addView(c, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(5)
            })
        }
        previewControlsBox.addView(wRow, marginTop(6))

        // Season chips
        previewControlsBox.addView(sectionMiniLabel("四时"), marginTop(10))
        val sRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sLabels = listOf(
            Season.SPRING to "春 · 清明",
            Season.SUMMER to "夏 · 芒种",
            Season.AUTUMN to "秋 · 秋分",
            Season.WINTER to "冬 · 大雪"
        )
        for ((sn, lbl) in sLabels) {
            val c = buildPill(lbl) {
                applyPreviewUpdate(envState.copy(isPreviewMode = true, season = sn))
            }
            seasonChips[sn] = c
            sRow.addView(c, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            })
        }
        previewControlsBox.addView(sRow, marginTop(6))

        // Temperature slider (-5C..38C)
        tempLabel = sectionMiniLabel("冷暖 · 20°C")
        tempSeek = SeekBar(this).apply {
            max = 43
            setOnSeekBarChangeListener(simpleSeek { p ->
                if (!suppressSeekCallback) {
                    applyPreviewUpdate(envState.copy(isPreviewMode = true, temperatureC = (p - 5).toFloat()))
                }
            })
        }
        previewControlsBox.addView(tempLabel, marginTop(10))
        previewControlsBox.addView(tempSeek)

        card.addView(previewControlsBox)
        return card
    }

    private fun buildNightCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedBox(COL_CARD_BG, COL_BORDER, 18)
        }
        val title = sectionMiniLabel("").apply {
            textSize = 15f
            setTextColor(COL_INK)
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        card.addView(title)
        val levels = listOf(0 to "幽夜", 60 to "明月", 100 to "月华")
        val slider = SeekBar(this).apply {
            max = 100
            progress = settings.moonLevel
            contentDescription = "夜间山水明度"
            minimumHeight = dp(40)
        }
        val buttons = linkedMapOf<Int, TextView>()
        fun display(value: Int) {
            val preset = levels.firstOrNull { it.first == value }?.second ?: "自定"
            title.text = "夜色  ·  $preset    $value%"
            buttons.forEach { (level, btn) -> stylePill(btn, level == value) }
        }
        fun select(value: Int) {
            slider.progress = value
            display(value)
            settings = settings.copy(moonLevel = value)
            EnvRepository.saveSettings(this, settings)
        }
        val presets = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((level, name) in levels) {
            val btn = buildPill(name) { select(level) }
            buttons[level] = btn
            presets.addView(btn, LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                if (level > 0) marginStart = dp(8)
            })
        }
        card.addView(presets, marginTop(10))
        card.addView(slider, marginTop(6))
        display(slider.progress)
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                display(progress)
                renderer.updateSettings(settings.copy(moonLevel = progress))
            }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = select(bar.progress)
        })
        card.addView(toggleRow("夜泊  ·  零点锁屏", "23:30 渐静，23:55 和 23:59 轻声提醒。\n通话中暂缓，已锁屏时跳过。", settings.nightMooring) { enabled ->
            settings = settings.copy(nightMooring = enabled)
            EnvRepository.saveSettings(this, settings)
            NightScheduler.sync(this)
            QianliWeatherWidgetProvider.updateAll(this)
            updateNightActions()
            refreshUiFromState()
        }, marginTop(8))
        nightControls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        nightStatus = sectionMiniLabel("").apply {
            setLineSpacing(dp(4).toFloat(), 1f)
            setTextColor(COL_CELADON)
        }
        nightControls.addView(nightStatus)
        nightActions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        nightControls.addView(nightActions)
        card.addView(nightControls, marginTop(12))
        card.addView(sectionMiniLabel("应用停用由系统独立管理。工作日、节假日均设 00:00–06:30，关闭夜泊不会关闭系统限制。"), marginTop(14))
        card.addView(buildPill("健康使用手机  ›  设备使用限制") {
            openNightSetting(Intent("com.xiaomi.misettings.healthy.home").setPackage("com.xiaomi.misettings"))
        }, marginTop(8))
        return card
    }

    private fun openNightSetting(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "请在系统设置中打开对应选项", Toast.LENGTH_SHORT).show()
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun updateNightActions() {
        nightActions.removeCallbacks(refreshNight)
        nightActions.removeAllViews()
        nightControls.visibility = if (settings.nightMooring) View.VISIBLE else View.GONE
        if (!settings.nightMooring) return
        val admin = NightScheduler.hasAdmin(this)
        val precise = NightScheduler.exact(this)
        val notices = NightScheduler.notifications(this)
        val testing = NightScheduler.testing(this)
        val last = NightScheduler.last(this)
        nightStatus.text = buildString {
            append(when {
                !admin -> "尚未授权锁屏"
                !precise -> "未授权精确定时，零点可能延迟"
                testing -> "即将试锁，可在下方取消"
                else -> "每天 00:00 锁屏一次 · 试景不影响定时"
            })
            if (!notices) append("\n提醒通知未开启")
            if (last.isNotBlank()) append("\n$last")
        }
        fun action(label: String, run: () -> Unit) {
            nightActions.addView(buildPill(label, run), marginTop(8))
        }
        if (!admin) action("允许夜泊锁屏") {
            openNightSetting(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, NightScheduler.admin(this@MainActivity))
                putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "只用于零点锁屏和你主动发起的试锁。解锁需要原有密码或图案。")
            })
        }
        if (!precise) action("允许精确定时") {
            openNightSetting(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
        if (!notices) action("开启睡前提醒") {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 704)
            } else openNightSetting(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
        if (testing) {
            action("取消试锁") {
                NightScheduler.cancelTest(this)
                updateNightActions()
            }
            nightActions.postDelayed(refreshNight, 1000)
        } else if (admin && precise) action("试锁一次") {
            AlertDialog.Builder(this).setTitle("20 秒后锁屏一次")
                .setMessage("请先保存内容。试锁后需用手机原有密码或图案解锁，日常时段不变。")
                .setPositiveButton("开始试锁") { _, _ ->
                    if (!NightScheduler.startTest(this)) Toast.makeText(this, "请检查锁屏与精确定时授权", Toast.LENGTH_SHORT).show()
                    updateNightActions()
                }.setNegativeButton("取消", null).show()
        }
    }

    private fun buildInteractionCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedBox(COL_CARD_BG, COL_BORDER, 18)
        }
        val title = TextView(this).apply {
            text = "雅致微交互"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(COL_INK)
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        card.addView(title)

        card.addView(toggleRow("陀螺仪 2.5D 微视差", "随手持倾角柔和错动山峦与近景", settings.gyroEnabled) { checked ->
            settings = settings.copy(gyroEnabled = checked)
            EnvRepository.saveSettings(this, settings)
        }, marginTop(10))

        card.addView(toggleRow("轻触江面生涟漪", "点击桌面河面泛起水墨微澜", settings.touchRipplesEnabled) { checked ->
            settings = settings.copy(touchRipplesEnabled = checked)
            EnvRepository.saveSettings(this, settings)
        }, marginTop(8))

        card.addView(toggleRow("桌面图标柔雾衬底", "解锁入桌面后轻柔压暗对比，锁屏保持原画清朗", settings.homeScrimEnabled) { checked ->
            settings = settings.copy(homeScrimEnabled = checked)
            EnvRepository.saveSettings(this, settings)
        }, marginTop(8))

        card.addView(toggleRow("固定双屏滑动联画", "原生偏移与智能手势双模自动衔接左右两屏", settings.twoScreenSwipeEnabled) { checked ->
            settings = settings.copy(twoScreenSwipeEnabled = checked)
            EnvRepository.saveSettings(this, settings)
        }, marginTop(8))

        val lockTintDesc = if (HyperOsLockClockSync.hasPermission(this)) {
            "白天切深赭、夜间切浅金，不改动山水与白色大字"
        } else {
            "白天切深赭、夜间切浅金（需一次性连接电脑授权）"
        }
        card.addView(toggleRow("锁屏小字随昼夜变色", lockTintDesc, settings.lockClockAutoTintEnabled) { checked ->
            settings = settings.copy(lockClockAutoTintEnabled = checked)
            EnvRepository.saveSettings(this, settings)
            if (checked) {
                HyperOsLockClockSync.sync(this, envState, settings)
            }
        }, marginTop(8))

        return card
    }

    private fun toggleRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(COL_INK)
        })
        col.addView(TextView(this).apply {
            text = desc
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(COL_INK_MUTED)
        })
        @SuppressLint("UseSwitchCompatOrMaterialCode")
        val sw = Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        }
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(sw)
        return row
    }

    // =========================================================================
    // Actions & State Sync
    // =========================================================================
    private fun launchApplyLiveWallpaper() {
        runCatching {
            val wm = WallpaperManager.getInstance(this)
            wm.suggestDesiredDimensions(2440, 2712)
        }
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(this@MainActivity, QianliWallpaperService::class.java)
            )
        }
        Toast.makeText(this, "请在预览页点击应用并选择「同时设为锁屏和桌面」", Toast.LENGTH_LONG).show()
        startActivity(intent)
    }

    private fun requestPinWidget() {
        val awm = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, "com.qianli.wallpaper.widget.QianliWeatherWidgetProvider")
        if (awm.isRequestPinAppWidgetSupported) {
            val ok = runCatching { awm.requestPinAppWidget(provider, null, null) }.getOrDefault(false)
            if (ok) {
                Toast.makeText(this, "已请求添加 4×2 宋韵时间天气小组件，请放到第一屏顶部", Toast.LENGTH_LONG).show()
                return
            }
        }
        Toast.makeText(this, "请双指捏合桌面 → 添加小部件 → 搜索「千里烟波」拖到第一屏顶部", Toast.LENGTH_LONG).show()
    }

    private fun showCityPickerDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
        }
        val input = EditText(this).apply {
            hint = "输入中文或拼音搜索城市（如 福州、杭州）"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(COL_INK)
        }
        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val listScroll = ScrollView(this).apply { addView(listContainer) }

        box.addView(input)
        box.addView(listScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(290)).apply {
            topMargin = dp(8)
        })

        val dialog = AlertDialog.Builder(this)
            .setTitle("选择实时气象城市")
            .setView(box)
            .setNegativeButton("取消", null)
            .create()

        fun renderCities(cities: List<CityOption>) {
            listContainer.removeAllViews()
            if (cities.isEmpty()) {
                listContainer.addView(TextView(this).apply {
                    text = "未找到匹配城市"
                    setTextColor(COL_INK_MUTED)
                    setPadding(dp(8), dp(12), dp(8), dp(12))
                })
                return
            }
            for (c in cities) {
                val item = TextView(this).apply {
                    text = c.displayLabel
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(if (c.name == envState.cityName) COL_CELADON else COL_INK)
                    setPadding(dp(10), dp(11), dp(10), dp(11))
                    setOnClickListener {
                        dialog.dismiss()
                        Toast.makeText(this@MainActivity, "已切换至 ${c.name}，正在获取气象…", Toast.LENGTH_SHORT).show()
                        EnvRepository.selectCity(this@MainActivity, c)
                    }
                }
                listContainer.addView(item)
            }
        }

        renderCities(EnvRepository.PRESET_CITIES)
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                EnvRepository.searchCities(s?.toString().orEmpty()) { results ->
                    renderCities(results)
                }
            }
        })

        dialog.show()
    }

    private fun switchToLiveMode() {
        val (term, season) = EnvRepository.currentSolarTermAndSeason()
        val live = envState.copy(
            isPreviewMode = false,
            hourFloat = EnvRepository.currentHourFloat(),
            season = season,
            solarTerm = term
        )
        EnvRepository.save(this, live, notify = true)
        EnvRepository.requestImmediateRefresh(this)
    }

    private fun switchToPreviewMode() {
        val prev = envState.copy(isPreviewMode = true)
        EnvRepository.save(this, prev, notify = true)
    }

    private fun applyPreviewUpdate(updated: EnvState) {
        envState = updated
        renderer.updateEnv(updated)
        EnvRepository.save(this, updated, notify = true)
        refreshUiFromState()
    }

    private fun refreshUiFromState() {
        val isPrev = envState.isPreviewMode
        stylePill(modeLiveChip, selected = !isPrev)
        stylePill(modePreviewChip, selected = isPrev)

        val hrInt = envState.hourFloat.toInt().coerceIn(0, 23)
        val minInt = ((envState.hourFloat - hrInt) * 60f).roundToInt().coerceIn(0, 59)
        val timeStr = String.format(Locale.US, "%02d:%02d", hrInt, minInt)
        previewWidget.setImageBitmap(QianliWidgetRenderer.render(envState, targetWidthPx = 540, targetHeightPx = 240, nightMooring = settings.nightMooring))
        previewClock.text = timeStr
        previewClock.setTextColor(if (envState.useLightInk) Color.rgb(237, 230, 214) else COL_INK)
        val wName = when (envState.weatherType) {
            WeatherType.CLEAR -> "晴朗"
            WeatherType.CLOUDY -> "多云"
            WeatherType.FOG -> "烟雾"
            WeatherType.RAIN -> "细雨"
            WeatherType.THUNDER -> "雷雨"
            WeatherType.SNOW -> "飞雪"
        }
        val sName = when (envState.season) {
            Season.SPRING -> "春"
            Season.SUMMER -> "夏"
            Season.AUTUMN -> "秋"
            Season.WINTER -> "冬"
        }
        val tempStr = "${envState.temperatureC.roundToInt()}°C"
        val updatedStr = if (envState.lastUpdatedMillis > 0L) {
            SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(envState.lastUpdatedMillis)) + " 同步"
        } else {
            "点此立即同步"
        }

        liveSummaryText.text = if (isPrev) {
            "试景模式（同步壁纸与小组件）：$timeStr · $wName · $tempStr ｜ 节气：${envState.solarTerm}"
        } else {
            "${envState.cityName} · $wName · $tempStr ｜ 节气：${envState.solarTerm}（$updatedStr）"
        }

        suppressSeekCallback = true
        hourLabel.text = "时辰 · $timeStr"
        hourSeek.progress = (envState.hourFloat * 10f).roundToInt().coerceIn(0, 240)
        tempLabel.text = "冷暖 · $tempStr"
        tempSeek.progress = (envState.temperatureC.roundToInt() + 5).coerceIn(0, 43)
        suppressSeekCallback = false

        for ((wt, view) in weatherChips) stylePill(view, selected = envState.weatherType == wt)
        for ((sn, view) in seasonChips) stylePill(view, selected = envState.season == sn)
    }

    private fun refreshSystemStatusBanner() {
        val wm = WallpaperManager.getInstance(this)
        val system = runCatching { wm.wallpaperInfo?.packageName }.getOrNull()
        val lock = if (Build.VERSION.SDK_INT >= 34) {
            runCatching { wm.getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.packageName }.getOrNull()
        } else null
        // A shared service has no independent lock wallpaper. A static lock photo has its own ID.
        val lockId = runCatching { wm.getWallpaperId(WallpaperManager.FLAG_LOCK) }.getOrNull()
        val homeActive = system == packageName
        val lockActive = lock == packageName || (homeActive && lock == null && lockId == -1)
        statusBanner.text = when {
            homeActive && lockActive -> "已用于锁屏和桌面 · ${settings.detectedScrollMode}"
            homeActive -> "桌面已启用 · ${settings.detectedScrollMode}。锁屏效果以系统设置为准。"
            lockActive -> "已用于锁屏。选择同时应用到桌面，即可在解锁后接着看长卷。"
            else -> "在系统预览中选择同时用于锁屏和桌面，即可看到解锁转场。"
        }
    }

    // =========================================================================
    // Styling Helpers
    // =========================================================================
    private fun buildPill(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setPadding(dp(10), dp(7), dp(10), dp(7))
        background = roundedBox(COL_SILK_BG, COL_BORDER, 99)
        setTextColor(COL_INK)
        setOnClickListener { onClick() }
    }

    private fun stylePill(v: TextView, selected: Boolean) {
        if (selected) {
            v.background = roundedBox(COL_CELADON, COL_CELADON, 99)
            v.setTextColor(Color.WHITE)
        } else {
            v.background = roundedBox(COL_SILK_BG, COL_BORDER, 99)
            v.setTextColor(COL_INK)
        }
    }

    private fun sectionMiniLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(COL_INK_MUTED)
    }

    private fun roundedBox(fill: Int, stroke: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != Color.TRANSPARENT) {
            setStroke(dp(1), stroke)
        }
    }

    private fun marginTop(topDp: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(topDp)
        }

    private fun simpleSeek(onProgress: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            if (fromUser) onProgress(progress)
        }
        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()
}
