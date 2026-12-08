package com.skyabove.tv.data.provider

import com.skyabove.tv.domain.math.AviationMath
import com.skyabove.tv.domain.model.RawAircraftObservation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale

/**
 * Primary free community ADS-B provider: adsb.fi Open Data API v3.
 * No API key or account required. Returns rich telemetry including aircraft description & operator.
 */
class AdsbFiProvider(private val client: OkHttpClient) : AdsbProvider {
    override val id = "adsb_fi"
    override val displayName = "adsb.fi Open Data"
    override val minRefreshIntervalSec = 5
    override val requiresAuth = false

    override suspend fun fetchAircraft(
        latitude: Double,
        longitude: Double,
        radiusNm: Double
    ): Result<ProviderFetchResult> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val dist = radiusNm.toInt().coerceIn(5, 250)
        val url = String.format(
            Locale.US,
            "https://opendata.adsb.fi/api/v3/lat/%.5f/lon/%.5f/dist/%d",
            latitude, longitude, dist
        )
        executeReadsbRequest(client, url, id, displayName, start)
    }
}

/**
 * Secondary free community ADS-B provider: adsb.lol API v2.
 * No API key required (500 keyless requests/day per IP).
 */
class AdsbLolProvider(private val client: OkHttpClient) : AdsbProvider {
    override val id = "adsb_lol"
    override val displayName = "adsb.lol API v2"
    override val minRefreshIntervalSec = 8
    override val requiresAuth = false

    override suspend fun fetchAircraft(
        latitude: Double,
        longitude: Double,
        radiusNm: Double
    ): Result<ProviderFetchResult> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val dist = radiusNm.toInt().coerceIn(5, 250)
        val url = String.format(
            Locale.US,
            "https://api.adsb.lol/v2/point/%.5f/%.5f/%d",
            latitude, longitude, dist
        )
        executeReadsbRequest(client, url, id, displayName, start)
    }
}

/**
 * OpenSky Network REST API (/api/states/all).
 * Free anonymous tier: 400 credits/day (1 credit per <25 sq deg bounding box), 10s resolution.
 */
class OpenSkyProvider(private val client: OkHttpClient) : AdsbProvider {
    override val id = "opensky"
    override val displayName = "OpenSky Network"
    override val minRefreshIntervalSec = 15
    override val requiresAuth = false

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun fetchAircraft(
        latitude: Double,
        longitude: Double,
        radiusNm: Double
    ): Result<ProviderFetchResult> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        runCatching {
            val bbox = AviationMath.boundingBox(latitude, longitude, radiusNm)
            val url = String.format(
                Locale.US,
                "https://opensky-network.org/api/states/all?lamin=%.4f&lomin=%.4f&lamax=%.4f&lomax=%.4f",
                bbox[0], bbox[1], bbox[2], bbox[3]
            )
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "SkyAbove-AndroidTV/1.0")
                .build()

            client.newCall(request).execute().use { response ->
                if (response.code == 429) {
                    val retry = response.header("X-Rate-Limit-Retry-After-Seconds") ?: "60"
                    throw IOException("OpenSky rate limit reached (retry in ${retry}s)")
                }
                if (!response.isSuccessful) {
                    throw IOException("OpenSky HTTP ${response.code}")
                }
                val body = response.body?.string() ?: throw IOException("Empty OpenSky body")
                val nowMs = System.currentTimeMillis()
                val root = json.parseToJsonElement(body).jsonObject
                val statesElement = root["states"]
                val states: JsonArray = if (statesElement == null || statesElement is JsonNull) {
                    return@runCatching ProviderFetchResult(id, displayName, emptyList(), nowMs - start)
                } else {
                    statesElement.jsonArray
                }

                val observations = ArrayList<RawAircraftObservation>(states.size)
                for (rowElem in states) {
                    val row = rowElem as? JsonArray ?: continue
                    if (row.size < 15) continue
                    val icao = (row[0] as? JsonPrimitive)?.content?.lowercase() ?: continue
                    val lon = (row[5] as? JsonPrimitive)?.doubleOrNull ?: continue
                    val lat = (row[6] as? JsonPrimitive)?.doubleOrNull ?: continue
                    val callsign = (row[1] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                    val baroMeters = (row[7] as? JsonPrimitive)?.doubleOrNull
                    val onGround = (row[8] as? JsonPrimitive)?.booleanOrNull ?: false
                    val velocityMps = (row[9] as? JsonPrimitive)?.doubleOrNull
                    val trackDeg = (row[10] as? JsonPrimitive)?.doubleOrNull
                    val vertMps = (row[11] as? JsonPrimitive)?.doubleOrNull
                    val geomMeters = (row[13] as? JsonPrimitive)?.doubleOrNull
                    val squawk = (row[14] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                    val timePosSec = (row[3] as? JsonPrimitive)?.doubleOrNull
                    val seenPos = if (timePosSec != null) {
                        ((nowMs / 1000.0) - timePosSec).coerceAtLeast(0.0)
                    } else 0.0

                    observations.add(
                        RawAircraftObservation(
                            icao24 = icao,
                            callsign = callsign?.takeIf { it.isNotEmpty() },
                            latitude = lat,
                            longitude = lon,
                            barometricAltitudeFt = baroMeters?.div(AviationMath.METERS_PER_FOOT),
                            geometricAltitudeFt = geomMeters?.div(AviationMath.METERS_PER_FOOT),
                            groundSpeedKt = velocityMps?.times(1.94384),
                            verticalSpeedFpm = vertMps?.times(196.8504),
                            headingDeg = trackDeg,
                            squawk = squawk?.takeIf { it.isNotEmpty() },
                            onGround = onGround,
                            seenPosSeconds = seenPos,
                            observedAtEpochMs = nowMs,
                            providerId = id
                        )
                    )
                }
                ProviderFetchResult(id, displayName, observations, System.currentTimeMillis() - start)
            }
        }
    }
}

