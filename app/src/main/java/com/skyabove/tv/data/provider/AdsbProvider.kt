package com.skyabove.tv.data.provider

import com.skyabove.tv.domain.model.RawAircraftObservation

data class ProviderFetchResult(
    val providerId: String,
    val providerName: String,
    val observations: List<RawAircraftObservation>,
    val latencyMs: Long,
    val isSimulated: Boolean = false
)

/**
 * Modular interface for live or local ADS-B aircraft data providers.
 * New providers can be added by implementing this interface and registering
 * them in [com.skyabove.tv.data.repository.AirspaceRepository].
 */
interface AdsbProvider {
    val id: String
    val displayName: String
    val minRefreshIntervalSec: Int
    val requiresAuth: Boolean

    suspend fun fetchAircraft(
        latitude: Double,
        longitude: Double,
        radiusNm: Double
    ): Result<ProviderFetchResult>
}
