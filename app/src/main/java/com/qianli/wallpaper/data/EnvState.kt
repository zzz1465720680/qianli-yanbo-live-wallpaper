package com.qianli.wallpaper.data

enum class WeatherType {
    CLEAR,
    CLOUDY,
    FOG,
    RAIN,
    THUNDER,
    SNOW
}

enum class Season {
    SPRING,
    SUMMER,
    AUTUMN,
    WINTER
}

val Season.previewTerm: String
    get() = when (this) {
        Season.SPRING -> "清明"
        Season.SUMMER -> "芒种"
        Season.AUTUMN -> "秋分"
        Season.WINTER -> "大雪"
    }

data class EnvState(
    val cityName: String = "福州",
    val latitude: Double = 26.0745,
    val longitude: Double = 119.2965,
    val hourFloat: Float = 10.0f,
    val weatherType: WeatherType = WeatherType.CLEAR,
    val temperatureC: Float = 20.0f,
    val season: Season = Season.SPRING,
    val solarTerm: String = "清明",
    val isPreviewMode: Boolean = false,
    val lastUpdatedMillis: Long = 0L,
    val cloudCover: Float = 0.22f,
    val windSpeedKmh: Float = 8.0f,
    val sunriseHour: Float = 6.2f,
    val sunsetHour: Float = 18.2f,
    val humidity: Float? = null,       // relative humidity, percent (0 is valid)
    val visibilityM: Float? = null,    // metres; missing is not zero visibility
    val weatherZoneId: String? = null
) {
    val hasWeather: Boolean get() = isPreviewMode || lastUpdatedMillis > 0L

    fun isOldReading(now: Long = System.currentTimeMillis()): Boolean =
        !isPreviewMode && hasWeather && (now - lastUpdatedMillis) !in 0L..45L * 60_000L

    fun sameCity(other: EnvState): Boolean = cityName == other.cityName &&
        latitude == other.latitude && longitude == other.longitude

    fun solarArc(hour: Float = hourFloat): Float =
        ((hour - sunriseHour) / (sunsetHour - sunriseHour).coerceAtLeast(0.01f)).coerceIn(0f, 1f)

    // Use the same solar transition for sky, widget ink and system colour hints.
    fun nightFactor(hour: Float = hourFloat): Float {
        fun ramp(start: Float, end: Float): Float {
            val t = ((hour - start) / (end - start)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
        return 1f - ramp(sunriseHour - 1.1f, sunriseHour + 0.9f) *
            (1f - ramp(sunsetHour - 0.9f, sunsetHour + 1.2f))
    }

    val isNight: Boolean get() = nightFactor() > 0.45f
    val useLightInk: Boolean get() = isNight || weatherType == WeatherType.THUNDER
}

data class InteractionSettings(
    val gyroEnabled: Boolean = true,
    val touchRipplesEnabled: Boolean = true,
    val homeScrimEnabled: Boolean = true,
    val homeScrimStrength: Float = 0.14f,
    val twoScreenSwipeEnabled: Boolean = true,
    val detectedScrollMode: String = "待检测",
    val lockClockAutoTintEnabled: Boolean = true,
    val moonLevel: Int = 60,
    val nightMooring: Boolean = false,
    val pigmentLevel: Int = 1 // 淡彩 / 青绿 / 重彩
)

data class CityOption(
    val name: String,
    val province: String,
    val latitude: Double,
    val longitude: Double
) {
    val displayLabel: String
        get() = if (province.isBlank() || province == name) name else "$province · $name"
}
