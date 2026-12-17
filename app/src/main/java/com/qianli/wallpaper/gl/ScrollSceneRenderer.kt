package com.qianli.wallpaper.gl

import android.app.WallpaperColors
import android.content.Context
import android.graphics.Color
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.Log
import com.qianli.wallpaper.data.Atmosphere
import com.qianli.wallpaper.data.EnvRepository
import com.qianli.wallpaper.data.EnvState
import com.qianli.wallpaper.data.InteractionSettings
import com.qianli.wallpaper.data.Season
import com.qianli.wallpaper.data.WeatherType
import com.qianli.wallpaper.night.NightPlan
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Random
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * Shared OpenGL ES 3.0 Renderer used identically by BOTH:
 *  - QianliWallpaperService (Lock Screen + 2-Screen Home Scroll)
 *  - MainActivity live preview GLSurfaceView
 */
class ScrollSceneRenderer(private val context: Context) : GLSurfaceView.Renderer {

    companion object {
        private const val TAG = "QianliRenderer"
        private const val MAX_PARTICLES = 140
        private const val MAX_RIPPLES = 6
    }

    private var sceneProgram = 0
    private var particleProgram = 0
    private var quadVbo = 0
    private var particleSeedVbo = 0
    private var artPack: LoadedArtPack? = null

    private var viewWidth = 1220
    private var viewHeight = 2712

    // Uniform locations (Scene)
    private var uFarTex = -1
    private var uMidTex = -1
    private var uNearTex = -1
    private var uMaskEnvTex = -1
    private var uMaskEmissiveTex = -1
    private var uNoiseTex = -1
    private var uResolution = -1
    private var uMidAspect = -1
    private var uTime = -1
    private var uScrollPos = -1
    private var uUnlockProgress = -1
    private var uMidCrop = -1
    private var uGyro = -1
    private var uDayArc = -1
    private var uSolarElev = -1
    private var uDawnDusk = -1
    private var uNightFactor = -1
    private var uMoonLevel = -1
    private var uQuiet = -1
    private var quiet = 0f
    private var uSeasonPhase = -1
    private var uTempNorm = -1
    private var uCloudCover = -1
    private var uFogWeight = -1
    private var uValleyMist = -1
    private var uPigment = -1
    private var uRainWeight = -1
    private var uThunderWeight = -1
    private var uSnowWeight = -1
    private var uWindSpeed = -1
    private var uLightning = -1
    private var uHomeScrim = -1
    private var uRipplesLoc = -1

    // Uniform locations (Particles)
    private var pResolution = -1
    private var pTime = -1
    private var pScrollPos = -1
    private var pGyro = -1
    private var pWindSpeed = -1
    private var pMode = -1
    private var pIntensity = -1
    private var pNightFactor = -1

    // Thread-safe volatile targets updated from UI/Wallpaper thread
    @Volatile private var targetEnv: EnvState = EnvRepository.load(context)
    @Volatile private var settings: InteractionSettings = EnvRepository.loadSettings(context)
    private val motion = PortraitMotion()
    @Volatile private var lastCrop: PortraitMotion.Crop? = null
    @Volatile private var targetZoom = 0.0f
    @Volatile private var targetGyroX = 0.0f
    @Volatile private var targetGyroY = 0.0f

    // Smoothed GL-thread state
    private var pose = PortraitMotion.Pose(0f, 1f, false)
    @Volatile var onPoseChanged: ((PortraitMotion.Pose) -> Unit)? = null
    private var curZoom = 0.0f
    private var curGyroX = 0.0f
    private var curGyroY = 0.0f

    private var curHour = 10.0f
    private var curSeasonPhase = 0.35f
    private var curTempNorm = 0.55f
    private var curCloud = 0.22f
    private var curFog = 0f
    private var curMist = 0f
    private var curPigment = 0.90f
    private var clockState: EnvState? = null
    private var clockSecond = Long.MIN_VALUE
    private var cityHour = 10f
    private var deviceHour = 10f
    private var desiredSeason = 0f
    private var curRain = 0f
    private var curThunder = 0f
    private var curSnow = 0f
    private var curWind = 0.6f
    private var curLightning = 0f
    private var nextLightningAt = 6.0f

    private var elapsedSec = 0f
    private var lastFrameNanos = 0L

    // Interactive tap-on-water ripple ring pool: 6 x (midU, midV, ageSec, strength)
    private val rippleLock = Any()
    private val ripples = FloatArray(MAX_RIPPLES * 4)
    private var rippleCursor = 0

