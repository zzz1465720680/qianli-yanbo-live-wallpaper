package com.qianli.wallpaper.data

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object EnvRepository {
    private const val TAG = "QianliEnvRepo"
    private const val PREFS_NAME = "qianli_env_prefs"
    private const val SETTINGS_PREFS = "qianli_settings_prefs"

    const val ACTION_ENV_UPDATED = "com.qianli.wallpaper.ACTION_ENV_UPDATED"
    const val ACTION_SETTINGS_UPDATED = "com.qianli.wallpaper.ACTION_SETTINGS_UPDATED"

    private const val DEFAULT_CITY = "福州"
    private const val DEFAULT_LAT = 26.0745
    private const val DEFAULT_LON = 119.2965

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val isFetching = AtomicBoolean(false)

    interface Listener {
        fun onEnvChanged(state: EnvState)
        fun onSettingsChanged(settings: InteractionSettings) {}
    }

    private val listeners = CopyOnWriteArraySet<Listener>()

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    val PRESET_CITIES: List<CityOption> = listOf(
        CityOption("福州", "福建", 26.0745, 119.2965),
        CityOption("厦门", "福建", 24.4798, 118.0894),
        CityOption("杭州", "浙江", 30.2741, 120.1551),
        CityOption("苏州", "江苏", 31.2990, 120.5853),
        CityOption("南京", "江苏", 32.0603, 118.7969),
        CityOption("上海", "上海", 31.2304, 121.4737),
        CityOption("北京", "北京", 39.9042, 116.4074),
        CityOption("广州", "广东", 23.1291, 113.2644),
        CityOption("深圳", "广东", 22.5431, 114.0579),
        CityOption("成都", "四川", 30.5728, 104.0668),
        CityOption("重庆", "重庆", 29.5630, 106.5516),
        CityOption("西安", "陕西", 34.3416, 108.9398),
        CityOption("武汉", "湖北", 30.5928, 114.3055),
        CityOption("长沙", "湖南", 28.2282, 112.9388),
        CityOption("桂林", "广西", 25.2740, 110.2993),
        CityOption("昆明", "云南", 25.0389, 102.7183),
        CityOption("丽江", "云南", 26.8721, 100.2299),
        CityOption("青岛", "山东", 36.0671, 120.3826),
        CityOption("哈尔滨", "黑龙江", 45.8038, 126.5349),
        CityOption("拉萨", "西藏", 29.6500, 91.1000)
    )

    private data class SolarTermAnchor(val month: Int, val day: Int, val name: String, val season: Season)

    private val SOLAR_TERMS = listOf(
        SolarTermAnchor(1, 5, "小寒", Season.WINTER),
        SolarTermAnchor(1, 20, "大寒", Season.WINTER),
        SolarTermAnchor(2, 4, "立春", Season.SPRING),
        SolarTermAnchor(2, 19, "雨水", Season.SPRING),
        SolarTermAnchor(3, 6, "惊蛰", Season.SPRING),
        SolarTermAnchor(3, 21, "春分", Season.SPRING),
        SolarTermAnchor(4, 5, "清明", Season.SPRING),
        SolarTermAnchor(4, 20, "谷雨", Season.SPRING),
        SolarTermAnchor(5, 5, "立夏", Season.SUMMER),
        SolarTermAnchor(5, 21, "小满", Season.SUMMER),
        SolarTermAnchor(6, 6, "芒种", Season.SUMMER),
        SolarTermAnchor(6, 21, "夏至", Season.SUMMER),
        SolarTermAnchor(7, 7, "小暑", Season.SUMMER),
        SolarTermAnchor(7, 23, "大暑", Season.SUMMER),
        SolarTermAnchor(8, 7, "立秋", Season.AUTUMN),
        SolarTermAnchor(8, 23, "处暑", Season.AUTUMN),
        SolarTermAnchor(9, 8, "白露", Season.AUTUMN),
        SolarTermAnchor(9, 23, "秋分", Season.AUTUMN),
        SolarTermAnchor(10, 8, "寒露", Season.AUTUMN),
        SolarTermAnchor(10, 23, "霜降", Season.AUTUMN),
        SolarTermAnchor(11, 7, "立冬", Season.WINTER),
        SolarTermAnchor(11, 22, "小雪", Season.WINTER),
        SolarTermAnchor(12, 7, "大雪", Season.WINTER),
        SolarTermAnchor(12, 22, "冬至", Season.WINTER)
    )

    fun currentSolarTermAndSeason(cal: Calendar = Calendar.getInstance()): Pair<String, Season> {
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        val md = m * 100 + d
        var active = SOLAR_TERMS.last()
        for (term in SOLAR_TERMS) {
            if (md >= term.month * 100 + term.day) {
                active = term
            }
        }
        return active.name to active.season
    }

    fun currentHourFloat(cal: Calendar = Calendar.getInstance()): Float {
        return cal.get(Calendar.HOUR_OF_DAY) +
            cal.get(Calendar.MINUTE) / 60.0f +
            cal.get(Calendar.SECOND) / 3600.0f
    }

    /**
     * Continuous seasonal phase in [0.0, 4.0): 0=Spring, 1=Summer, 2=Autumn, 3=Winter.
     */
    fun computeSeasonPhase(state: EnvState): Float {
        if (state.isPreviewMode) {
            return when (state.season) {
                Season.SPRING -> 0.35f
                Season.SUMMER -> 1.35f
                Season.AUTUMN -> 2.35f
                Season.WINTER -> 3.35f
            }
        }
        val cal = Calendar.getInstance()
        val doy = cal.get(Calendar.DAY_OF_YEAR) // 1..366
        // 立春 ~ day 35 -> phase 0.0
        val shifted = ((doy - 35 + 365) % 365) / 365.0f * 4.0f
        return shifted.coerceIn(0.0f, 3.999f)
    }

    @JvmStatic
    fun load(context: Context): EnvState {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val isPreview = prefs.getBoolean("is_preview", false)
        val city = prefs.getString("city_name", DEFAULT_CITY) ?: DEFAULT_CITY
        val lat = java.lang.Double.longBitsToDouble(
            prefs.getLong("lat_bits", java.lang.Double.doubleToRawLongBits(DEFAULT_LAT))
        )
        val lon = java.lang.Double.longBitsToDouble(
            prefs.getLong("lon_bits", java.lang.Double.doubleToRawLongBits(DEFAULT_LON))
        )
        val weatherName = prefs.getString("weather_type", WeatherType.CLEAR.name) ?: WeatherType.CLEAR.name
        val weather = runCatching { WeatherType.valueOf(weatherName) }.getOrDefault(WeatherType.CLEAR)
        val tempC = prefs.getFloat("temp_c", 20.0f)
        val cloud = prefs.getFloat("cloud_cover", defaultCloudFor(weather))
        val wind = prefs.getFloat("wind_kmh", 8.0f)
        val sunrise = prefs.getFloat("sunrise_h", 6.2f)
        val sunset = prefs.getFloat("sunset_h", 18.2f)
        val humidity = prefs.getFloat("humidity", 65.0f)
        val updated = prefs.getLong("last_updated", 0L)

        val (liveTerm, liveSeason) = currentSolarTermAndSeason()
        val season = if (isPreview) {
            val sName = prefs.getString("season", liveSeason.name) ?: liveSeason.name
            runCatching { Season.valueOf(sName) }.getOrDefault(liveSeason)
        } else {
            liveSeason
        }
        val solarTerm = if (isPreview) {
            when (season) {
                Season.SPRING -> "清明"
                Season.SUMMER -> "芒种"
                Season.AUTUMN -> "秋分"
                Season.WINTER -> "大雪"
            }
        } else {
            liveTerm
        }
        val hourFloat = if (isPreview) {
            prefs.getFloat("preview_hour", currentHourFloat())
        } else {
            currentHourFloat()
        }

        return EnvState(
            cityName = city,
            latitude = lat,
            longitude = lon,
            hourFloat = hourFloat,
            weatherType = weather,
            temperatureC = tempC,
            season = season,
            solarTerm = solarTerm,
            isPreviewMode = isPreview,
            lastUpdatedMillis = updated,
            cloudCover = cloud,
            windSpeedKmh = wind,
            sunriseHour = sunrise,
            sunsetHour = sunset,
            humidity = humidity
        )
    }

    fun save(context: Context, state: EnvState, notify: Boolean = true) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("is_preview", state.isPreviewMode)
            .putString("city_name", state.cityName)
            .putLong("lat_bits", java.lang.Double.doubleToRawLongBits(state.latitude))
            .putLong("lon_bits", java.lang.Double.doubleToRawLongBits(state.longitude))
            .putFloat("preview_hour", state.hourFloat)
            .putString("weather_type", state.weatherType.name)
            .putFloat("temp_c", state.temperatureC)
            .putString("season", state.season.name)
            .putString("solar_term", state.solarTerm)
            .putLong("last_updated", state.lastUpdatedMillis)
            .putFloat("cloud_cover", state.cloudCover)
            .putFloat("wind_kmh", state.windSpeedKmh)
            .putFloat("sunrise_h", state.sunriseHour)
            .putFloat("sunset_h", state.sunsetHour)
            .putFloat("humidity", state.humidity)
            .apply()

        if (notify) {
            dispatchEnvChanged(appCtx, state)
        }
    }

    fun loadSettings(context: Context): InteractionSettings {
        val p = context.applicationContext.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
        return InteractionSettings(
            gyroEnabled = p.getBoolean("gyro_enabled", true),
            touchRipplesEnabled = p.getBoolean("touch_ripples", true),
            homeScrimEnabled = p.getBoolean("home_scrim_enabled", true),
            homeScrimStrength = p.getFloat("home_scrim_strength", 0.14f),
            twoScreenSwipeEnabled = p.getBoolean("two_screen_swipe", true),
            detectedScrollMode = p.getString("scroll_mode_telemetry", "待检测") ?: "待检测",
            lockClockAutoTintEnabled = p.getBoolean("lock_clock_auto_tint", true),
            moonLevel = p.getInt("moon_level", 60).coerceIn(0, 100),
            nightMooring = p.getBoolean("night_mooring", false)
        )
    }

    fun saveSettings(context: Context, settings: InteractionSettings) {
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("gyro_enabled", settings.gyroEnabled)
            .putBoolean("touch_ripples", settings.touchRipplesEnabled)
            .putBoolean("home_scrim_enabled", settings.homeScrimEnabled)
            .putFloat("home_scrim_strength", settings.homeScrimStrength)
            .putBoolean("two_screen_swipe", settings.twoScreenSwipeEnabled)
            .putString("scroll_mode_telemetry", settings.detectedScrollMode)
            .putBoolean("lock_clock_auto_tint", settings.lockClockAutoTintEnabled)
            .putInt("moon_level", settings.moonLevel.coerceIn(0, 100))
            .putBoolean("night_mooring", settings.nightMooring)
            .apply()

        for (l in listeners) {
            l.onSettingsChanged(settings)
        }
        val intent = Intent(ACTION_SETTINGS_UPDATED).setPackage(appCtx.packageName)
        appCtx.sendBroadcast(intent)
    }

    fun updateScrollModeTelemetry(context: Context, modeLabel: String) {
        val current = loadSettings(context)
        if (current.detectedScrollMode != modeLabel) {
            saveSettings(context, current.copy(detectedScrollMode = modeLabel))
        }
    }

    fun selectCity(context: Context, city: CityOption, onComplete: ((EnvState?) -> Unit)? = null) {
        val current = load(context)
        val updated = current.copy(
            cityName = city.name,
            latitude = city.latitude,
            longitude = city.longitude,
            isPreviewMode = false,
            lastUpdatedMillis = 0L
        )
        save(context, updated, notify = true)
        requestImmediateRefresh(context, onComplete)
    }

    @JvmStatic
    fun requestImmediateRefresh(context: Context) {
        requestImmediateRefresh(context, null)
    }

    fun requestImmediateRefresh(context: Context, onComplete: ((EnvState?) -> Unit)?) {
        val appCtx = context.applicationContext
        if (!isNetworkAvailable(appCtx)) {
            Log.d(TAG, "No active network; skipping Open-Meteo fetch")
            onComplete?.let { cb -> mainHandler.post { cb(null) } }
            return
        }
        if (!isFetching.compareAndSet(false, true)) {
            return
        }
        ioExecutor.execute {
            try {
                val base = load(appCtx)
                val fetched = fetchOpenMeteo(base)
                if (fetched != null) {
                    // Always store latest weather data; keep preview mode if user enabled it mid-flight
                    val latest = load(appCtx)
                    val merged = if (latest.isPreviewMode) {
                        // Only update cached live fields without breaking user's active preview slider
                        latest.copy(
                            lastUpdatedMillis = fetched.lastUpdatedMillis,
                            sunriseHour = fetched.sunriseHour,
                            sunsetHour = fetched.sunsetHour
                        )
                    } else {
                        fetched
                    }
                    save(appCtx, merged, notify = true)
                    onComplete?.let { cb -> mainHandler.post { cb(merged) } }
                } else {
                    onComplete?.let { cb -> mainHandler.post { cb(null) } }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Weather refresh failed: ${t.message}")
                onComplete?.let { cb -> mainHandler.post { cb(null) } }
            } finally {
                isFetching.set(false)
            }
        }
    }

    fun refreshIfStale(context: Context, maxAgeMs: Long = 45L * 60_000L) {
        val state = load(context)
        if (state.isPreviewMode) return
        val age = System.currentTimeMillis() - state.lastUpdatedMillis
        if (state.lastUpdatedMillis == 0L || age > maxAgeMs) {
            requestImmediateRefresh(context)
        }
    }

    fun searchCities(query: String, onResult: (List<CityOption>) -> Unit) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onResult(PRESET_CITIES)
            return
        }
        val localMatches = PRESET_CITIES.filter {
            it.name.contains(trimmed, ignoreCase = true) ||
                it.province.contains(trimmed, ignoreCase = true)
        }
        if (trimmed.length < 2 && localMatches.isNotEmpty()) {
            onResult(localMatches)
            return
        }
        ioExecutor.execute {
            val remote = fetchGeocodingCities(trimmed)
            val combined = LinkedHashMap<String, CityOption>()
            for (c in localMatches) combined["${c.name}_${c.province}"] = c
            for (c in remote) combined["${c.name}_${c.province}"] = c
            val list = combined.values.toList()
            mainHandler.post { onResult(list) }
        }
    }

    private fun fetchOpenMeteo(base: EnvState): EnvState? {
        val urlStr =
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=${base.latitude}&longitude=${base.longitude}" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,cloud_cover,wind_speed_10m,is_day" +
                "&daily=sunrise,sunset&timezone=auto&forecast_days=1"
        val body = httpGet(urlStr) ?: return null
        val root = JSONObject(body)
        val cur = root.optJSONObject("current") ?: return null

        val temp = cur.optDouble("temperature_2m", base.temperatureC.toDouble()).toFloat()
        val humidity = cur.optDouble("relative_humidity_2m", 65.0).toFloat()
        val wmo = cur.optInt("weather_code", 0)
        val cloud = (cur.optDouble("cloud_cover", 25.0) / 100.0).toFloat().coerceIn(0f, 1f)
        val wind = cur.optDouble("wind_speed_10m", 8.0).toFloat().coerceAtLeast(0f)

        var sunrise = base.sunriseHour
        var sunset = base.sunsetHour
        val daily = root.optJSONObject("daily")
        if (daily != null) {
            daily.optJSONArray("sunrise")?.optString(0)?.let { parseIsoHour(it)?.let { h -> sunrise = h } }
            daily.optJSONArray("sunset")?.optString(0)?.let { parseIsoHour(it)?.let { h -> sunset = h } }
        }

        val weatherType = mapWmoToWeather(wmo)
        val (term, season) = currentSolarTermAndSeason()
        Log.i(TAG, "Open-Meteo [${base.cityName}]: ${temp}C, WMO=$wmo->$weatherType, cloud=$cloud, wind=$wind, sun=$sunrise..$sunset")

        return base.copy(
            hourFloat = currentHourFloat(),
            weatherType = weatherType,
            temperatureC = temp,
            season = season,
            solarTerm = term,
            isPreviewMode = false,
            lastUpdatedMillis = System.currentTimeMillis(),
            cloudCover = cloud,
            windSpeedKmh = wind,
            sunriseHour = sunrise,
            sunsetHour = sunset,
            humidity = humidity
        )
    }

    private fun fetchGeocodingCities(query: String): List<CityOption> {
        return try {
            val enc = URLEncoder.encode(query, "UTF-8")
            val body = httpGet("https://geocoding-api.open-meteo.com/v1/search?name=$enc&count=8&language=zh&format=json")
                ?: return emptyList()
            val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
            val out = ArrayList<CityOption>(results.length())
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
                val admin1 = obj.optString("admin1", obj.optString("country", ""))
                val lat = obj.optDouble("latitude", Double.NaN)
                val lon = obj.optDouble("longitude", Double.NaN)
                if (!lat.isNaN() && !lon.isNaN()) {
                    out.add(CityOption(name, admin1, lat, lon))
                }
            }
            out
        } catch (t: Throwable) {
            Log.w(TAG, "City search failed: ${t.message}")
            emptyList()
        }
    }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "QianliWallpaper/1.0")
            }
            if (conn.responseCode !in 200..299) {
                Log.w(TAG, "HTTP ${conn.responseCode} for $urlStr")
                return null
            }
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseIsoHour(iso: String): Float? {
        val tIdx = iso.indexOf('T')
        if (tIdx < 0 || tIdx + 5 > iso.length) return null
        val hm = iso.substring(tIdx + 1, tIdx + 6).split(':')
        if (hm.size != 2) return null
        val h = hm[0].toIntOrNull() ?: return null
        val m = hm[1].toIntOrNull() ?: return null
        return h + m / 60.0f
    }

    fun mapWmoToWeather(code: Int): WeatherType = when (code) {
        0, 1 -> WeatherType.CLEAR
        2, 3 -> WeatherType.CLOUDY
        45, 48 -> WeatherType.FOG
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> WeatherType.RAIN
        71, 73, 75, 77, 85, 86 -> WeatherType.SNOW
        95, 96, 99 -> WeatherType.THUNDER
        else -> WeatherType.CLOUDY
    }

    fun defaultCloudFor(w: WeatherType): Float = when (w) {
        WeatherType.CLEAR -> 0.14f
        WeatherType.CLOUDY -> 0.62f
        WeatherType.FOG -> 0.78f
        WeatherType.RAIN -> 0.88f
        WeatherType.THUNDER -> 0.96f
        WeatherType.SNOW -> 0.80f
    }

    private fun isNetworkAvailable(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun dispatchEnvChanged(appCtx: Context, state: EnvState) {
        for (l in listeners) {
            l.onEnvChanged(state)
        }
        val intent = Intent(ACTION_ENV_UPDATED).setPackage(appCtx.packageName)
        appCtx.sendBroadcast(intent)
        HyperOsLockClockSync.sync(appCtx, state)
        // Invoke widget-designer's QianliWeatherWidgetProvider.updateAll(context) directly once present
        try {
            val cls = Class.forName("com.qianli.wallpaper.widget.QianliWeatherWidgetProvider")
            val method = cls.getMethod("updateAll", Context::class.java)
            method.invoke(null, appCtx)
        } catch (_: Throwable) {
            // Widget class not added yet during skeleton phase
        }
    }
}