/**
 * Modular airplanes.live provider.
 * Verified note: As of 2026, airplanes.live public /v2/point returns an API-plans notice without a key.
 * Included in the modular provider registry so users with an optional key or future free access can enable it.
 */
class AirplanesLiveProvider(
    private val client: OkHttpClient,
    private val apiKeyProvider: () -> String
) : AdsbProvider {
    override val id = "airplanes_live"
    override val displayName = "airplanes.live"
    override val minRefreshIntervalSec = 5
    override val requiresAuth = true

    override suspend fun fetchAircraft(
        latitude: Double,
        longitude: Double,
        radiusNm: Double
    ): Result<ProviderFetchResult> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val dist = radiusNm.toInt().coerceIn(5, 250)
        val url = String.format(
            Locale.US,
            "https://api.airplanes.live/v2/point/%.5f/%.5f/%d",
            latitude, longitude, dist
        )
        val key = apiKeyProvider().trim()
        val extraHeaders = if (key.isNotEmpty()) mapOf("auth" to key) else emptyMap()
        executeReadsbRequest(client, url, id, displayName, start, extraHeaders)
    }
}

/**
 * Local LAN readsb / dump1090 receiver provider.
 * Connects directly to e.g. http://192.168.1.100:8080/data/aircraft.json on the user's network.
 */
class LocalReceiverProvider(
    private val client: OkHttpClient,
    private val urlProvider: () -> String
) : AdsbProvider {
    override val id = "local_receiver"
    override val displayName = "Local readsb / dump1090"
    override val minRefreshIntervalSec = 2
    override val requiresAuth = false

    override suspend fun fetchAircraft(
        latitude: Double,
        longitude: Double,
        radiusNm: Double
    ): Result<ProviderFetchResult> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val url = urlProvider().trim()
        if (url.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Local receiver URL is empty"))
        }
        executeReadsbRequest(client, url, id, displayName, start).map { res ->
            val filtered = res.observations.filter { obs ->
                AviationMath.haversineDistanceNm(latitude, longitude, obs.latitude, obs.longitude) <= radiusNm
            }
            res.copy(observations = filtered)
        }
    }
}

private fun executeReadsbRequest(
    client: OkHttpClient,
    url: String,
    id: String,
    displayName: String,
    startMs: Long,
    extraHeaders: Map<String, String> = emptyMap()
): Result<ProviderFetchResult> = runCatching {
    val builder = Request.Builder()
        .url(url)
        .header("User-Agent", "SkyAbove-AndroidTV/1.0")
        .header("Accept", "application/json")
    extraHeaders.forEach { (k, v) -> builder.header(k, v) }

    client.newCall(builder.build()).execute().use { response ->
        if (response.code == 429) {
            throw IOException("$displayName rate limited (HTTP 429)")
        }
        if (!response.isSuccessful) {
            throw IOException("$displayName HTTP ${response.code}")
        }
        val body = response.body?.string() ?: throw IOException("Empty response from $displayName")
        val nowMs = System.currentTimeMillis()
        val observations = ReadsbJsonParser.parse(body, id, nowMs)
        ProviderFetchResult(id, displayName, observations, nowMs - startMs)
    }
}