    @Volatile var isHighActivity: Boolean = false
        private set

    fun updateEnv(state: EnvState) {
        targetEnv = state
    }

    fun updateSettings(newSettings: InteractionSettings) {
        settings = newSettings
    }

    fun setScrollTarget(pos: Float, immediate: Boolean = false, animatedCommit: Boolean = false) {
        motion.move(pos, immediate, animatedCommit)
    }

    fun setLockState(locked: Boolean, immediate: Boolean = false) {
        motion.setLock(locked, immediate)
    }

    fun setLauncherZoom(zoom: Float) {
        targetZoom = zoom.coerceIn(0f, 1f)
    }

    fun setGyroTarget(gx: Float, gy: Float) {
        targetGyroX = gx.coerceIn(-1f, 1f)
        targetGyroY = gy.coerceIn(-1f, 1f)
    }

    fun addWaterRipple(screenX: Float, screenY: Float) {
        if (!settings.touchRipplesEnabled) return
        // Hit-test the exact crop last sent to GL, including tilt and launcher zoom.
        val crop = lastCrop ?: return
        val midU = crop.u(screenX / viewWidth)
        val midV = crop.v(screenY / viewHeight)

        synchronized(rippleLock) {
            val base = rippleCursor * 4
            ripples[base] = midU
            ripples[base + 1] = midV
            ripples[base + 2] = 0.0f
            ripples[base + 3] = 1.0f
            rippleCursor = (rippleCursor + 1) % MAX_RIPPLES
        }
    }

    fun hasActiveRipples(): Boolean {
        synchronized(rippleLock) {
            for (i in 0 until MAX_RIPPLES) {
                if (ripples[i * 4 + 3] > 0.01f && ripples[i * 4 + 2] < 2.6f) return true
            }
        }
        return false
    }

    fun hasActiveWeatherParticles(): Boolean {
        val w = targetEnv.weatherType
        return w == WeatherType.RAIN || w == WeatherType.THUNDER || w == WeatherType.SNOW
    }

    fun isUsingRealArt(): Boolean = artPack?.usingRealArt == true

    fun isNightOrStormPalette(): Boolean = targetEnv.useLightInk

