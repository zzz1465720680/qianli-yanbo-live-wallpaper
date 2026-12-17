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
    val humidity: Float = 65.0f
) {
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
    val nightMooring: Boolean = false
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
