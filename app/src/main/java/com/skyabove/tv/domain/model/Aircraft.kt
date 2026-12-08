package com.skyabove.tv.domain.model

enum class AircraftCategory(val displayName: String) {
    COMMERCIAL("Commercial"),
    CARGO("Cargo"),
    PRIVATE("Private"),
    MILITARY("Military"),
    HELICOPTER("Helicopter"),
    UNKNOWN("Unclassified")
}

enum class ClimbStatus(val symbol: String, val label: String) {
    CLIMBING("▲", "Climbing"),
    DESCENDING("▼", "Descending"),
    LEVEL("—", "Level"),
    UNKNOWN("?", "Unknown")
}

enum class DataQuality(val label: String) {
    LIVE("LIVE"),
    ESTIMATED("EST"),
    STALE("STALE")
}

data class AirportRef(
    val iata: String?,
    val icao: String?,
    val name: String?,
    val city: String?,
    val latitude: Double?,
    val longitude: Double?
) {
    val displayCode: String
        get() = iata?.takeIf { it.isNotBlank() }
            ?: icao?.takeIf { it.isNotBlank() }
            ?: "—"
}

data class TrailPoint(
    val latitude: Double,
    val longitude: Double,
    val altitudeFt: Double,
    val timestampMs: Long,
    val estimated: Boolean = false
)

/**
 * Raw observation returned by an ADS-B data provider before interpolation,
 * enrichment, and observer-relative geometry calculation.
 * Null fields explicitly represent unavailable data and are never fabricated.
 */
data class RawAircraftObservation(
    val icao24: String,
    val callsign: String? = null,
    val registration: String? = null,
    val aircraftTypeCode: String? = null,
    val aircraftModel: String? = null,
    val operatorName: String? = null,
    val latitude: Double,
    val longitude: Double,
    val barometricAltitudeFt: Double? = null,
    val geometricAltitudeFt: Double? = null,
    val groundSpeedKt: Double? = null,
    val verticalSpeedFpm: Double? = null,
    val headingDeg: Double? = null,
    val squawk: String? = null,
    val onGround: Boolean = false,
    val emitterCategory: String? = null,
    val dbFlags: Int = 0,
    val seenPosSeconds: Double = 0.0,
    val observedAtEpochMs: Long = System.currentTimeMillis(),
    val providerId: String,
    val originAirport: AirportRef? = null,
    val destinationAirport: AirportRef? = null
)

/**
 * Enriched, interpolated, observer-relative aircraft state ready for rendering and HUD display.
 */
data class Aircraft(
    val icao24: String,
    val callsign: String?,
    val flightNumber: String?,
    val airlineName: String?,
    val registration: String?,
    val aircraftTypeCode: String?,
    val aircraftModel: String?,
    val originAirport: AirportRef?,
    val destinationAirport: AirportRef?,
    val latitude: Double,
    val longitude: Double,
    val barometricAltitudeFt: Double?,
    val geometricAltitudeFt: Double?,
    val groundSpeedKt: Double?,
    val verticalSpeedFpm: Double?,
    val headingDeg: Double?,
    val squawk: String?,
    val onGround: Boolean,
    val distanceNm: Double,
    val bearingDeg: Double,
    val elevationAngleDeg: Double,
    val estimatedClosestApproachSec: Int?,
    val estimatedClosestDistanceNm: Double?,
    val climbStatus: ClimbStatus,
    val category: AircraftCategory,
    val dataQuality: DataQuality,
    val lastContactEpochMs: Long,
    val lastPositionEpochMs: Long,
    val providerId: String,
    val trail: List<TrailPoint>
) {
    val displayIdentifier: String
        get() = flightNumber?.takeIf { it.isNotBlank() }
            ?: callsign?.takeIf { it.isNotBlank() }
            ?: registration?.takeIf { it.isNotBlank() }
            ?: icao24.uppercase()

    val effectiveAltitudeFt: Double?
        get() = barometricAltitudeFt ?: geometricAltitudeFt

    val routeSummary: String?
        get() {
            val o = originAirport?.displayCode?.takeIf { it != "—" }
            val d = destinationAirport?.displayCode?.takeIf { it != "—" }
            return if (o != null && d != null) "$o → $d" else null
        }
}