    fun computeDynamicWallpaperColors(): WallpaperColors {
        val isDark = isNightOrStormPalette()
        return if (isDark) {
            // Night / Storm: deep Song indigo-celadon -> HyperOS keeps luminous 月白 white clock text
            WallpaperColors(
                Color.valueOf(Color.rgb(18, 30, 46)),
                Color.valueOf(Color.rgb(42, 66, 78)),
                Color.valueOf(Color.rgb(178, 74, 59)),
                WallpaperColors.HINT_SUPPORTS_DARK_THEME
            )
        } else {
            // Daytime pure silk sky: report #2F4A48 / #A8432F / #E9E4D6 + HINT_SUPPORTS_DARK_TEXT
            // so HyperOS auto-color switches lock clock & status bar to crisp dark ink!
            WallpaperColors(
                Color.valueOf(Color.rgb(47, 74, 72)),
                Color.valueOf(Color.rgb(168, 67, 47)),
                Color.valueOf(Color.rgb(233, 228, 214)),
                WallpaperColors.HINT_SUPPORTS_DARK_TEXT
            )
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        initGlResources()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        resize(width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        drawFrame()
    }

    fun initGlResources() {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        sceneProgram = linkProgram(ShaderSources.SCENE_VERTEX, ShaderSources.SCENE_FRAGMENT, "Scene")
        particleProgram = linkProgram(ShaderSources.PARTICLE_VERTEX, ShaderSources.PARTICLE_FRAGMENT, "Particles")

        // Cache Scene uniform locations
        uFarTex = GLES30.glGetUniformLocation(sceneProgram, "uFarTex")
        uMidTex = GLES30.glGetUniformLocation(sceneProgram, "uMidTex")
        uNearTex = GLES30.glGetUniformLocation(sceneProgram, "uNearTex")
        uMaskEnvTex = GLES30.glGetUniformLocation(sceneProgram, "uMaskEnvTex")
        uMaskEmissiveTex = GLES30.glGetUniformLocation(sceneProgram, "uMaskEmissiveTex")
        uNoiseTex = GLES30.glGetUniformLocation(sceneProgram, "uNoiseTex")
        uResolution = GLES30.glGetUniformLocation(sceneProgram, "uResolution")
        uMidAspect = GLES30.glGetUniformLocation(sceneProgram, "uMidAspect")
        uTime = GLES30.glGetUniformLocation(sceneProgram, "uTime")
        uScrollPos = GLES30.glGetUniformLocation(sceneProgram, "uScrollPos")
        uUnlockProgress = GLES30.glGetUniformLocation(sceneProgram, "uUnlockProgress")
        uMidCrop = GLES30.glGetUniformLocation(sceneProgram, "uMidCrop")
        uGyro = GLES30.glGetUniformLocation(sceneProgram, "uGyro")
        uDayArc = GLES30.glGetUniformLocation(sceneProgram, "uDayArc")
        uSolarElev = GLES30.glGetUniformLocation(sceneProgram, "uSolarElev")
        uDawnDusk = GLES30.glGetUniformLocation(sceneProgram, "uDawnDusk")
        uNightFactor = GLES30.glGetUniformLocation(sceneProgram, "uNightFactor")
        uMoonLevel = GLES30.glGetUniformLocation(sceneProgram, "uMoonLevel")
        uQuiet = GLES30.glGetUniformLocation(sceneProgram, "uQuiet")
        uSeasonPhase = GLES30.glGetUniformLocation(sceneProgram, "uSeasonPhase")
        uTempNorm = GLES30.glGetUniformLocation(sceneProgram, "uTempNorm")
        uCloudCover = GLES30.glGetUniformLocation(sceneProgram, "uCloudCover")
        uFogWeight = GLES30.glGetUniformLocation(sceneProgram, "uFogWeight")
        uValleyMist = GLES30.glGetUniformLocation(sceneProgram, "uValleyMist")
        uPigment = GLES30.glGetUniformLocation(sceneProgram, "uPigment")
        uRainWeight = GLES30.glGetUniformLocation(sceneProgram, "uRainWeight")
        uThunderWeight = GLES30.glGetUniformLocation(sceneProgram, "uThunderWeight")
        uSnowWeight = GLES30.glGetUniformLocation(sceneProgram, "uSnowWeight")
        uWindSpeed = GLES30.glGetUniformLocation(sceneProgram, "uWindSpeed")
        uLightning = GLES30.glGetUniformLocation(sceneProgram, "uLightning")
        uHomeScrim = GLES30.glGetUniformLocation(sceneProgram, "uHomeScrim")
        uRipplesLoc = GLES30.glGetUniformLocation(sceneProgram, "uRipples")

        // Cache Particle uniform locations
        pResolution = GLES30.glGetUniformLocation(particleProgram, "uResolution")
        pTime = GLES30.glGetUniformLocation(particleProgram, "uTime")
        pScrollPos = GLES30.glGetUniformLocation(particleProgram, "uScrollPos")
        pGyro = GLES30.glGetUniformLocation(particleProgram, "uGyro")
        pWindSpeed = GLES30.glGetUniformLocation(particleProgram, "uWindSpeed")
        pMode = GLES30.glGetUniformLocation(particleProgram, "uMode")
        pIntensity = GLES30.glGetUniformLocation(particleProgram, "uIntensity")
        pNightFactor = GLES30.glGetUniformLocation(particleProgram, "uNightFactor")

        // Fullscreen quad VBO
        val quad = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val bufs = IntArray(2)
        GLES30.glGenBuffers(2, bufs, 0)
        quadVbo = bufs[0]
        particleSeedVbo = bufs[1]

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, toFloatBuffer(quad), GLES30.GL_STATIC_DRAW)

        // Particle instance seeds (deterministic painterly distribution)
        val rng = Random(20260401L)
        val seeds = FloatArray(MAX_PARTICLES * 4)
        for (i in 0 until MAX_PARTICLES) {
            seeds[i * 4] = rng.nextFloat()
            seeds[i * 4 + 1] = rng.nextFloat()
            seeds[i * 4 + 2] = rng.nextFloat()
            seeds[i * 4 + 3] = rng.nextFloat()
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, particleSeedVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, seeds.size * 4, toFloatBuffer(seeds), GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        artPack?.release()
        artPack = ArtAssetLoader.loadAll(context)
        snapEnvImmediately(targetEnv)
        lastFrameNanos = System.nanoTime()
    }

    fun resize(width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
    }

    fun drawFrame() {
        val pack = artPack ?: return
        if (sceneProgram == 0 || particleProgram == 0) return

        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0.016f else ((now - lastFrameNanos) / 1e9f).coerceIn(0.001f, 0.08f)
        lastFrameNanos = now
        elapsedSec += dt * (1f - 0.57f * quiet)

        stepSimulation(dt)

        GLES30.glClearColor(0.04f, 0.06f, 0.09f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        // --- PASS 1: Layered 4D Landscape Composite ---
        GLES30.glUseProgram(sceneProgram)
        bindTex(0, pack.farTexId, uFarTex)
        bindTex(1, pack.midTexId, uMidTex)
        bindTex(2, pack.nearTexId, uNearTex)
        bindTex(3, pack.maskEnvTexId, uMaskEnvTex)
        bindTex(4, pack.maskEmissiveTexId, uMaskEmissiveTex)
        bindTex(5, pack.noiseTexId, uNoiseTex)

        val env = targetEnv
        val nightFactor = env.nightFactor(curHour)
        val dawnDusk = computeDawnDusk(curHour, env.sunriseHour, env.sunsetHour)
        val solarElev = computeSolarElev(curHour, env.sunriseHour, env.sunsetHour)
        val scrim = if (settings.homeScrimEnabled) settings.homeScrimStrength else 0f

        GLES30.glUniform2f(uResolution, viewWidth.toFloat(), viewHeight.toFloat())
        GLES30.glUniform2f(uMidAspect, pack.midAspect, pack.farAspect)
        GLES30.glUniform1f(uTime, elapsedSec)
        val crop = pose.crop(viewWidth.toFloat() / viewHeight, pack.midAspect, curZoom, curGyroX, curGyroY)
        lastCrop = crop
        GLES30.glUniform1f(uScrollPos, pose.scroll)
        GLES30.glUniform1f(uUnlockProgress, pose.home)
        GLES30.glUniform4f(uMidCrop, crop.x, crop.y, crop.width, crop.height)
        GLES30.glUniform2f(uGyro, curGyroX, curGyroY)

        GLES30.glUniform1f(uDayArc, env.solarArc(curHour))
        GLES30.glUniform1f(uSolarElev, solarElev)
        GLES30.glUniform1f(uDawnDusk, dawnDusk)
        GLES30.glUniform1f(uNightFactor, nightFactor)
        GLES30.glUniform1f(uMoonLevel, settings.moonLevel / 60f)
        GLES30.glUniform1f(uQuiet, quiet)
        GLES30.glUniform1f(uSeasonPhase, curSeasonPhase)
        GLES30.glUniform1f(uTempNorm, curTempNorm)

        GLES30.glUniform1f(uCloudCover, curCloud)
        GLES30.glUniform1f(uFogWeight, curFog)
        GLES30.glUniform1f(uValleyMist, curMist)
        GLES30.glUniform1f(uPigment, curPigment)
        GLES30.glUniform1f(uRainWeight, curRain)
        GLES30.glUniform1f(uThunderWeight, curThunder)
        GLES30.glUniform1f(uSnowWeight, curSnow)
        GLES30.glUniform1f(uWindSpeed, curWind)
        GLES30.glUniform1f(uLightning, curLightning)
        GLES30.glUniform1f(uHomeScrim, scrim)

        synchronized(rippleLock) {
            GLES30.glUniform4fv(uRipplesLoc, MAX_RIPPLES, ripples, 0)
        }

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glVertexAttribDivisor(0, 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // --- PASS 2: Instanced Weather / Seasonal Particles (1 draw call per active layer) ---
        drawParticles(nightFactor)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun drawParticles(nightFactor: Float) {
        GLES30.glUseProgram(particleProgram)
        GLES30.glUniform2f(pResolution, viewWidth.toFloat(), viewHeight.toFloat())
        GLES30.glUniform1f(pTime, elapsedSec)
        GLES30.glUniform1f(pScrollPos, pose.scroll)
        GLES30.glUniform2f(pGyro, curGyroX, curGyroY)
        GLES30.glUniform1f(pWindSpeed, curWind)
        GLES30.glUniform1f(pNightFactor, nightFactor)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glVertexAttribDivisor(0, 0)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, particleSeedVbo)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glVertexAttribDivisor(1, 1)

        val rainAmp = max(curRain, curThunder)
        if (rainAmp > 0.05f) {
            // Depth Plane 2: Mid hair-thin painterly Song ink rain threads
            emitParticleBatch(mode = 0, count = (42 + rainAmp * 78).toInt().coerceAtMost(MAX_PARTICLES), intensity = rainAmp)
            // Depth Plane 3: Near sparse defocused rain wisps
            emitParticleBatch(mode = 6, count = (8 + rainAmp * 10).toInt().coerceAtMost(20), intensity = rainAmp)
        }
        if (curSnow > 0.05f) {
            emitParticleBatch(mode = 1, count = (40 + curSnow * 85).toInt().coerceAtMost(MAX_PARTICLES), intensity = curSnow)
        }

        val calmFactor = (1f - max(rainAmp, curSnow)).coerceIn(0f, 1f)
        if (calmFactor > 0.15f) {
            when (targetEnv.season) {
                Season.SPRING -> emitParticleBatch(mode = 2, count = 16, intensity = calmFactor * 0.74f)
                Season.AUTUMN -> emitParticleBatch(mode = 3, count = 14, intensity = calmFactor * 0.74f)
                Season.SUMMER -> if (nightFactor > 0.45f) {
                    emitParticleBatch(mode = 4, count = 14, intensity = calmFactor * nightFactor)
                }
                Season.WINTER -> Unit
            }
            // Distant gliding Song ink egrets (白鹭) in clear/cloudy daylight
            if (nightFactor < 0.35f && curFog < 0.45f) {
                emitParticleBatch(mode = 5, count = 4, intensity = calmFactor * (1f - nightFactor * 2f).coerceIn(0f, 1f))
            }
        }
        GLES30.glVertexAttribDivisor(1, 0)
    }

    private fun emitParticleBatch(mode: Int, count: Int, intensity: Float) {
        if (count <= 0 || intensity <= 0.01f) return
        GLES30.glUniform1i(pMode, mode)
        GLES30.glUniform1f(pIntensity, intensity)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, count)
    }

    // Avoid creating Calendars at frame rate. Live lighting uses the selected city's local
    // time, while bedtime lock/silence and the actual clock must follow the device.
    private fun updateClock(env: EnvState) {
        val now = System.currentTimeMillis()
        if (env === clockState && (env.isPreviewMode || now / 1000 == clockSecond)) return
        clockState = env
        clockSecond = now / 1000
        cityHour = if (env.isPreviewMode) env.hourFloat else
            EnvRepository.currentHourFloat(Atmosphere.localCalendar(env.weatherZoneId, now))
        deviceHour = if (env.weatherZoneId == null) cityHour else EnvRepository.currentHourFloat()
        desiredSeason = EnvRepository.computeSeasonPhase(env)
    }

    private fun pigment(level: Int): Float = when (level) {
        0 -> 0.42f
        2 -> 1.10f
        else -> 0.90f
    }

    private fun stepSimulation(dt: Float) {
        val env = targetEnv
        val kFast = 1f - exp(-dt * 12f)
        val kMed = 1f - exp(-dt * 4.0f)
        val kEnv = 1f - exp(-dt * 2.5f)

        val previous = pose
        pose = motion.advance(dt)
        if (previous != pose) onPoseChanged?.invoke(pose)
        curZoom += (targetZoom - curZoom) * kFast

        // Gyroscope smoothing (zero when disabled)
        val amplitude = if (settings.gyroEnabled) (0.20f + 0.80f * pose.home) else 0f
        val gxT = targetGyroX * amplitude
        val gyT = targetGyroY * amplitude
        curGyroX += (gxT - curGyroX) * (1f - exp(-dt * 7.5f))
        curGyroY += (gyT - curGyroY) * (1f - exp(-dt * 7.5f))

        // 4D environment smooth blending (live clock updates hour continuously)
        updateClock(env)
        quiet = if (settings.nightMooring && !env.isPreviewMode) NightPlan.quiet(deviceHour) else 0f
        curHour = lerpAngle24(curHour, cityHour, kMed)
        val seasonDelta = (desiredSeason - curSeasonPhase + 6f) % 4f - 2f
        curSeasonPhase = (curSeasonPhase + seasonDelta * kEnv + 4f) % 4f
        curMist += (Atmosphere.mist(env, curHour) - curMist) * kEnv
        curPigment += (pigment(settings.pigmentLevel) - curPigment) * kMed
        val desiredTemp = ((env.temperatureC + 5f) / 43f).coerceIn(0f, 1f)
        curTempNorm += (desiredTemp - curTempNorm) * kEnv

        val w = env.weatherType
        curCloud += (env.cloudCover.coerceIn(0f, 1f) - curCloud) * kEnv
        curFog += ((if (w == WeatherType.FOG) 1f else 0f) - curFog) * kEnv
        curRain += ((if (w == WeatherType.RAIN || w == WeatherType.THUNDER) 1f else 0f) - curRain) * kEnv
        curThunder += ((if (w == WeatherType.THUNDER) 1f else 0f) - curThunder) * kEnv
        curSnow += ((if (w == WeatherType.SNOW) 1f else 0f) - curSnow) * kEnv
        val windNorm = (env.windSpeedKmh / 18f).coerceIn(0.25f, 1.9f)
        curWind += (windNorm - curWind) * kEnv

        // Subtle behind-peak sheet lightning during Thunder
        if (curThunder > 0.35f) {
            if (elapsedSec >= nextLightningAt) {
                curLightning = 1.0f
                nextLightningAt = elapsedSec + 5.5f + (abs(sin(elapsedSec * 7.3f)) * 7.5f)
            }
            curLightning *= exp(-dt * 6.5f)
        } else {
            curLightning = 0f
        }

        // Advance active tap-on-water ripples
        synchronized(rippleLock) {
            for (i in 0 until MAX_RIPPLES) {
                val base = i * 4
                if (ripples[base + 3] > 0.01f) {
                    ripples[base + 2] += dt
                    if (ripples[base + 2] >= 2.6f) {
                        ripples[base + 3] = 0f
                    }
                }
            }
        }

        isHighActivity = pose.moving || abs(targetZoom - curZoom) > 0.005f
    }

    private fun snapEnvImmediately(env: EnvState) {
        updateClock(env)
        curHour = cityHour
        curSeasonPhase = desiredSeason
        curMist = Atmosphere.mist(env, curHour)
        curPigment = pigment(settings.pigmentLevel)
        curTempNorm = ((env.temperatureC + 5f) / 43f).coerceIn(0f, 1f)
        curCloud = env.cloudCover
        val w = env.weatherType
        curFog = if (w == WeatherType.FOG) 1f else 0f
        curRain = if (w == WeatherType.RAIN || w == WeatherType.THUNDER) 1f else 0f
        curThunder = if (w == WeatherType.THUNDER) 1f else 0f
        curSnow = if (w == WeatherType.SNOW) 1f else 0f
        curWind = (env.windSpeedKmh / 18f).coerceIn(0.25f, 1.9f)
    }

    fun release() {
        lastCrop = null
        artPack?.release()
        artPack = null
        if (sceneProgram != 0) GLES30.glDeleteProgram(sceneProgram)
        if (particleProgram != 0) GLES30.glDeleteProgram(particleProgram)
        if (quadVbo != 0 || particleSeedVbo != 0) {
            GLES30.glDeleteBuffers(2, intArrayOf(quadVbo, particleSeedVbo), 0)
        }
        sceneProgram = 0
        particleProgram = 0
        quadVbo = 0
        particleSeedVbo = 0
    }

    private fun bindTex(unit: Int, texId: Int, uniformLoc: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glUniform1i(uniformLoc, unit)
    }

    private fun linkProgram(vsSrc: String, fsSrc: String, label: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSrc, "$label-VS")
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSrc, "$label-FS")
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Program link error [$label]: ${GLES30.glGetProgramInfoLog(prog)}")
            GLES30.glDeleteProgram(prog)
            return 0
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, src: String, label: String): Int {
        val sh = GLES30.glCreateShader(type)
        GLES30.glShaderSource(sh, src)
        GLES30.glCompileShader(sh)
        val status = IntArray(1)
        GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile error [$label]: ${GLES30.glGetShaderInfoLog(sh)}")
        }
        return sh
    }

    private fun computeDawnDusk(hour: Float, sunrise: Float, sunset: Float): Float {
        val dRise = exp(-((hour - sunrise) * (hour - sunrise)) / 1.35f)
        val dSet = exp(-((hour - sunset) * (hour - sunset)) / 1.45f)
        return max(dRise, dSet).coerceIn(0f, 1f)
    }

    private fun computeSolarElev(hour: Float, sunrise: Float, sunset: Float): Float {
        val noon = (sunrise + sunset) * 0.5f
        return cos((hour - noon) / 12f * PI.toFloat())
    }

    private fun lerpAngle24(cur: Float, dst: Float, t: Float): Float {
        var diff = dst - cur
        if (diff > 12f) diff -= 24f
        if (diff < -12f) diff += 24f
        return (cur + diff * t + 24f) % 24f
    }

    private fun toFloatBuffer(arr: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(arr.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(arr); position(0) }
}
