package com.qianli.wallpaper.data

import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

/**
 * A bounded, artistic density estimate, not a forecast or an inferred WMO code.
 * Dry cold alone may tint the sky but may not lay a white veil over the painting.
 */
object Atmosphere {
    private fun ramp(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun mist(state: EnvState, hour: Float = state.hourFloat): Float {
        val moisture = state.humidity?.takeIf { it.isFinite() && it in 0f..100f }
            ?.let { ramp(67f, 98f, it) } ?: 0f
        val sight = state.visibilityM?.takeIf { it.isFinite() && it >= 0f }
            ?.let { 1f - ramp(1200f, 16000f, it) } ?: 0f
        val still = 1f - ramp(3f, 24f, state.windSpeedKmh)
        val cool = 1f - ramp(6f, 29f, state.temperatureC)
        val dawn = 1f - ramp(0.2f, 3.8f, abs(hour - state.sunriseHour))
        // Rain and snow already scatter light in a separate pass. Avoid double fog.
        val attenuation = when (state.weatherType) {
            WeatherType.RAIN, WeatherType.SNOW, WeatherType.THUNDER -> 0.63f
            else -> 1f
        }
        val veil = moisture * (0.13f + 0.145f * still + 0.105f * cool + 0.22f * still * dawn) +
            0.44f * sight
        return (veil * attenuation).coerceIn(0f, 1f)
    }

    fun previewHumidity(type: WeatherType): Float = when (type) {
        WeatherType.CLEAR -> 52f
        WeatherType.CLOUDY -> 72f
        WeatherType.FOG -> 98f
        WeatherType.RAIN -> 93f
        WeatherType.THUNDER -> 94f
        WeatherType.SNOW -> 85f
    }

    fun localCalendar(zone: String?, now: Long = System.currentTimeMillis()): Calendar {
        val tz = if (zone.isNullOrBlank()) TimeZone.getDefault() else TimeZone.getTimeZone(zone)
        return Calendar.getInstance(tz).apply { timeInMillis = now }
    }

    /** Reject a partial response rather than turning an outage into a timestamped sunny day. */
    internal fun decode(base: EnvState, raw: String, now: Long): EnvState? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val cur = root.optJSONObject("current") ?: return null
        fun value(name: String, range: ClosedFloatingPointRange<Float>): Float? =
            (cur.opt(name) as? Number)?.toFloat()?.takeIf { it.isFinite() && it in range }

        val temperature = value("temperature_2m", -100f..65f) ?: return null
        val code = value("weather_code", 0f..99f) ?: return null
        if (code % 1f != 0f) return null
        val type = EnvRepository.mapWmoToWeather(code.toInt()) ?: return null
        val zone = root.optString("timezone").takeIf { it.isNotBlank() && runCatching { ZoneId.of(it) }.isSuccess }
            ?: base.weatherZoneId
        val calendar = localCalendar(zone, now)
        val daily = root.optJSONObject("daily")
        fun hour(key: String): Float? {
            val iso = daily?.optJSONArray(key)?.optString(0) ?: return null
            val time = runCatching { LocalDateTime.parse(iso) }.getOrNull() ?: return null
            return time.hour + time.minute / 60f
        }
        val rise = hour("sunrise")
        val set = hour("sunset")
        val validSun = rise != null && set != null && rise < set
        val (term, season) = EnvRepository.currentSolarTermAndSeason(calendar)
        return base.copy(
            hourFloat = EnvRepository.currentHourFloat(calendar),
            weatherType = type,
            temperatureC = temperature,
            season = season,
            solarTerm = term,
            isPreviewMode = false,
            lastUpdatedMillis = now,
            cloudCover = value("cloud_cover", 0f..100f)?.div(100f) ?: EnvRepository.defaultCloudFor(type),
            windSpeedKmh = value("wind_speed_10m", 0f..500f) ?: 8f,
            sunriseHour = if (validSun) rise else base.sunriseHour,
            sunsetHour = if (validSun) set else base.sunsetHour,
            humidity = value("relative_humidity_2m", 0f..100f),
            visibilityM = value("visibility", 0f..200000f),
            weatherZoneId = zone
        )
    }
}

/** Main-thread ownership. Workers only read 'active' to skip already-obsolete queued work. */
internal class ForecastRequests {
    class Ticket(val base: EnvState) {
        val callbacks = mutableListOf<(EnvState?) -> Unit>()
    }

    @Volatile private var active: Ticket? = null

    fun begin(base: EnvState, callback: ((EnvState?) -> Unit)?): Ticket? {
        val previous = active
        if (previous != null && previous.base.sameCity(base)) {
            callback?.let { previous.callbacks.add(it) }
            return null
        }
        val ticket = Ticket(base)
        callback?.let { ticket.callbacks.add(it) }
        active = ticket
        return ticket
    }

    fun isActive(ticket: Ticket): Boolean = active === ticket

    fun finish(ticket: Ticket, current: EnvState, result: EnvState?, publish: (EnvState) -> Unit) {
        val accepted = result?.takeIf {
            isActive(ticket) && current.sameCity(ticket.base) && current.sameCity(it)
        }
        if (isActive(ticket)) active = null
        if (accepted != null) publish(accepted)
        ticket.callbacks.forEach { it(accepted) }
        ticket.callbacks.clear()
    }
}
