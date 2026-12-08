package com.skyabove.tv.data.weather

import com.skyabove.tv.domain.model.GeocodingResult
import com.skyabove.tv.domain.model.HomeLocation
import com.skyabove.tv.domain.model.WeatherInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale

/**
 * Free, keyless weather and geocoding powered by Open-Meteo (CC BY 4.0).
 */
class OpenMeteoService(private val client: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun fetchCurrentWeather(latitude: Double, longitude: Double): Result<WeatherInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = String.format(
                    Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code,wind_speed_10m,wind_direction_10m,cloud_cover",
                    latitude, longitude
                )
                val req = Request.Builder().url(url).header("User-Agent", "SkyAbove-AndroidTV/1.0").build()
                client.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) error("Open-Meteo HTTP ${response.code}")
                    val body = response.body?.string() ?: error("Empty Open-Meteo response")
                    val current = json.parseToJsonElement(body).jsonObject["current"]?.jsonObject
                        ?: error("Missing current weather block")
                    val code = current.intVal("weather_code") ?: 0
                    WeatherInfo(
                        temperatureC = current.dblVal("temperature_2m") ?: 0.0,
                        windSpeedKmh = current.dblVal("wind_speed_10m") ?: 0.0,
                        windDirectionDeg = current.dblVal("wind_direction_10m") ?: 0.0,
                        cloudCoverPercent = current.intVal("cloud_cover") ?: 0,
                        weatherCode = code,
                        conditionText = wmoCondition(code),
                        fetchedAtEpochMs = System.currentTimeMillis()
                    )
                }
            }
        }

    suspend fun geocodeLocation(query: String): Result<List<GeocodingResult>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encoded = URLEncoder.encode(query.trim(), "UTF-8")
                val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=6&language=en&format=json"
                val req = Request.Builder().url(url).header("User-Agent", "SkyAbove-AndroidTV/1.0").build()
                client.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) error("Geocoding HTTP ${response.code}")
                    val body = response.body?.string() ?: return@use emptyList()
                    val resultsArr = json.parseToJsonElement(body).jsonObject["results"]?.jsonArray
                        ?: return@use emptyList()
                    resultsArr.mapNotNull { elem ->
                        val obj = elem as? JsonObject ?: return@mapNotNull null
                        val name = obj.strVal("name") ?: return@mapNotNull null
                        val lat = obj.dblVal("latitude") ?: return@mapNotNull null
                        val lon = obj.dblVal("longitude") ?: return@mapNotNull null
                        GeocodingResult(
                            name = name,
                            admin1 = obj.strVal("admin1"),
                            country = obj.strVal("country"),
                            latitude = lat,
                            longitude = lon
                        )
                    }
                }
            }
        }

    /**
     * Auto-detects approximate home location using free, keyless HTTPS IP geolocation
     * (GeoJS with automatic fallback to ipwho.is). Ideal for Android TV devices without GPS.
     */
    suspend fun detectApproximateLocation(): Result<HomeLocation> = withContext(Dispatchers.IO) {
        detectViaGeoJs().recoverCatching { detectViaIpWhoIs().getOrThrow() }
    }

    private fun detectViaGeoJs(): Result<HomeLocation> = runCatching {
        val req = Request.Builder()
            .url("https://get.geojs.io/v1/ip/geo.json")
            .header("User-Agent", "SkyAbove-AndroidTV/1.0")
            .build()
        client.newCall(req).execute().use { response ->
            if (!response.isSuccessful) error("GeoJS HTTP ${response.code}")
            val body = response.body?.string() ?: error("Empty GeoJS body")
            val obj = json.parseToJsonElement(body).jsonObject
            val lat = obj.strOrDbl("latitude") ?: error("Missing latitude")
            val lon = obj.strOrDbl("longitude") ?: error("Missing longitude")
            val label = listOfNotNull(obj.strVal("city"), obj.strVal("region"), obj.strVal("country_code"))
                .joinToString(", ")
                .ifBlank { "Auto-Detected Location" }
            HomeLocation(latitude = lat, longitude = lon, label = label, isConfigured = true)
        }
    }

    private fun detectViaIpWhoIs(): Result<HomeLocation> = runCatching {
        val req = Request.Builder()
            .url("https://ipwho.is/")
            .header("User-Agent", "SkyAbove-AndroidTV/1.0")
            .build()
        client.newCall(req).execute().use { response ->
            if (!response.isSuccessful) error("ipwho.is HTTP ${response.code}")
            val body = response.body?.string() ?: error("Empty ipwho.is body")
            val obj = json.parseToJsonElement(body).jsonObject
            val lat = obj.strOrDbl("latitude") ?: error("Missing latitude")
            val lon = obj.strOrDbl("longitude") ?: error("Missing longitude")
            val label = listOfNotNull(obj.strVal("city"), obj.strVal("region_code") ?: obj.strVal("region"))
                .joinToString(", ")
                .ifBlank { "Auto-Detected Location" }
            HomeLocation(latitude = lat, longitude = lon, label = label, isConfigured = true)
        }
    }

    private fun JsonObject.strOrDbl(key: String): Double? {
        val prim = this[key] as? JsonPrimitive ?: return null
        return prim.doubleOrNull ?: prim.content.toDoubleOrNull()
    }

    private fun JsonObject.strVal(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    private fun JsonObject.dblVal(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.intVal(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun wmoCondition(code: Int): String = when (code) {
        0 -> "Clear Sky"
        1 -> "Mainly Clear"
        2 -> "Partly Cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        61, 63, 65 -> "Rain"
        66, 67 -> "Freezing Rain"
        71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Rain Showers"
        85, 86 -> "Snow Showers"
        95 -> "Thunderstorm"
        96, 99 -> "Severe Storm"
        else -> "Fair"
    }
}
