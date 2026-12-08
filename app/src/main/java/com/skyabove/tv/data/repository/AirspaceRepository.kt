package com.skyabove.tv.data.repository

import com.skyabove.tv.data.enrichment.AdsbDbEnrichmentService
import com.skyabove.tv.data.enrichment.FlightRouteEnrichment
import com.skyabove.tv.data.local.TrailDao
import com.skyabove.tv.data.local.TrailPointEntity
import com.skyabove.tv.data.provider.AdsbFiProvider
import com.skyabove.tv.data.provider.AdsbLolProvider
import com.skyabove.tv.data.provider.AdsbProvider
import com.skyabove.tv.data.provider.AirplanesLiveProvider
import com.skyabove.tv.data.provider.LocalReceiverProvider
import com.skyabove.tv.data.provider.OpenSkyProvider
import com.skyabove.tv.data.provider.ProviderFetchResult
import com.skyabove.tv.data.provider.SimulatedAirspaceProvider
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.domain.model.DataProviderMode
import com.skyabove.tv.domain.model.RawAircraftObservation
import com.skyabove.tv.domain.model.TrailPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates modular ADS-B providers with automatic failover, backoff on failures/429s,
 * Room trail persistence, and cached ADSBDB route enrichment.
 */
class AirspaceRepository(
    client: OkHttpClient,
    private val trailDao: TrailDao,
    private val enrichmentService: AdsbDbEnrichmentService,
    private val settingsSnapshot: () -> AppSettings
) {
    private val adsbFi = AdsbFiProvider(client)
    private val adsbLol = AdsbLolProvider(client)
    private val openSky = OpenSkyProvider(client)
    private val airplanesLive = AirplanesLiveProvider(client) { settingsSnapshot().airplanesLiveApiKey }
    private val localReceiver = LocalReceiverProvider(client) { settingsSnapshot().localReceiverUrl }
    private val simulated = SimulatedAirspaceProvider()

    private val providerCooldownUntil = ConcurrentHashMap<String, Long>()

    suspend fun fetchLiveOrFallback(settings: AppSettings): Result<ProviderFetchResult> {
        val lat = settings.homeLocation.latitude
        val lon = settings.homeLocation.longitude
        val radiusNm = settings.trackingRadiusNm

        val candidates: List<AdsbProvider> = when (settings.dataProvider) {
            DataProviderMode.AUTO -> listOf(adsbFi, adsbLol, openSky)
            DataProviderMode.ADSB_FI -> listOf(adsbFi)
            DataProviderMode.ADSB_LOL -> listOf(adsbLol)
            DataProviderMode.OPENSKY -> listOf(openSky)
            DataProviderMode.AIRPLANES_LIVE -> listOf(airplanesLive)
            DataProviderMode.LOCAL_RECEIVER -> listOf(localReceiver)
            DataProviderMode.SIMULATED -> listOf(simulated)
        }

        val now = System.currentTimeMillis()
        var lastError: Throwable? = null

        for (provider in candidates) {
            val cooldown = providerCooldownUntil[provider.id] ?: 0L
            if (candidates.size > 1 && now < cooldown) continue

            val result = provider.fetchAircraft(lat, lon, radiusNm)
            if (result.isSuccess) {
                providerCooldownUntil.remove(provider.id)
                val fetched = result.getOrThrow()
                if (!fetched.isSimulated) {
                    persistTrailPoints(fetched.observations)
                }
                return result
            } else {
                lastError = result.exceptionOrNull()
                // Back off failing provider for 45 seconds in AUTO failover mode
                if (candidates.size > 1) {
                    providerCooldownUntil[provider.id] = now + 45_000L
                }
            }
        }

        // If all providers were in cooldown, retry the primary candidate directly
        if (lastError == null && candidates.isNotEmpty()) {
            return candidates.first().fetchAircraft(lat, lon, radiusNm)
        }

        return Result.failure(lastError ?: IllegalStateException("No ADS-B providers available"))
    }

    suspend fun loadRecentTrails(minutes: Int): Map<String, List<TrailPoint>> = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - minutes * 60_000L
        runCatching {
            trailDao.pruneOlderThan(cutoff - 5 * 60_000L)
            trailDao.getRecent(cutoff)
                .groupBy { it.icao24 }
                .mapValues { (_, list) ->
                    list.map {
                        TrailPoint(
                            latitude = it.latitude,
                            longitude = it.longitude,
                            altitudeFt = it.altitudeFt,
                            timestampMs = it.timestampMs,
                            estimated = false
                        )
                    }
                }
        }.getOrDefault(emptyMap())
    }

    suspend fun enrichCallsign(callsign: String): FlightRouteEnrichment? =
        enrichmentService.lookupCallsign(callsign)

    private suspend fun persistTrailPoints(observations: List<RawAircraftObservation>) =
        withContext(Dispatchers.IO) {
            runCatching {
                val entities = observations.map { obs ->
                    TrailPointEntity(
                        icao24 = obs.icao24.lowercase(),
                        latitude = obs.latitude,
                        longitude = obs.longitude,
                        altitudeFt = obs.barometricAltitudeFt ?: obs.geometricAltitudeFt ?: 0.0,
                        timestampMs = obs.observedAtEpochMs
                    )
                }
                if (entities.isNotEmpty()) {
                    trailDao.insertAll(entities)
                }
            }
        }
}
