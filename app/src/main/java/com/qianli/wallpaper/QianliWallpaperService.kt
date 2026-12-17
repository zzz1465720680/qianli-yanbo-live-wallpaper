package com.qianli.wallpaper

import android.app.KeyguardManager
import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.VelocityTracker
import android.view.ViewConfiguration
import com.qianli.wallpaper.data.EnvRepository
import com.qianli.wallpaper.data.EnvState
import com.qianli.wallpaper.data.HyperOsLockClockSync
import com.qianli.wallpaper.data.InteractionSettings
import com.qianli.wallpaper.gl.PortraitMotion
import com.qianli.wallpaper.gl.ScrollSceneRenderer
import kotlin.math.abs
import kotlin.math.max

class QianliWallpaperService : WallpaperService() {

    companion object {
        private const val TAG = "QianliWallpaperSvc"
    }

    override fun onCreateEngine(): Engine = QianliEngine()

    inner class QianliEngine : Engine(), EnvRepository.Listener, SensorEventListener {

        private lateinit var renderer: ScrollSceneRenderer
        private var glThread: GlRenderThread? = null

        private var keyguardManager: KeyguardManager? = null
        private var sensorManager: SensorManager? = null
        private var rotSensor: Sensor? = null

        private var isVisibleNow = false
        private var isLockedNow = false
        private var receiversRegistered = false

        // 3-Tier Hybrid 2-Screen Scroll state
        @Volatile private var settings: InteractionSettings = InteractionSettings()
        private var nativeOffsetActive = false
        private var lastRawOffset = -1f
        private var virtualPageIndex = 0 // 0 = Page 1 (Left), 1 = Page 2 (Right)
        // This launcher may keep page 2 visible while rebinding the wallpaper after an update.
        // A new device boot, by contrast, starts at home. Keep this separate from user settings.
        private val pageState by lazy { getSharedPreferences("qianli_page_state", Context.MODE_PRIVATE) }
        private val boot by lazy { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1) }

        private fun rememberPage(page: Int) {
            virtualPageIndex = page
            if (isPreview || boot < 0) return
            if (pageState.getInt("page", -1) == page && pageState.getInt("boot", -1) == boot) return
            pageState.edit().putInt("boot", boot).putInt("page", page).apply()
        }

        private var surfaceWidth = 1220
        private var surfaceHeight = 2712

        // Touch tracking (VelocityTracker + ACTION_CANCEL commit for HyperOS 2-screen sync + water ripples)
        private var touchSlop = 18f
        private var velocityTracker: VelocityTracker? = null
        private var downX = 0f
        private var downY = 0f
        private var lastDx = 0f
        private var lastDy = 0f
        private var maxTravel = 0f
        private var downTime = 0L
        private var draggingHorizontal = false
        private var ignoreSwipeGesture = false
        @Volatile private var lastTouchActivityMs = 0L

        // Drift-free recentering gyroscope state
        private val rotMatrix = FloatArray(9)
        private val orientAngles = FloatArray(3)
        private var gyroBaseRoll = 0f
        private var gyroBasePitch = 0f
        private var gyroInitialized = false
        @Volatile private var lastGyroMotionMs = 0L

        // Color notification throttling & day/night flip detector
        private var lastColorNotifyMs = 0L
        private var lastNotifiedNight: Boolean? = null

