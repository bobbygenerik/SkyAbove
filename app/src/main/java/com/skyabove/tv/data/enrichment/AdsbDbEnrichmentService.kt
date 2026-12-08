package com.skyabove.tv.data.enrichment

import com.skyabove.tv.data.local.RouteCacheDao
import com.skyabove.tv.data.local.RouteCacheEntity
import com.skyabove.tv.domain.model.AirportRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

data class FlightRouteEnrichment(
    val callsign: String,
    val airlineName: String?,
    val origin: AirportRef?,
    val destination: AirportRef?
)

/**
 * Enriches flight callsigns with origin/destination airports and airline names using the
 * free, keyless ADSBDB API (https://api.adsbdb.com/v0/callsign/{CALLSIGN}).
 *
 * All responses (including negative lookups) are cached in Room for 12 hours and strictly
 * rate-limited to 1 request per 1.5 seconds so we remain well within public fair-use limits.
 */
class AdsbDbEnrichmentService(
    private val client: OkHttpClient,
    private val routeCacheDao: RouteCacheDao
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val requestMutex = Mutex()
    private var lastNetworkRequestMs = 0L

    companion object {
        private const val CACHE_TTL_MS = 12L * 60L * 60L * 1000L
        private const val MIN_REQUEST_SPACING_MS = 1_500L
    }

    suspend fun lookupCallsign(rawCallsign: String): FlightRouteEnrichment? = withContext(Dispatchers.IO) {
        val callsign = rawCallsign.trim().uppercase()
        if (callsign.length < 4) return@withContext null

        val now = System.currentTimeMillis()
        val cached = routeCacheDao.getByCallsign(callsign)
        if (cached != null && now - cached.cachedAtEpochMs < CACHE_TTL_MS) {
            return@withContext cached.toDomain()
        }

        requestMutex.withLock {
            val rechecked = routeCacheDao.getByCallsign(callsign)
            if (rechecked != null && System.currentTimeMillis() - rechecked.cachedAtEpochMs < CACHE_TTL_MS) {
                return@withContext rechecked.toDomain()
            }

            val elapsed = System.currentTimeMillis() - lastNetworkRequestMs
            if (elapsed < MIN_REQUEST_SPACING_MS) {
                kotlinx.coroutines.delay(MIN_REQUEST_SPACING_MS - elapsed)
            }
            lastNetworkRequestMs = System.currentTimeMillis()

            val result = fetchFromNetwork(callsign)
            routeCacheDao.upsert(
                RouteCacheEntity(
                    callsign = callsign,
                    airlineName = result?.airlineName,
                    originIata = result?.origin?.iata,
                    originIcao = result?.origin?.icao,
                    originName = result?.origin?.name,
                    originCity = result?.origin?.city,
                    originLat = result?.origin?.latitude,
                    originLon = result?.origin?.longitude,
                    destIata = result?.destination?.iata,
                    destIcao = result?.destination?.icao,
                    destName = result?.destination?.name,
                    destCity = result?.destination?.city,
                    destLat = result?.destination?.latitude,
                    destLon = result?.destination?.longitude,
                    cachedAtEpochMs = System.currentTimeMillis()
                )
            )
            result
        }
    }

    private fun fetchFromNetwork(callsign: String): FlightRouteEnrichment? {
        return runCatching {
            val request = Request.Builder()
                .url("https://api.adsbdb.com/v0/callsign/$callsign")
                .header("User-Agent", "SkyAbove-AndroidTV/1.0")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string() ?: return@use null
                val root = json.parseToJsonElement(body).jsonObject
                val respObj = root["response"] as? JsonObject ?: return@use null
                val routeObj = respObj["flightroute"] as? JsonObject ?: return@use null

                val airlineObj = routeObj["airline"] as? JsonObject
                val airlineName = airlineObj?.str("name")
                val origin = (routeObj["origin"] as? JsonObject)?.toAirportRef()
                val dest = (routeObj["destination"] as? JsonObject)?.toAirportRef()

                FlightRouteEnrichment(
                    callsign = callsign,
                    airlineName = airlineName,
                    origin = origin,
                    destination = dest
                )
            }
        }.getOrNull()
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    private fun JsonObject.dbl(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.toAirportRef(): AirportRef? {
        val iata = str("iata_code")
        val icao = str("icao_code")
        if (iata == null && icao == null) return null
        return AirportRef(
            iata = iata,
            icao = icao,
            name = str("name"),
            city = str("municipality"),
            latitude = dbl("latitude"),
            longitude = dbl("longitude")
        )
    }

    private fun RouteCacheEntity.toDomain(): FlightRouteEnrichment? {
        if (airlineName == null && originIata == null && originIcao == null && destIata == null && destIcao == null) {
            return null
        }
        val origin = if (originIata != null || originIcao != null) {
            AirportRef(originIata, originIcao, originName, originCity, originLat, originLon)
        } else null
        val dest = if (destIata != null || destIcao != null) {
            AirportRef(destIata, destIcao, destName, destCity, destLat, destLon)
        } else null
        return FlightRouteEnrichment(callsign, airlineName, origin, dest)
    }
}
