package com.qianli.wallpaper.data

import android.content.Context
import android.content.SharedPreferences

/**
 * One atomic preference file; two independent snapshots. City identity is shared.
 * A legacy preview cannot be trusted as a current observation: v1.2 overwrote it.
 */
internal object EnvironmentCache {
    private const val FILE = "qianli_env_prefs"
    private const val PREVIEW = "preview."
    private const val FLAG = "is_preview"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun read(context: Context, liveOnly: Boolean = false): EnvState {
        val p = prefs(context)
        val showingPreview = p.getBoolean(FLAG, false)
        val preview = showingPreview && !liveOnly
        val legacyPreview = showingPreview && !p.contains(PREVIEW + "weather_type")
        val city = identity(p)
        // Do not manufacture a live snapshot when upgrading in the middle of a trial.
        if (legacyPreview && liveOnly) return city
        val prefix = if (preview && !legacyPreview) PREVIEW else ""
        fun num(name: String, fallback: Float, limits: ClosedFloatingPointRange<Float>): Float =
            p.getFloat(prefix + name, fallback).takeIf { it.isFinite() && it in limits } ?: fallback
        val weather = enumValues<WeatherType>().find { it.name == p.getString(prefix + "weather_type", null) }
            ?: WeatherType.CLEAR
        val season = if (preview) enumValues<Season>().find { it.name == p.getString(prefix + "season", null) }
            ?: city.season else city.season
        val rise = num("sunrise_h", city.sunriseHour, 0f..24f)
        val set = num("sunset_h", city.sunsetHour, 0f..24f)
        val hour = if (!preview) city.hourFloat else num("preview_hour", city.hourFloat, 0f..24f) % 24f
        val stamp = if (preview) 0L else p.getLong("last_updated", 0L).coerceAtLeast(0)
        return city.copy(
            hourFloat = hour, season = season,
            solarTerm = if (preview) season.previewTerm else city.solarTerm,
            weatherType = weather, temperatureC = num("temp_c", 20f, -100f..65f),
            isPreviewMode = preview, lastUpdatedMillis = stamp,
            cloudCover = num("cloud_cover", EnvRepository.defaultCloudFor(weather), 0f..1f),
            windSpeedKmh = num("wind_kmh", 8f, 0f..500f),
            sunriseHour = if (rise < set) rise else city.sunriseHour,
            sunsetHour = if (rise < set) set else city.sunsetHour,
            humidity = num("humidity", -1f, 0f..100f).takeIf { it >= 0f },
            visibilityM = num("visibility_m", -1f, 0f..200000f).takeIf { it >= 0f }
        )
    }

    private fun identity(p: SharedPreferences): EnvState {
        val defaults = EnvState()
        val zone = p.getString("weather_zone", null)
        val cal = Atmosphere.localCalendar(zone)
        val (term, season) = EnvRepository.currentSolarTermAndSeason(cal)
        return defaults.copy(
            cityName = p.getString("city_name", null) ?: defaults.cityName,
            latitude = Double.fromBits(p.getLong("lat_bits", defaults.latitude.toBits())),
            longitude = Double.fromBits(p.getLong("lon_bits", defaults.longitude.toBits())),
            hourFloat = EnvRepository.currentHourFloat(cal), season = season, solarTerm = term, weatherZoneId = zone
        )
    }

    private fun SharedPreferences.Editor.write(state: EnvState, prefix: String) = apply {
        putString(prefix + "weather_type", state.weatherType.name)
        putFloat(prefix + "temp_c", state.temperatureC)
        putFloat(prefix + "cloud_cover", state.cloudCover)
        putFloat(prefix + "wind_kmh", state.windSpeedKmh)
        putFloat(prefix + "sunrise_h", state.sunriseHour)
        putFloat(prefix + "sunset_h", state.sunsetHour)
        putFloat(prefix + "humidity", state.humidity ?: -1f)
        putFloat(prefix + "visibility_m", state.visibilityM ?: -1f)
        if (prefix == PREVIEW) {
            putFloat(prefix + "preview_hour", state.hourFloat % 24f)
            putString(prefix + "season", state.season.name)
        } else {
            putString("city_name", state.cityName)
            putLong("lat_bits", state.latitude.toBits())
            putLong("lon_bits", state.longitude.toBits())
            putLong("last_updated", state.lastUpdatedMillis)
            putString("weather_zone", state.weatherZoneId)
        }
    }

    fun storePreview(context: Context, state: EnvState) {
        require(state.isPreviewMode)
        val p = prefs(context)
        val edit = p.edit()
        if (p.getBoolean(FLAG, false) && !p.contains(PREVIEW + "weather_type")) {
            edit.write(identity(p), "") // invalidate legacy simulated weather
        }
        edit.write(state, PREVIEW).putBoolean(FLAG, true).apply()
    }

    fun storeLive(context: Context, state: EnvState, activate: Boolean) {
        require(!state.isPreviewMode)
        val p = prefs(context)
        val edit = p.edit()
        if (p.getBoolean(FLAG, false) && !p.contains(PREVIEW + "weather_type")) {
            edit.write(read(context), PREVIEW) // preserve an active v1.2 trial during a refresh
        }
        if (activate) edit.putBoolean(FLAG, false)
        edit.write(state, "").apply()
    }
}