        private val systemReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        cancelTouch()
                        isLockedNow = true
                        renderer.setLockState(locked = true, immediate = true)
                        maybeNotifyColors(force = true)
                        unregisterGyro()
                        glThread?.setPaused(true)
                    }

                    Intent.ACTION_SCREEN_ON -> {
                        val locked = !isPreview && keyguardManager?.isKeyguardLocked == true
                        isLockedNow = locked
                        renderer.setLockState(locked = locked, immediate = true)
                        maybeNotifyColors(force = true)
                        if (isVisibleNow) {
                            registerGyroIfNeeded()
                            glThread?.setPaused(false)
                        }
                    }

                    Intent.ACTION_USER_PRESENT -> {
                        // Authoritative HyperOS unlock signal (even with face_unlock_success_stay_screen=1!)
                        isLockedNow = false
                        lastTouchActivityMs = SystemClock.uptimeMillis()
                        renderer.setLockState(locked = false, immediate = false)
                        maybeNotifyColors(force = true)
                        EnvRepository.refreshIfStale(applicationContext, maxAgeMs = 45L * 60_000L)
                        pokeWidgetUpdate()
                    }

                    Intent.ACTION_TIME_TICK -> {
                        // Keep live 24h sky & 4x2 Song widget clock synchronized every minute
                        if (isVisibleNow) EnvRepository.refreshIfStale(applicationContext)
                        val fresh = EnvRepository.load(applicationContext)
                        renderer.updateEnv(fresh)
                        maybeNotifyColors(force = false)
                        pokeWidgetUpdate()
                    }

                    EnvRepository.ACTION_ENV_UPDATED -> {
                        renderer.updateEnv(EnvRepository.load(applicationContext))
                        maybeNotifyColors(force = true)
                        lastTouchActivityMs = SystemClock.uptimeMillis()
                    }

                    EnvRepository.ACTION_SETTINGS_UPDATED -> {
                        applySettings(EnvRepository.loadSettings(applicationContext))
                    }
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(true)

            touchSlop = ViewConfiguration.get(applicationContext).scaledTouchSlop.toFloat().coerceAtLeast(18f)
            keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            rotSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
                ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

            renderer = ScrollSceneRenderer(applicationContext)
            settings = EnvRepository.loadSettings(applicationContext)
            renderer.updateSettings(settings)
            val initialEnv = EnvRepository.load(applicationContext)
            renderer.updateEnv(initialEnv)
            if (!isPreview) {
                HyperOsLockClockSync.sync(applicationContext, initialEnv, settings)
            }

            isLockedNow = !isPreview && (keyguardManager?.isKeyguardLocked == true)
            renderer.setLockState(locked = isLockedNow, immediate = true)
            if (!isPreview && settings.twoScreenSwipeEnabled && boot >= 0 && pageState.getInt("boot", -1) == boot) {
                virtualPageIndex = pageState.getInt("page", 0).coerceIn(0, 1)
            }
            renderer.setScrollTarget(virtualPageIndex.toFloat(), immediate = true)

            EnvRepository.addListener(this)
            registerReceivers()
            EnvRepository.refreshIfStale(applicationContext)
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            glThread?.shutdown()
            glThread = GlRenderThread(holder).apply { start() }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceWidth = width.coerceAtLeast(1)
            surfaceHeight = height.coerceAtLeast(1)
            glThread?.onResize(surfaceWidth, surfaceHeight)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            super.onSurfaceDestroyed(holder)
            unregisterGyro()
            glThread?.shutdown()
            glThread = null
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            isVisibleNow = visible
            if (visible) {
                // Self-heal Lock/Home state synchronously before rendering first visible frame
                val locked = !isPreview && (keyguardManager?.isKeyguardLocked == true)
                if (locked != isLockedNow) {
                    isLockedNow = locked
                    renderer.setLockState(locked = locked, immediate = locked)
                }
                renderer.updateEnv(EnvRepository.load(applicationContext))
                registerGyroIfNeeded()
                glThread?.setPaused(false)
                if (!locked && !isPreview) {
                    EnvRepository.refreshIfStale(applicationContext)
                }
            } else {
                cancelTouch()
                unregisterGyro()
                glThread?.setPaused(true)
            }
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int
        ) {
            super.onOffsetsChanged(xOffset, yOffset, xOffsetStep, yOffsetStep, xPixelOffset, yPixelOffset)
            if (!settings.twoScreenSwipeEnabled || isPreview) return

            if (!xOffset.isFinite() || xOffset !in 0f..1f || xOffsetStep <= 0.01f || isLockedNow) return
            val previous = lastRawOffset
            lastRawOffset = xOffset
            // A static 0.5 is a common launcher placeholder. Wait for a real transition.
            if (!nativeOffsetActive) {
                if (previous < 0f) {
                    if (xOffset == 1f || (xOffset == 0f && settings.detectedScrollMode != "智能手势接管")) {
                        rememberPage(xOffset.toInt())
                        renderer.setScrollTarget(xOffset, immediate = true)
                    }
                    return
                }
                if (abs(xOffset - previous) < 0.001f || xOffset == 0.5f) return
                nativeOffsetActive = true
                EnvRepository.updateScrollModeTelemetry(applicationContext, "系统原生同步")
            }
            lastTouchActivityMs = SystemClock.uptimeMillis()
            // The launcher already supplies eased positions. Avoid a second trailing animation.
            renderer.setScrollTarget(xOffset, immediate = true)
            virtualPageIndex = if (xOffset >= 0.5f) 1 else 0
            if (xOffset == 0f || xOffset == 1f) rememberPage(virtualPageIndex)
        }

        override fun onZoomChanged(zoom: Float) {
            super.onZoomChanged(zoom)
            renderer.setLauncherZoom(zoom)
            lastTouchActivityMs = SystemClock.uptimeMillis()
        }

        private fun cancelTouch() {
            velocityTracker?.recycle()
            velocityTracker = null
            if (draggingHorizontal && !nativeOffsetActive) {
                renderer.setScrollTarget(virtualPageIndex.toFloat(), animatedCommit = true)
            }
            draggingHorizontal = false
            ignoreSwipeGesture = true
        }

        override fun onTouchEvent(event: MotionEvent) {
            super.onTouchEvent(event)
            if (isLockedNow || isPreview) return

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    velocityTracker?.recycle()
                    velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                    downX = event.x
                    downY = event.y
                    lastDx = 0f
                    lastDy = 0f
                    maxTravel = 0f
                    downTime = event.eventTime
                    draggingHorizontal = false
                    val edge = surfaceWidth * 0.04f
                    ignoreSwipeGesture = downX < edge || downX > surfaceWidth - edge || downY > surfaceHeight * 0.963f
                }
                MotionEvent.ACTION_POINTER_DOWN -> cancelTouch()
                MotionEvent.ACTION_MOVE -> {
                    val tracker = velocityTracker ?: return
                    tracker.addMovement(event)
                    val dx = event.x - downX
                    val dy = event.y - downY
                    lastDx = dx
                    lastDy = dy
                    maxTravel = max(maxTravel, max(abs(dx), abs(dy)))
                    if (!settings.twoScreenSwipeEnabled || nativeOffsetActive || ignoreSwipeGesture) return

                    if (!draggingHorizontal) {
                        if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                            ignoreSwipeGesture = true
                            return
                        }
                        if (abs(dx) <= touchSlop || abs(dx) <= abs(dy) * 1.2f) return
                        if ((virtualPageIndex == 0 && dx > 0f) || (virtualPageIndex == 1 && dx < 0f)) return
                        draggingHorizontal = true
                        if (settings.detectedScrollMode != "智能手势接管") {
                            EnvRepository.updateScrollModeTelemetry(applicationContext, "智能手势接管")
                        }
                    }
                    lastTouchActivityMs = SystemClock.uptimeMillis()
                    renderer.setScrollTarget(PortraitMotion.drag(virtualPageIndex.toFloat(), dx, surfaceWidth.toFloat()))
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val tracker = velocityTracker ?: return
                    val cancelled = event.actionMasked == MotionEvent.ACTION_CANCEL
                    // HyperOS may send a synthetic (0,0) cancel when the launcher takes the fling.
                    // Only measured movement may count, never the artificial jump to the origin.
                    if (!cancelled) tracker.addMovement(event)
                    tracker.computeCurrentVelocity(1000)
                    val vx = tracker.xVelocity
                    tracker.recycle()
                    velocityTracker = null

                    val dx = if (cancelled) lastDx else event.x - downX
                    val dy = if (cancelled) lastDy else event.y - downY
                    val horizontal = abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.2f
                    if (settings.twoScreenSwipeEnabled && !nativeOffsetActive && !ignoreSwipeGesture &&
                        (draggingHorizontal || horizontal)) {
                        val start = virtualPageIndex.toFloat()
                        val end = if (horizontal) PortraitMotion.release(start, dx, vx, surfaceWidth.toFloat(), touchSlop) else start
                        rememberPage(end.toInt())
                        renderer.setScrollTarget(end, animatedCommit = true)
                        lastTouchActivityMs = SystemClock.uptimeMillis()
                    } else if (!cancelled && !ignoreSwipeGesture && event.eventTime - downTime < 260L &&
                        maxTravel < touchSlop && max(abs(dx), abs(dy)) < touchSlop) {
                        renderer.addWaterRipple(event.x, event.y)
                        lastTouchActivityMs = SystemClock.uptimeMillis()
                    }
                    draggingHorizontal = false
                }
            }
        }

        override fun onComputeColors(): WallpaperColors {
            return renderer.computeDynamicWallpaperColors()
        }

        override fun onWallpaperFlagsChanged(which: Int) {
            super.onWallpaperFlagsChanged(which)
            Log.d(TAG, "onWallpaperFlagsChanged: which=$which")
        }

        override fun onEnvChanged(state: EnvState) {
            renderer.updateEnv(state)
            maybeNotifyColors(force = true)
            lastTouchActivityMs = SystemClock.uptimeMillis()
        }

        override fun onSettingsChanged(settings: InteractionSettings) {
            applySettings(settings)
        }

        override fun onSensorChanged(event: SensorEvent) {
            if (!settings.gyroEnabled || !isVisibleNow) return
            SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
            SensorManager.getOrientation(rotMatrix, orientAngles)
            val pitch = orientAngles[1] // rad
            val roll = orientAngles[2]  // rad

            if (!gyroInitialized) {
                gyroBasePitch = pitch
                gyroBaseRoll = roll
                gyroInitialized = true
                return
            }

            // Gently recenter baseline over ~4s so posture shifts never pin the view to an edge
            gyroBasePitch += (pitch - gyroBasePitch) * 0.012f
            gyroBaseRoll += (roll - gyroBaseRoll) * 0.012f

            val dRoll = ((roll - gyroBaseRoll) / 0.22f).coerceIn(-1f, 1f)
            val dPitch = ((pitch - gyroBasePitch) / 0.22f).coerceIn(-1f, 1f)
            if (abs(dRoll) > 0.05f || abs(dPitch) > 0.05f) {
                lastGyroMotionMs = SystemClock.uptimeMillis()
            }
            renderer.setGyroTarget(dRoll, dPitch)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        override fun onDestroy() {
            velocityTracker?.recycle()
            velocityTracker = null
            EnvRepository.removeListener(this)
            unregisterReceivers()
            unregisterGyro()
            glThread?.shutdown()
            glThread = null
            super.onDestroy()
        }

        private fun applySettings(newSettings: InteractionSettings) {
            if (settings.twoScreenSwipeEnabled != newSettings.twoScreenSwipeEnabled) {
                cancelTouch()
                nativeOffsetActive = false
                lastRawOffset = -1f
                rememberPage(0)
                renderer.setScrollTarget(0f, animatedCommit = true)
            }
            val gyroChanged = settings.gyroEnabled != newSettings.gyroEnabled
            val lockTintChanged = settings.lockClockAutoTintEnabled != newSettings.lockClockAutoTintEnabled
            settings = newSettings
            renderer.updateSettings(newSettings)
            if (lockTintChanged && newSettings.lockClockAutoTintEnabled && !isPreview) {
                HyperOsLockClockSync.sync(applicationContext, EnvRepository.load(applicationContext), newSettings)
            }
            if (!gyroChanged) return
            if (newSettings.gyroEnabled && isVisibleNow) {
                registerGyroIfNeeded()
            } else {
                unregisterGyro()
                renderer.setGyroTarget(0f, 0f)
            }
        }

        private fun registerGyroIfNeeded() {
            if (!settings.gyroEnabled || rotSensor == null) return
            gyroInitialized = false
            sensorManager?.registerListener(this, rotSensor, SensorManager.SENSOR_DELAY_GAME)
        }

        private fun unregisterGyro() {
            sensorManager?.unregisterListener(this)
            renderer.setGyroTarget(0f, 0f)
        }

        private fun registerReceivers() {
            if (receiversRegistered) return
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_TIME_TICK)
                addAction(EnvRepository.ACTION_ENV_UPDATED)
                addAction(EnvRepository.ACTION_SETTINGS_UPDATED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                applicationContext.registerReceiver(systemReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                applicationContext.registerReceiver(systemReceiver, filter)
            }
            receiversRegistered = true
        }

        private fun unregisterReceivers() {
            if (!receiversRegistered) return
            runCatching { applicationContext.unregisterReceiver(systemReceiver) }
            receiversRegistered = false
        }

        private fun maybeNotifyColors(force: Boolean) {
            val now = SystemClock.uptimeMillis()
            val isNightNow = renderer.isNightOrStormPalette()
            val paletteFlipped = lastNotifiedNight != isNightNow
            if (force || paletteFlipped || now - lastColorNotifyMs > 60_000L) {
                lastColorNotifyMs = now
                lastNotifiedNight = isNightNow
                runCatching { notifyColorsChanged() }
                if (!isPreview) {
                    HyperOsLockClockSync.sync(applicationContext, EnvRepository.load(applicationContext), settings)
                }
            }
        }

        private fun pokeWidgetUpdate() {
            try {
                val cls = Class.forName("com.qianli.wallpaper.widget.QianliWeatherWidgetProvider")
                val method = cls.getMethod("updateAll", Context::class.java)
                method.invoke(null, applicationContext)
            } catch (_: Throwable) {
            }
        }

        // ---------------------------------------------------------------------
        // Dedicated EGL14 OpenGL ES 3.0 Thread with Adaptive 90/60/30/0Hz Pacing
        // ---------------------------------------------------------------------
        private inner class GlRenderThread(private val holder: SurfaceHolder) : Thread("QianliGL") {
            private val lock = Object()
            @Volatile private var running = true
            @Volatile private var paused = !isVisibleNow
            @Volatile private var pendingW = surfaceWidth
            @Volatile private var pendingH = surfaceHeight
            @Volatile private var sizeDirty = true

            private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
            private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
            private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
            private var currentSurfaceFps = 0f

            fun setPaused(p: Boolean) {
                synchronized(lock) {
                    paused = p
                    lock.notifyAll()
                }
            }

            fun onResize(w: Int, h: Int) {
                synchronized(lock) {
                    pendingW = w
                    pendingH = h
                    sizeDirty = true
                    lock.notifyAll()
                }
            }

            fun shutdown() {
                synchronized(lock) {
                    running = false
                    paused = false
                    lock.notifyAll()
                }
                runCatching { join(1200L) }
            }

            override fun run() {
                if (!initEgl()) {
                    Log.e(TAG, "EGL14 initialization failed")
                    return
                }
                try {
                    renderer.initGlResources()
                    while (running) {
                        synchronized(lock) {
                            while (running && paused) {
                                try {
                                    lock.wait()
                                } catch (_: InterruptedException) {
                                }
                            }
                        }
                        if (!running) break

                        if (sizeDirty) {
                            sizeDirty = false
                            renderer.resize(pendingW, pendingH)
                        }

                        val frameStartMs = SystemClock.uptimeMillis()
                        val targetFps = chooseAdaptiveFps(frameStartMs)
                        applySurfaceFrameRate(targetFps)

                        renderer.drawFrame()
                        EGL14.eglSwapBuffers(eglDisplay, eglSurface)

                        val frameBudgetMs = (1000f / targetFps).toLong()
                        val spentMs = SystemClock.uptimeMillis() - frameStartMs
                        val sleepMs = frameBudgetMs - spentMs
                        if (sleepMs > 1L) {
                            synchronized(lock) {
                                if (running && !paused) {
                                    try {
                                        lock.wait(sleepMs)
                                    } catch (_: InterruptedException) {
                                    }
                                }
                            }
                        }
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "GL render loop crashed: ${t.message}", t)
                } finally {
                    runCatching { renderer.release() }
                    destroyEgl()
                }
            }

            private fun chooseAdaptiveFps(nowMs: Long): Float {
                if (renderer.isHighActivity || (nowMs - lastTouchActivityMs) < 900L) {
                    return 90f // Silky high-refresh glide matching HyperOS frameRateCategoryRate.high=90
                }
                if (renderer.hasActiveWeatherParticles() || renderer.hasActiveRipples() ||
                    (settings.gyroEnabled && (nowMs - lastGyroMotionMs) < 1200L)
                ) {
                    return 60f
                }
                return 30f // Drops natively onto REDMI Turbo 4 hardware 30Hz OLED mode!
            }

            private fun applySurfaceFrameRate(fps: Float) {
                if (abs(fps - currentSurfaceFps) < 1f) return
                currentSurfaceFps = fps
                val surf = holder.surface
                if (surf != null && surf.isValid) {
                    runCatching {
                        surf.setFrameRate(
                            fps,
                            Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                            Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS
                        )
                    }
                }
            }

            private fun initEgl(): Boolean {
                eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
                val ver = IntArray(2)
                if (!EGL14.eglInitialize(eglDisplay, ver, 0, ver, 1)) return false

                val configAttribs = intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, 0x0040, // EGL_OPENGL_ES3_BIT_KHR
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 0,
                    EGL14.EGL_NONE
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val num = IntArray(1)
                if (!EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, num, 0) || num[0] <= 0) {
                    return false
                }
                val cfg = configs[0] ?: return false

                val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
                eglContext = EGL14.eglCreateContext(eglDisplay, cfg, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
                if (eglContext == EGL14.EGL_NO_CONTEXT) return false

                val surfAttribs = intArrayOf(EGL14.EGL_NONE)
                eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, cfg, holder, surfAttribs, 0)
                if (eglSurface == EGL14.EGL_NO_SURFACE) return false

                return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
            }

            private fun destroyEgl() {
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                    if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                    EGL14.eglTerminate(eglDisplay)
                }
                eglSurface = EGL14.EGL_NO_SURFACE
                eglContext = EGL14.EGL_NO_CONTEXT
                eglDisplay = EGL14.EGL_NO_DISPLAY
            }
        }
    }
}
