package com.qianli.wallpaper.ui

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.net.Uri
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.qianli.wallpaper.data.Atmosphere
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
        val COL_INK_MUTED = Color.parseColor("#596461")
        val COL_CELADON = Color.parseColor("#195E59")
        val COL_CELADON_SOFT = Color.parseColor("#DEECE5")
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeTab = savedInstanceState?.getInt("panel")?.coerceIn(0, 3) ?: 0
        previewScrollPos = savedInstanceState?.getFloat("page") ?: 0f
        previewLocked = savedInstanceState?.getBoolean("locked") ?: false

        envState = EnvRepository.load(this)
        settings = EnvRepository.loadSettings(this)
        renderer = ScrollSceneRenderer(this).apply {
            updateEnv(envState)
            updateSettings(settings)
            setLockState(locked = previewLocked, immediate = true)
            setScrollTarget(previewScrollPos, immediate = true)
        }

        setContentView(buildRootView())
        if (!proofBuild && settings.nightMooring) NightOptions.sync(this)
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

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("panel", activeTab)
        outState.putFloat("page", previewScrollPos)
        outState.putBoolean("locked", previewLocked)
        super.onSaveInstanceState(outState)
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
        sheet.removeCallbacks(tick)
        sheet.postDelayed(tick, 60_000L - System.currentTimeMillis() % 60_000L)
        envState = EnvRepository.load(this)
        settings = EnvRepository.loadSettings(this)
        renderer.updateEnv(envState)
        renderer.updateSettings(settings)
        refreshUiFromState()
        refreshSystemStatusBanner()
        updateNightActions()
    }

    override fun onPause() {
        sheet.removeCallbacks(tick)
        nightActions.removeCallbacks(refreshNight)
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
            refreshPigment()
            refreshSystemStatusBanner()
        }
    }

    // =========================================================================
    // UI Construction (Song-Silk Editorial Studio)
    // =========================================================================
    // One live GL surface, never rebuilt on tab changes. Large text and short windows
    // fall back to one scrolling column so the preview cannot trap the controls.
    private val shortWindow get() = resources.configuration.run { screenHeightDp < 620 || fontScale > 1.35f }
    private val compactWidth get() = resources.configuration.run { screenWidthDp < 355 || fontScale > 1.18f }
    private val proofBuild get() = resources.getBoolean(com.qianli.wallpaper.R.bool.standalone_proof)
    private val tabs = mutableListOf<TextView>()
    private lateinit var sections: List<View>
    private lateinit var sheet: ScrollView
    private lateinit var stage: FrameLayout
    private lateinit var stageRow: LinearLayout
    private lateinit var pageButtons: LinearLayout
    private lateinit var summary: TextView
    private lateinit var liveBox: View
    private lateinit var refreshButton: TextView
    private lateinit var humiditySeek: SeekBar
    private lateinit var humidityLabel: TextView
    private var activeTab = 0
    private var searchGeneration = 0
    private val pigmentButtons = mutableListOf<TextView>()
    private val pageScroll = IntArray(4)
    private val tick = object : Runnable {
        override fun run() {
            if (!envState.isPreviewMode) {
                envState = EnvRepository.load(this@MainActivity)
                renderer.updateEnv(envState)
                refreshUiFromState()
                EnvRepository.refreshIfStale(this@MainActivity)
            }
            sheet.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L)
        }
    }

    private fun buildRootView(): View {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val layout = column().apply { setBackgroundColor(COL_SILK_BG) }
        ViewCompat.setOnApplyWindowInsetsListener(layout) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        val main = column().apply { setPadding(dp(18), 0, dp(18), 0) }
        sheet = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            isFillViewport = true
            clipToPadding = false
        }
        val body = column().apply { setPadding(0, 0, 0, dp(12)) }
        val header = buildHeaderRow()
        val stageBlock = buildPreviewStageCard()
        if (shortWindow) {
            body.addView(header)
            body.addView(stageBlock)
        } else {
            main.addView(header)
            main.addView(stageBlock)
        }
        val home = column()
        home.addView(buildPrimaryActionsRow(), marginTop(10))
        statusBanner = sectionMiniLabel("").apply {
            gravity = Gravity.CENTER
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        home.addView(statusBanner, marginTop(10))
        sections = listOf(home, buildEnvironmentStudioCard(), buildNightCard(), buildInteractionCard())
        sections.forEach { body.addView(it, marginTop(6)) }
        sheet.addView(body, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        main.addView(sheet, LinearLayout.LayoutParams(-1, 0, 1f))
        layout.addView(main, LinearLayout.LayoutParams(-1, 0, 1f))
        layout.addView(View(this).apply { setBackgroundColor(COL_BORDER) }, LinearLayout.LayoutParams(-1, dp(1)))
        val rail = row().apply {
            setBackgroundColor(COL_CARD_BG)
            setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        listOf("画卷", "天象", "夜色", "设置").forEachIndexed { index, label ->
            val tab = buildPill(label) { switchTab(index) }.apply {
                textSize = 15f
                letterSpacing = 0.07f
            }
            tabs.add(tab)
            rail.addView(tab, unitWidth(if (index == 0) 0 else 4))
        }
        layout.addView(rail)
        switchTab(activeTab)
        return layout
    }

    private fun buildHeaderRow(): View {
        val header = row().apply { setPadding(0, dp(10), 0, dp(10)) }
        header.addView(TextView(this).apply {
            text = "千里烟波"
            typeface = Typeface.SERIF
            textSize = if (compactWidth) 20f else 24f
            setTextColor(COL_INK)
            letterSpacing = 0.09f
            isAccessibilityHeading = true
        })
        if (!compactWidth) header.addView(TextView(this).apply {
            text = "青\n绿"
            gravity = Gravity.CENTER
            typeface = Typeface.SERIF
            textSize = 10f
            includeFontPadding = false
            setTextColor(COL_CARD_BG)
            setPadding(dp(4), dp(3), dp(4), dp(3))
            background = roundedBox(COL_VERMILION, Color.TRANSPARENT, 2)
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        summary = sectionMiniLabel("").apply {
            minimumHeight = dp(48)
            textSize = 13f
            setTextColor(COL_CELADON)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setLineSpacing(dp(2).toFloat(), 1f)
            setOnClickListener { switchTab(1) }
        }
        header.addView(summary, unitWidth(10))
        return header
    }

    private fun switchTab(index: Int) {
        pageScroll[activeTab] = sheet.scrollY
        activeTab = index
        sections.forEachIndexed { i, view -> view.visibility = if (i == index) View.VISIBLE else View.GONE }
        tabs.forEachIndexed { i, tab ->
            tab.isSelected = i == index
            tab.setTextColor(if (tab.isSelected) COL_CELADON else COL_INK_MUTED)
            tab.typeface = Typeface.create(Typeface.SERIF, if (tab.isSelected) Typeface.BOLD else Typeface.NORMAL)
            tab.background = roundedBox(if (tab.isSelected) COL_CELADON_SOFT else Color.TRANSPARENT,
                Color.TRANSPARENT, 10)
        }
        arrangeStage()
        updateStageControls()
        if (index == 2) updateNightActions()
        sheet.post { if (index == activeTab) sheet.scrollTo(0, pageScroll[index]) }
    }

    private fun arrangeStage() {
        val home = activeTab == 0
        val hidden = activeTab == 3
        stageRow.visibility = if (hidden) View.GONE else View.VISIBLE
        previewHint.visibility = if (home) View.VISIBLE else View.GONE
        if (hidden) return
        val cfg = resources.configuration
        val bounds = windowManager.currentWindowMetrics.bounds
        val ratio = (bounds.width().toFloat() / bounds.height().coerceAtLeast(1)).coerceIn(0.38f, 0.62f)
        val heightDp = when {
            home && shortWindow -> 342
            home -> (cfg.screenHeightDp - (if (compactWidth) 392 else 355)).coerceIn(236, 535)
            shortWindow -> 190
            else -> (cfg.screenHeightDp * 0.27f).roundToInt().coerceIn(174, 245)
        }
        val width = minOf(dp(cfg.screenWidthDp - if (home) 70 else 185), (dp(heightDp) * ratio).roundToInt())
            .coerceAtLeast(dp(64))
        val height = (width / ratio).roundToInt()
        stageRow.orientation = if (home) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        stageRow.gravity = Gravity.CENTER
        stageRow.background = if (home) GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFFDFE9E4.toInt(), 0xFFEAE8DB.toInt())).apply { cornerRadius = dp(16).toFloat() }
            else roundedBox(COL_CARD_BG, COL_BORDER, 14)
        stageRow.setPadding(dp(12), dp(10), dp(12), if (home) dp(6) else dp(10))
        stage.layoutParams = LinearLayout.LayoutParams(width, height)
        val widgetW = (width * 0.91f).roundToInt()
        previewWidget.layoutParams = FrameLayout.LayoutParams(widgetW, widgetW * 4 / 9, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = (height * 0.072f).roundToInt()
        }
        previewWidget.translationX = -width * previewScrollPos
        previewClock.setTextSize(TypedValue.COMPLEX_UNIT_PX, width * 0.225f)
        previewClock.layoutParams = FrameLayout.LayoutParams(width, (height * 0.15f).roundToInt(), Gravity.TOP).apply {
            topMargin = (height * 0.088f).roundToInt()
        }
        pageButtons.orientation = if (home) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        pageButtons.layoutParams = if (home) marginTop(8) else unitWidth(16)
        listOf(lockButton, leftButton, rightButton).forEachIndexed { pos, button ->
            button.layoutParams = if (home) unitWidth(if (pos == 0) 0 else 6) else marginTop(if (pos == 0) 0 else 7)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildPreviewStageCard(): View {
        val wrap = column()
        stageRow = row()
        stage = FrameLayout(this).apply {
            background = roundedBox(COL_INK, Color.TRANSPARENT, 7)
            clipToOutline = true
        }
        stageRow.addView(stage)
        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            contentDescription = "山水预览，滑动切换江舟和松亭"
        }
        stage.addView(glView, FrameLayout.LayoutParams(-1, -1))
        previewWidget = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "首页时间天气预览"
        }
        stage.addView(previewWidget)
        previewClock = TextView(this).apply {
            typeface = Typeface.SERIF
            gravity = Gravity.CENTER
            alpha = if (previewLocked) 1f else 0f
        }
        previewWidget.alpha = if (previewLocked) 0f else 1f
        stage.addView(previewClock)
        renderer.onPoseChanged = { pose ->
            glView.post {
                previewWidget.translationX = -stage.width * pose.page
                previewWidget.alpha = pose.home
                previewClock.alpha = 1f - pose.home
            }
        }
        pageButtons = row()
        stageRow.addView(pageButtons)
        wrap.addView(stageRow, marginTop(0))
        previewHint = sectionMiniLabel("").apply { gravity = Gravity.CENTER }
        wrap.addView(previewHint, marginTop(9))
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
        leftButton = buildPill("江舟") { showPage(0f) }.apply { contentDescription = "江舟，桌面首页" }
        rightButton = buildPill("松亭") { showPage(1f) }.apply { contentDescription = "松亭，桌面次页" }
        for (button in listOf(lockButton, leftButton, rightButton)) pageButtons.addView(button)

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
                        renderer.setScrollTarget(PortraitMotion.drag(previewScrollPos, dx, view.width.toFloat()))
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
                        showPage(PortraitMotion.release(previewScrollPos, dx, vx, view.width.toFloat(), slop))
                    } else if (abs(dx) < slop && abs(dy) < slop && ev.eventTime - ev.downTime < 260L) {
                        if (previewLocked) showPage(previewScrollPos) else renderer.addWaterRipple(ev.x, ev.y)
                    }
                    dragging = false
                }
            }
            true
        }
        return wrap
    }

    private fun updateStageControls() {
        stylePill(lockButton, previewLocked)
        stylePill(leftButton, !previewLocked && previewScrollPos == 0f)
        stylePill(rightButton, !previewLocked && previewScrollPos == 1f)
        previewHint.text = if (previewLocked) "轻触画面解锁，时钟位置仅作示意" else "左右滑动画卷，轻点江面泛起涟漪"
    }

    private fun buildPrimaryActionsRow(): View = row().apply {
        val apply = buildPill("设为壁纸") { launchApplyLiveWallpaper() }.apply {
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = roundedBox(COL_CELADON, Color.TRANSPARENT, 12)
        }
        val widget = buildPill("添加小组件") { requestPinWidget() }.apply {
            textSize = 14f
            setTextColor(COL_CELADON)
            background = roundedBox(COL_CARD_BG, COL_BORDER, 12)
            contentDescription = "添加 4×2 时间天气小组件"
        }
        addView(apply, unitWidth(0))
        addView(widget, unitWidth(10))
    }

    private fun buildEnvironmentStudioCard(): View = column().apply {
        val pigment = panel()
        pigment.addView(heading("山水设色"))
        val tones = row()
        listOf("淡彩", "青绿", "重彩").forEachIndexed { index, name ->
            val button = buildPill(name) {
                settings = settings.copy(pigmentLevel = index)
                EnvRepository.saveSettings(this@MainActivity, settings)
            }
            pigmentButtons.add(button)
            tones.addView(button, unitWidth(if (index == 0) 0 else 6))
        }
        pigment.addView(tones, marginTop(8))
        addView(pigment, marginTop(4))

        val weather = panel()
        val modes = row()
        modeLiveChip = buildPill("实时天气") { switchToLiveMode() }
        modePreviewChip = buildPill("自由试景") { switchToPreviewMode() }
        modes.addView(modeLiveChip, unitWidth(0))
        modes.addView(modePreviewChip, unitWidth(8))
        weather.addView(modes)
        liveBox = column().apply {
            liveSummaryText = sectionMiniLabel("").apply {
                textSize = 14f
                setTextColor(COL_INK)
                setLineSpacing(dp(4).toFloat(), 1f)
            }
            addView(liveSummaryText, marginTop(12))
            val actions = row()
            actions.addView(buildPill("切换城市") { showCityPickerDialog() }, unitWidth(0))
            refreshButton = buildPill("更新天气") { refreshWeather() }
            actions.addView(refreshButton, unitWidth(8))
            addView(actions, marginTop(12))
            addView(sectionMiniLabel("气象数据 · Open-Meteo").apply {
                gravity = Gravity.CENTER
                setOnClickListener {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/"))) }
                }
                minimumHeight = dp(48)
            })
        }
        weather.addView(liveBox, marginTop(0))
        previewControlsBox = buildTrialControls()
        weather.addView(previewControlsBox, marginTop(0))
        addView(weather, marginTop(12))
    }

    private fun buildTrialControls(): LinearLayout = column().apply {
        addView(sectionMiniLabel("试景会同步到壁纸和小组件。点「实时天气」即可恢复。"), marginTop(10))
        val presets = listOf(
            Triple("月下渔灯", 22.0f, WeatherType.CLEAR to Season.WINTER) to 14f,
            Triple("破晓微光", 6.2f, WeatherType.CLEAR to Season.SPRING) to 15f,
            Triple("雾锁松亭", 7.1f, WeatherType.FOG to Season.SPRING) to 11f,
            Triple("江南春雨", 14.5f, WeatherType.RAIN to Season.SPRING) to 17f,
            Triple("盛夏萤夜", 21.5f, WeatherType.CLEAR to Season.SUMMER) to 28f,
            Triple("秋山红叶", 17.2f, WeatherType.CLOUDY to Season.AUTUMN) to 18f,
            Triple("寒江独雪", 9.0f, WeatherType.SNOW to Season.WINTER) to -1f,
            Triple("烟雨惊雷", 19.5f, WeatherType.THUNDER to Season.SUMMER) to 24f
        )
        val presetRow = row()
        for ((spec, temp) in presets) {
            val (label, hr, ws) = spec
            val chip = buildPill(label) {
                applyPreviewUpdate(envState.copy(
                    hourFloat = hr,
                    weatherType = ws.first,
                    season = ws.second,
                    temperatureC = temp,
                    cloudCover = EnvRepository.defaultCloudFor(ws.first),
                    windSpeedKmh = 8f,
                    humidity = Atmosphere.previewHumidity(ws.first),
                    visibilityM = null,
                    sunriseHour = 6.2f,
                    sunsetHour = 18.2f
                ))
            }
            presetRow.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        addView(HorizontalScrollView(this@MainActivity).apply {
            isHorizontalScrollBarEnabled = false
            addView(presetRow)
        }, marginTop(10))

        hourLabel = sectionMiniLabel("")
        hourSeek = trialSlider("试景时刻", 1439) { envState.copy(hourFloat = it / 60f) }
        addView(hourLabel, marginTop(12))
        addView(hourSeek)
        humidityLabel = sectionMiniLabel("")
        humiditySeek = trialSlider("相对湿度", 100) { envState.copy(humidity = it.toFloat(), visibilityM = null) }
        addView(humidityLabel, marginTop(4))
        addView(humiditySeek)
        tempLabel = sectionMiniLabel("")
        tempSeek = trialSlider("试景气温", 75) { envState.copy(temperatureC = it - 30f) }
        addView(tempLabel, marginTop(4))
        addView(tempSeek)

        addView(heading("天象"), marginTop(10))
        val weatherOptions = listOf(
            WeatherType.CLEAR to "晴", WeatherType.CLOUDY to "多云", WeatherType.FOG to "雾",
            WeatherType.RAIN to "雨", WeatherType.THUNDER to "雷雨", WeatherType.SNOW to "雪"
        )
        weatherOptions.chunked(3).forEach { group ->
            val line = row()
            group.forEachIndexed { index, (type, label) ->
                val chip = buildPill(label) {
                    applyPreviewUpdate(envState.copy(
                        weatherType = type, cloudCover = EnvRepository.defaultCloudFor(type),
                        humidity = Atmosphere.previewHumidity(type), visibilityM = null
                    ))
                }
                weatherChips[type] = chip
                line.addView(chip, unitWidth(if (index == 0) 0 else 6))
            }
            addView(line, marginTop(7))
        }
        addView(heading("四时"), marginTop(14))
        val seasons = row()
        listOf("春", "夏", "秋", "冬").forEachIndexed { index, name ->
            val season = Season.entries[index]
            val chip = buildPill(name) { applyPreviewUpdate(envState.copy(season = season)) }
            seasonChips[season] = chip
            seasons.addView(chip, unitWidth(if (index == 0) 0 else 6))
        }
        addView(seasons, marginTop(7))
    }

    // Drag locally at frame rate, publish exactly once on release; a keyboard or TalkBack
    // change has no tracking callback, so commit immediately in that case.
    private fun trialSlider(label: String, limit: Int, change: (Int) -> EnvState): SeekBar = SeekBar(this).apply {
        max = limit
        minimumHeight = dp(48)
        contentDescription = label
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            private var dragging = false
            override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser || !envState.isPreviewMode) return
                val trial = change(progress)
                if (dragging) {
                    envState = trial
                    renderer.updateEnv(trial)
                    syncLabels()
                } else applyPreviewUpdate(trial)
            }
            override fun onStopTrackingTouch(bar: SeekBar) {
                dragging = false
                if (envState.isPreviewMode) applyPreviewUpdate(change(bar.progress))
            }
        })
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
            minimumHeight = dp(48)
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
            presets.addView(btn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (level > 0) marginStart = dp(8)
            })
        }
        card.addView(presets, marginTop(10))
        card.addView(slider, marginTop(6))
        display(slider.progress)
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            private var dragging = false
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                display(progress)
                if (dragging) renderer.updateSettings(settings.copy(moonLevel = progress)) else select(progress)
            }
            override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }
            override fun onStopTrackingTouch(bar: SeekBar) { dragging = false; select(bar.progress) }
        })
        card.addView(sectionMiniLabel("只调整夜间画面。白天可在「天象 → 自由试景」选月下渔灯查看效果。"), marginTop(3))
        if (proofBuild) {
            nightActions = column()
            nightControls = column()
            card.addView(sectionMiniLabel("独立试色版只调整夜色，不申请设备管理或定时锁屏权限。"), marginTop(14))
            return card
        }
        card.addView(toggleRow("夜泊  ·  零点锁屏", "23:30 渐静，23:55 和 23:59 轻声提醒。\n通话中暂缓，已锁屏时跳过。", settings.nightMooring) { enabled ->
            settings = settings.copy(nightMooring = enabled)
            EnvRepository.saveSettings(this, settings)
            NightOptions.sync(this)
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
        card.addView(sectionMiniLabel("应用时限由系统单独管理，关闭夜泊不会取消系统限制。"), marginTop(14))
        card.addView(buildPill("健康使用手机  ›  设备使用限制") {
            NightOptions.openUsageSettings(this)
        }, marginTop(8))
        return card
    }

    private fun updateNightActions() {
        if (proofBuild) return
        nightActions.removeCallbacks(refreshNight)
        nightActions.removeAllViews()
        nightControls.visibility = if (settings.nightMooring) View.VISIBLE else View.GONE
        if (!settings.nightMooring) return
        NightOptions.populate(this, nightStatus, nightActions, refreshNight) { label, onClick ->
            nightActions.addView(buildPill(label, onClick), marginTop(8))
        }
    }

    private fun buildInteractionCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedBox(COL_CARD_BG, COL_BORDER, 18)
        }
        val title = TextView(this).apply {
            text = "桌面与交互"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(COL_INK)
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        card.addView(title)

        card.addView(toggleRow("随手持角度移动", "随手持倾角柔和错动山峦与近景", settings.gyroEnabled) { checked ->
            settings = settings.copy(gyroEnabled = checked)
            EnvRepository.saveSettings(this, settings)
        }, marginTop(10))

        card.addView(toggleRow("轻触江面生涟漪", "点击桌面河面泛起水墨微澜", settings.touchRipplesEnabled) { checked ->
            settings = settings.copy(touchRipplesEnabled = checked)
            EnvRepository.saveSettings(this, settings)
        }, marginTop(8))

        card.addView(toggleRow("图标衬底", "降低桌面图标背后的对比度，不影响锁屏", settings.homeScrimEnabled) { checked ->
            settings = settings.copy(homeScrimEnabled = checked)
            EnvRepository.saveSettings(this, settings)
        }, marginTop(8))

        card.addView(toggleRow("双屏联画", "滑动桌面，从江舟移到松亭", settings.twoScreenSwipeEnabled) { checked ->
            settings = settings.copy(twoScreenSwipeEnabled = checked)
            EnvRepository.saveSettings(this, settings)
        }, marginTop(8))

        if (proofBuild) return card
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(COL_INK)
        })
        col.addView(TextView(this).apply {
            text = desc
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(COL_INK_MUTED)
        })
        @SuppressLint("UseSwitchCompatOrMaterialCode")
        val sw = Switch(this).apply {
            isChecked = checked
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            contentDescription = title
            setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        }
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(sw)
        row.setPadding(0, dp(5), 0, dp(5))
        row.setOnClickListener { sw.performClick() }
        return row
    }

    // =========================================================================
    // Actions & State Sync
    // =========================================================================
    private fun launchApplyLiveWallpaper() {
        if (!proofBuild) runCatching {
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
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) }.onFailure {
                Toast.makeText(this, "请从系统的动态壁纸列表选择千里烟波", Toast.LENGTH_SHORT).show()
            }
        }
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
            hint = "城市名或拼音"
            isSingleLine = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(COL_INK)
        }
        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val listScroll = ScrollView(this).apply { addView(listContainer) }

        box.addView(input)
        box.addView(listScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(minOf(310, resources.configuration.screenHeightDp / 3))).apply {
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
                    minimumHeight = dp(48)
                    setPadding(dp(10), dp(11), dp(10), dp(11))
                    setOnClickListener {
                        dialog.dismiss()
                        refreshWeather(c)
                    }
                }
                listContainer.addView(item)
            }
        }

        renderCities(EnvRepository.PRESET_CITIES)
        var pending: Runnable? = null
        dialog.setOnDismissListener {
            searchGeneration++
            pending?.let { input.removeCallbacks(it) }
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val serial = ++searchGeneration
                pending?.let { input.removeCallbacks(it) }
                val query = s?.toString()?.trim().orEmpty()
                if (query.isEmpty()) {
                    renderCities(EnvRepository.PRESET_CITIES)
                    return
                }
                renderCities(EnvRepository.PRESET_CITIES.filter {
                    it.name.contains(query, true) || it.province.contains(query, true)
                })
                pending = Runnable {
                    EnvRepository.searchCities(query) { results ->
                        if (serial == searchGeneration && dialog.isShowing && !isDestroyed) renderCities(results)
                    }
                }.also { input.postDelayed(it, 300L) }
            }
        })

        dialog.show()
    }

    private fun switchToLiveMode() {
        if (!envState.isPreviewMode) return
        EnvRepository.useLive(this)
    }

    private fun switchToPreviewMode() {
        if (envState.isPreviewMode) return
        applyPreviewUpdate(envState.copy(
            humidity = envState.humidity ?: Atmosphere.previewHumidity(envState.weatherType),
            visibilityM = null
        ))
    }

    private fun applyPreviewUpdate(updated: EnvState) = EnvRepository.preview(this, updated)

    private fun refreshWeather(city: CityOption? = null) {
        val serial = ++refreshSerial
        refreshButton.isEnabled = false
        refreshButton.text = "更新中…"
        val done: (EnvState?) -> Unit = { result ->
            if (serial == refreshSerial && !isDestroyed && !isFinishing) {
                refreshButton.isEnabled = true
                refreshButton.text = "更新天气"
                val text = when {
                    result != null -> "天气已更新"
                    EnvRepository.load(this).hasWeather -> "更新失败，保留上次数据"
                    else -> "暂时取不到天气，请稍后重试"
                }
                Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
            }
        }
        if (city != null) EnvRepository.selectCity(this, city, done)
        else EnvRepository.requestImmediateRefresh(this, done)
    }

    private var refreshSerial = 0

    private fun syncLabels() {
        val state = envState
        val minutes = (state.hourFloat * 60f).roundToInt().mod(1440)
        val time = String.format(Locale.US, "%02d:%02d", minutes / 60, minutes % 60)
        val humidity = state.humidity?.let { "${it.roundToInt()}%" } ?: "暂无"
        val temp = "${state.temperatureC.roundToInt()}°C"
        val weather = when (state.weatherType) {
            WeatherType.CLEAR -> "晴"
            WeatherType.CLOUDY -> "多云"
            WeatherType.FOG -> "雾"
            WeatherType.RAIN -> "雨"
            WeatherType.THUNDER -> "雷雨"
            WeatherType.SNOW -> "雪"
        }
        val oldReading = state.isOldReading()
        val updated = if (state.lastUpdatedMillis > 0L) {
            val stamp = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(state.lastUpdatedMillis))
            if (!oldReading) "更新于 $stamp" else "上次记录 $stamp"
        } else "暂无天气记录"
        val city = state.cityName.let { if (it.length <= 7) it else it.take(6) + "…" }
        val humidityLabelText = "湿度 $humidity"
        summary.text = when {
            state.isPreviewMode -> "试景 $time · $weather\n$temp  $humidityLabelText"
            !state.hasWeather -> "$city · 待同步"
            else -> "$city · $weather $temp\n" +
                (if (oldReading) "上次记录" else humidityLabelText)
        }
        summary.contentDescription = "${summary.text}，进入天象"
        liveSummaryText.text = if (!state.hasWeather) {
            "${state.cityName} · 暂无天气记录\n当前为默认景色，联网后可更新。"
        } else {
            val visibility = state.visibilityM?.let {
                if (it < 1000f) "${it.roundToInt()} 米" else String.format(Locale.CHINA, "%.1f 公里", it / 1000f)
            } ?: "暂无"
            "${state.cityName} · $weather $temp · 节气 ${state.solarTerm}\n$humidityLabelText · 能见度 $visibility\n$updated"
        }
        hourLabel.text = "时刻 · $time"
        tempLabel.text = "气温 · $temp"
        humidityLabel.text = "相对湿度 · $humidity"
        hourSeek.stateDescription = time
        tempSeek.stateDescription = temp
        humiditySeek.stateDescription = humidity
        previewClock.text = if (state.isPreviewMode) time else SimpleDateFormat("HH:mm", Locale.CHINA).format(Date())
        previewClock.setTextColor(if (state.useLightInk) Color.rgb(237, 230, 214) else COL_INK)
    }

    private fun refreshUiFromState() {
        val trial = envState.isPreviewMode
        stylePill(modeLiveChip, !trial)
        stylePill(modePreviewChip, trial)
        liveBox.visibility = if (trial) View.GONE else View.VISIBLE
        previewControlsBox.visibility = if (trial) View.VISIBLE else View.GONE
        previewWidget.setImageBitmap(QianliWidgetRenderer.render(envState, targetWidthPx = 540,
            targetHeightPx = 240, nightMooring = settings.nightMooring))
        syncLabels()
        hourSeek.progress = (envState.hourFloat * 60f).roundToInt().mod(1440)
        // Expand only for extreme real observations. Never move the thumb to a value
        // that disagrees with the weather label, even outside the palette's core range.
        val degrees = envState.temperatureC.roundToInt()
        tempSeek.min = minOf(0, degrees + 30)
        tempSeek.max = maxOf(75, degrees + 30)
        tempSeek.progress = degrees + 30
        humiditySeek.progress = envState.humidity?.roundToInt() ?: 0
        weatherChips.forEach { (type, view) -> stylePill(view, envState.weatherType == type) }
        seasonChips.forEach { (season, view) -> stylePill(view, envState.season == season) }
        refreshPigment()
    }

    private fun refreshPigment() {
        pigmentButtons.forEachIndexed { index, button -> stylePill(button, settings.pigmentLevel == index) }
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
            else -> "在系统预览中选择锁屏和桌面，可看到解锁转场。"
        }
    }

    // =========================================================================
    // Styling Helpers
    // =========================================================================
    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun panel() = column().apply {
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = roundedBox(COL_CARD_BG, COL_BORDER, 14)
    }

    private fun unitWidth(gap: Int) = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(gap) }

    private fun heading(title: String) = sectionMiniLabel(title).apply {
        textSize = 16f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        setTextColor(COL_INK)
        isAccessibilityHeading = true
    }

    private fun buildPill(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 14f
        minimumHeight = dp(48)
        setPadding(dp(7), dp(7), dp(7), dp(7))
        stylePill(this, false)
        setOnClickListener { onClick() }
        isFocusable = true
        foreground = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).let {
            try { it.getDrawable(0) } finally { it.recycle() }
        }
    }

    private fun stylePill(v: TextView, selected: Boolean) {
        v.isSelected = selected
        if (selected) {
            v.background = roundedBox(COL_CELADON, Color.TRANSPARENT, 10)
            v.setTextColor(Color.WHITE)
        } else {
            v.background = roundedBox(COL_SILK_BG, Color.TRANSPARENT, 10)
            v.setTextColor(COL_INK)
        }
    }

    private fun sectionMiniLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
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

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()
}
