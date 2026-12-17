package com.qianli.wallpaper.data

import android.content.Context
import android.net.ConnectivityManager
import android.os.Looper
import com.qianli.wallpaper.widget.QianliWidgetRenderer
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Calendar

/** Synthetic observations only. No online forecast, device settings or real location. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EnvironmentTest {
    private val now = Instant.parse("2026-12-16T23:30:00Z").toEpochMilli()
    private lateinit var app: Context
    private val first = EnvState(
        cityName = "甲", latitude = 28.0, longitude = 120.0, weatherType = WeatherType.RAIN,
        humidity = 87f, visibilityM = 3800f, temperatureC = 11f, lastUpdatedMillis = now
    )
    private val second = EnvState(cityName = "乙", latitude = 39.0, longitude = 116.0)
    private fun decode(cur: String, daily: String = "") = Atmosphere.decode(
        first, """{"timezone":"Asia/Shanghai","current":{$cur},"daily":{$daily}}""", now
    )

    @Before fun isolate() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("qianli_env_prefs", 0).edit().clear().commit()
        shadowOf(app.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
    }

    @Test fun forecastUsesSelectedCityTimeAndMeasuredUnits() {
        val s = decode(
            """"temperature_2m":9.25,"weather_code":45,"cloud_cover":81,"relative_humidity_2m":97,"visibility":560,"wind_speed_10m":4.5""",
            """"sunrise":["2026-12-17T07:15"],"sunset":["2026-12-17T16:45"]"""
        )!!
        assertEquals(WeatherType.FOG, s.weatherType)
        assertEquals(97f, s.humidity)
        assertEquals(560f, s.visibilityM)
        assertEquals(0.81f, s.cloudCover, 0.0001f)
        assertEquals(4.5f, s.windSpeedKmh, 0f)
        assertEquals(7.5f, s.hourFloat, 0f)
        assertEquals(0f, s.solarArc(7.25f), 0f)
        assertEquals(0.5f, s.solarArc(12f), 0f)
        assertEquals(1f, s.solarArc(16.75f), 0f)
        assertEquals(now, s.lastUpdatedMillis)
        assertEquals("Asia/Shanghai", s.weatherZoneId)
    }

    @Test fun missingOptionalInputsAreNotZeroOrMadeUpReadings() {
        val s = decode(
            """"temperature_2m":0,"weather_code":3,"relative_humidity_2m":null,"visibility":-1,"wind_speed_10m":-3""",
            """"sunrise":["2026-12-17T06:2"],"sunset":["2026-12-17T28:91"]"""
        )!!
        assertNull(s.humidity)
        assertNull(s.visibilityM)
        assertEquals(0f, Atmosphere.mist(s), 0f)
        assertEquals(first.sunriseHour, s.sunriseHour, 0f)
        assertEquals(first.sunsetHour, s.sunsetHour, 0f)
        assertNull(decode(""""temperature_2m":19,"weather_code":0,"relative_humidity_2m":104""")!!.humidity)
        val zero = decode(""""temperature_2m":19,"weather_code":0,"relative_humidity_2m":0,"visibility":0""")!!
        assertEquals(0f, zero.humidity)
        assertEquals(0f, zero.visibilityM)
        assertTrue(Atmosphere.mist(zero) > 0f)
    }

    @Test fun partialResponsesDoNotBecomeFreshClearSky() {
        listOf("", "{}", "{bad", """{"current":{"temperature_2m":23}}""",
            """{"current":{"temperature_2m":null,"weather_code":0}}""",
            """{"current":{"temperature_2m":22,"weather_code":33}}""",
            """{"current":{"temperature_2m":22,"weather_code":2.1}}""").forEach {
            assertNull(Atmosphere.decode(first, it, now))
        }
    }

    @Test fun wmoGroupsRemainDistinct() {
        listOf(0, 2, 45, 61, 95, 85).forEachIndexed { i, wmo ->
            val s = decode(""""temperature_2m":12,"weather_code":$wmo""")!!
            assertEquals(WeatherType.entries[i], s.weatherType)
        }
    }

    @Test fun moistureIsContinuousBoundedAndCannotTurnClearWeatherIntoFog() {
        val base = first.copy(weatherType = WeatherType.CLEAR, hourFloat = 6.5f, windSpeedKmh = 2f, visibilityM = null)
        val dry = base.copy(humidity = 32f, temperatureC = -5f)
        val wet = base.copy(humidity = 96f)
        assertEquals(0f, Atmosphere.mist(dry), 0f)
        assertTrue(Atmosphere.mist(wet) > Atmosphere.mist(wet, 12f))
        assertTrue(Atmosphere.mist(wet) > Atmosphere.mist(wet.copy(windSpeedKmh = 30f)))
        assertTrue(Atmosphere.mist(wet) < Atmosphere.mist(wet.copy(visibilityM = 500f)))
        assertTrue(Atmosphere.mist(wet) > Atmosphere.mist(wet.copy(weatherType = WeatherType.RAIN)))
        assertEquals(WeatherType.CLEAR, wet.weatherType)
        for (w in WeatherType.entries) {
            for (vis in listOf<Float?>(null, 0f, 2000f, 20000f)) {
                var previous = 0f
                for (rh in 0..100) {
                    val density = Atmosphere.mist(wet.copy(humidity = rh.toFloat(), visibilityM = vis, weatherType = w))
                    assertTrue(density in previous..1f)
                    if (rh > 0) assertTrue(density - previous < 0.05f)
                    previous = density
                }
            }
        }
    }

    @Test fun oldCityFinishingLateNeverWinsAndCallersAreNotDropped() {
        val queue = ForecastRequests()
        val callbacks = mutableListOf<String?>()
        val commits = mutableListOf<String>()
        val a = queue.begin(first) { callbacks.add(it?.cityName) }!!
        val b = queue.begin(second) { callbacks.add(it?.cityName) }!!
        assertNull(queue.begin(second) { callbacks.add(it?.cityName) })
        queue.finish(b, second, second) { commits.add(it.cityName) }
        queue.finish(a, second, first) { commits.add(it.cityName) }
        assertEquals(listOf("乙"), commits)
        assertEquals(listOf("乙", "乙", null), callbacks)
        val retry = queue.begin(first, null)!!
        queue.finish(retry, second, first) { fail("city changed while offline") }
    }

    @Test fun oldRequestForSameNameDifferentCoordinatesIsRejected() {
        val queue = ForecastRequests()
        val ticket = queue.begin(first, null)!!
        queue.finish(ticket, first.copy(latitude = 36.0), first) { fail("different coordinates") }
    }

    @Test fun activeTrialSurvivesRefreshAndRestoresLatestLiveCacheOffline() {
        EnvironmentCache.storeLive(app, first, activate = true)
        val trial = first.copy(isPreviewMode = true, weatherType = WeatherType.SNOW,
            season = Season.WINTER, temperatureC = -2f, hourFloat = 21f, humidity = 75f, visibilityM = null)
        EnvironmentCache.storePreview(app, trial)
        val newer = first.copy(temperatureC = 18f, humidity = 92f, visibilityM = 1234f, lastUpdatedMillis = now + 3000)
        EnvironmentCache.storeLive(app, newer, activate = false)
        assertEquals(WeatherType.SNOW, EnvRepository.load(app).weatherType)
        assertEquals("大雪", EnvRepository.load(app).solarTerm)
        assertEquals(0L, EnvRepository.load(app).lastUpdatedMillis)
        EnvRepository.useLive(app)
        val restored = EnvRepository.load(app)
        assertFalse(restored.isPreviewMode)
        assertEquals(WeatherType.RAIN, restored.weatherType)
        assertEquals(92f, restored.humidity)
        assertEquals(1234f, restored.visibilityM)
        assertEquals(18f, restored.temperatureC, 0f)
        assertEquals(now + 3000L, restored.lastUpdatedMillis)
    }

    @Test fun offlineCityChangeCannotRelabelThePreviousObservation() {
        EnvironmentCache.storeLive(app, first, activate = true)
        var count = 0
        EnvRepository.selectCity(app, CityOption("乙", "", 39.0, 116.0)) { count++; assertNull(it) }
        shadowOf(Looper.getMainLooper()).idle()
        val state = EnvRepository.load(app)
        assertEquals(1, count)
        assertEquals("乙", state.cityName)
        assertFalse(state.hasWeather)
        assertNull(state.humidity)
        assertNull(state.visibilityM)
        assertTrue(QianliWidgetRenderer.buildAccessibilitySummary(state, Calendar.getInstance()).contains("待同步"))
    }

    @Test fun widgetClearlyDistinguishesLiveOldAndSimulatedData() {
        val cal = Calendar.getInstance()
        val base = first.copy(lastUpdatedMillis = System.currentTimeMillis())
        fun summary(s: EnvState) = QianliWidgetRenderer.buildAccessibilitySummary(s, cal)
        assertFalse(summary(base).contains("上次记录"))
        assertTrue(summary(base.copy(lastUpdatedMillis = 1L)).contains("上次记录"))
        assertTrue(summary(base.copy(isPreviewMode = true, lastUpdatedMillis = 0L)).contains("试景"))
        assertFalse(base.isOldReading(base.lastUpdatedMillis + 45 * 60_000L))
        assertTrue(base.isOldReading(base.lastUpdatedMillis + 45 * 60_000L + 1))
        assertTrue(base.isOldReading(base.lastUpdatedMillis - 1))
        assertFalse(EnvState().isOldReading())
    }

    @Test fun legacyTrialIsNotMigratedAsRealWeather() {
        val old = app.getSharedPreferences("qianli_env_prefs", 0)
        old.edit().putBoolean("is_preview", true).putFloat("preview_hour", 24f).putString("season", "AUTUMN")
            .putString("weather_type", "THUNDER").putString("city_name", "甲")
            .putFloat("humidity", 81f).putLong("last_updated", now).apply()
        val legacy = EnvRepository.load(app)
        assertEquals(0f, legacy.hourFloat, 0f)
        assertEquals(WeatherType.THUNDER, legacy.weatherType)
        assertFalse(EnvironmentCache.read(app, liveOnly = true).hasWeather)
        EnvironmentCache.storePreview(app, legacy.copy(hourFloat = 5f))
        EnvRepository.useLive(app)
        assertFalse(EnvRepository.load(app).hasWeather)
        assertEquals("甲", EnvRepository.load(app).cityName)
    }
}
