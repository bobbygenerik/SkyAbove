package com.skyabove.tv.domain.model

data class WeatherInfo(
    val temperatureC: Double,
    val windSpeedKmh: Double,
    val windDirectionDeg: Double,
    val cloudCoverPercent: Int,
    val weatherCode: Int,
    val conditionText: String,
    val fetchedAtEpochMs: Long
) {
    fun temperatureDisplay(useImperial: Boolean): String = if (useImperial) {
        val f = temperatureC * 9.0 / 5.0 + 32.0
        "${f.toInt()}°F"
    } else {
        "${temperatureC.toInt()}°C"
    }

    fun windDisplay(speedUnit: SpeedUnit): String = when (speedUnit) {
        SpeedUnit.KNOTS -> "${(windSpeedKmh * 0.539957).toInt()} kt"
        SpeedUnit.MPH -> "${(windSpeedKmh * 0.621371).toInt()} mph"
        SpeedUnit.KMH -> "${windSpeedKmh.toInt()} km/h"
    }
}

data class GeocodingResult(
    val name: String,
    val admin1: String?,
    val country: String?,
    val latitude: Double,
    val longitude: Double
) {
    val displayLabel: String
        get() = listOfNotNull(name, admin1, country).filter { it.isNotBlank() }.joinToString(", ")
}
