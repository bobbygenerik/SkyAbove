package com.skyabove.tv.domain.engine

import com.skyabove.tv.data.provider.AircraftClassifier
import com.skyabove.tv.domain.math.AviationMath
import com.skyabove.tv.domain.model.Aircraft
import com.skyabove.tv.domain.model.AircraftCategory
import com.skyabove.tv.domain.model.AirportRef
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.domain.model.ClimbStatus
import com.skyabove.tv.domain.model.DataQuality
import com.skyabove.tv.domain.model.RawAircraftObservation
import com.skyabove.tv.domain.model.TrailPoint
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Smooth 60/30 FPS aircraft motion, interpolation, and bounded dead-reckoning engine.
 *
 * - Smoothly blends newly arrived telemetry into displayed state to eliminate jumps.
 * - Rejects implausible coordinate spikes (e.g., > 25 NM jump in < 5 seconds).
 * - Extrapolates heading/ground speed/vertical speed between API polls, marking state as
 *   ESTIMATED after 14s and STALE after 35s, and expiring after 95s without contact.
 * - Maintains bounded per-aircraft trail history pruned by user trailLengthMinutes.
 */
class AircraftMotionEngine {

    private class TrackState(
        val icao24: String,
        var callsign: String?,
        var flightNumber: String?,
        var airlineName: String?,
        var registration: String?,
        var aircraftTypeCode: String?,
        var aircraftModel: String?,
        var originAirport: AirportRef?,
        var destinationAirport: AirportRef?,
        var squawk: String?,
        var onGround: Boolean,
        var category: AircraftCategory,
        var providerId: String,
        // Current rendered state
        var curLat: Double,
        var curLon: Double,
        var curBaroAltFt: Double?,
        var curGeomAltFt: Double?,
        var curGroundSpeedKt: Double?,
        var curVerticalSpeedFpm: Double?,
        var curHeadingDeg: Double?,
        // Target state from latest observation
        var targetLat: Double,
        var targetLon: Double,
        var targetBaroAltFt: Double?,
        var targetGeomAltFt: Double?,
        var targetHeadingDeg: Double?,
        // Timestamps
        var lastObservationMs: Long,
        var lastPositionMs: Long,
        var lastStepMs: Long,
        var lastTrailAppendMs: Long,
        val trail: ArrayDeque<TrailPoint>
    )

    private val tracks = ConcurrentHashMap<String, TrackState>()

    companion object {
        private const val ESTIMATED_THRESHOLD_MS = 14_000L
        private const val STALE_THRESHOLD_MS = 35_000L
        private const val MAX_EXTRAPOLATION_MS = 30_000L
        private const val EXPIRE_THRESHOLD_MS = 95_000L
        private const val TRAIL_SAMPLE_INTERVAL_MS = 3_500L
        private const val MAX_PLAUSIBLE_SPEED_NM_PER_SEC = 0.65 // ~2340 kt sanity bound
    }

    fun seedTrails(persistedTrails: Map<String, List<TrailPoint>>) {
        persistedTrails.forEach { (icao, points) ->
            tracks[icao]?.let { track ->
                if (track.trail.isEmpty()) {
                    points.forEach { track.trail.addLast(it) }
                }
            }
        }
    }

    fun applyRouteEnrichment(
        icao24: String,
        airlineName: String?,
        origin: AirportRef?,
        destination: AirportRef?
    ) {
        val track = tracks[icao24] ?: return
        synchronized(track) {
            if (!airlineName.isNullOrBlank()) track.airlineName = airlineName
            if (origin != null) track.originAirport = origin
            if (destination != null) track.destinationAirport = destination
        }
    }

    fun ingestObservations(
        observations: List<RawAircraftObservation>,
        nowMs: Long = System.currentTimeMillis()
    ) {
        for (obs in observations) {
            val key = obs.icao24.lowercase()
            val cleanedCallsign = obs.callsign?.trim()?.takeIf { it.isNotEmpty() }
            val classification = AircraftClassifier.classify(obs)
            val resolvedAirline = obs.operatorName?.takeIf { it.isNotBlank() }
                ?: AircraftClassifier.resolveAirlineFromCallsign(cleanedCallsign)
            val resolvedModel = obs.aircraftModel?.takeIf { it.isNotBlank() }
                ?: AircraftClassifier.resolveModelFromTypeCode(obs.aircraftTypeCode)
            val posEpochMs = (obs.observedAtEpochMs - (obs.seenPosSeconds * 1000.0).toLong())
                .coerceAtMost(nowMs)

            val existing = tracks[key]
            if (existing == null) {
                val initAlt = obs.barometricAltitudeFt ?: obs.geometricAltitudeFt ?: 0.0
                val initialTrail = ArrayDeque<TrailPoint>(64)
                initialTrail.addLast(
                    TrailPoint(obs.latitude, obs.longitude, initAlt, posEpochMs, estimated = false)
                )
                tracks[key] = TrackState(
                    icao24 = key,
                    callsign = cleanedCallsign,
                    flightNumber = cleanedCallsign,
                    airlineName = resolvedAirline,
                    registration = obs.registration?.trim()?.takeIf { it.isNotEmpty() },
                    aircraftTypeCode = obs.aircraftTypeCode?.trim()?.takeIf { it.isNotEmpty() },
                    aircraftModel = resolvedModel,
                    originAirport = obs.originAirport,
                    destinationAirport = obs.destinationAirport,
                    squawk = obs.squawk?.trim()?.takeIf { it.isNotEmpty() },
                    onGround = obs.onGround,
                    category = classification,
                    providerId = obs.providerId,
                    curLat = obs.latitude,
                    curLon = obs.longitude,
                    curBaroAltFt = obs.barometricAltitudeFt,
                    curGeomAltFt = obs.geometricAltitudeFt,
                    curGroundSpeedKt = obs.groundSpeedKt,
                    curVerticalSpeedFpm = obs.verticalSpeedFpm,
                    curHeadingDeg = obs.headingDeg,
                    targetLat = obs.latitude,
                    targetLon = obs.longitude,
                    targetBaroAltFt = obs.barometricAltitudeFt,
                    targetGeomAltFt = obs.geometricAltitudeFt,
                    targetHeadingDeg = obs.headingDeg,
                    lastObservationMs = nowMs,
                    lastPositionMs = posEpochMs,
                    lastStepMs = nowMs,
                    lastTrailAppendMs = posEpochMs,
                    trail = initialTrail
                )
            } else {
                synchronized(existing) {
                    val dtSec = ((nowMs - existing.lastObservationMs) / 1000.0).coerceAtLeast(0.5)
                    val jumpNm = AviationMath.haversineDistanceNm(
                        existing.targetLat, existing.targetLon, obs.latitude, obs.longitude
                    )
                    // Reject extreme corrupted ADS-B coordinate spikes unless stale
                    val isPlausible = jumpNm <= MAX_PLAUSIBLE_SPEED_NM_PER_SEC * dtSec + 4.0 ||
                        (nowMs - existing.lastObservationMs) > 30_000L

                    if (isPlausible) {
                        existing.targetLat = obs.latitude
                        existing.targetLon = obs.longitude
                        existing.lastPositionMs = posEpochMs
                    }
                    if (cleanedCallsign != null) {
                        existing.callsign = cleanedCallsign
                        existing.flightNumber = cleanedCallsign
                    }
                    if (resolvedAirline != null) existing.airlineName = resolvedAirline
                    if (!obs.registration.isNullOrBlank()) existing.registration = obs.registration.trim()
                    if (!obs.aircraftTypeCode.isNullOrBlank()) existing.aircraftTypeCode = obs.aircraftTypeCode.trim()
                    if (resolvedModel != null) existing.aircraftModel = resolvedModel
                    if (obs.originAirport != null) existing.originAirport = obs.originAirport
                    if (obs.destinationAirport != null) existing.destinationAirport = obs.destinationAirport
                    if (!obs.squawk.isNullOrBlank()) existing.squawk = obs.squawk.trim()
                    existing.onGround = obs.onGround
                    if (classification != AircraftCategory.UNKNOWN || existing.category == AircraftCategory.UNKNOWN) {
                        existing.category = classification
                    }
                    existing.providerId = obs.providerId
                    if (obs.barometricAltitudeFt != null) existing.targetBaroAltFt = obs.barometricAltitudeFt
                    if (obs.geometricAltitudeFt != null) existing.targetGeomAltFt = obs.geometricAltitudeFt
                    if (obs.groundSpeedKt != null) existing.curGroundSpeedKt = obs.groundSpeedKt
                    if (obs.verticalSpeedFpm != null) existing.curVerticalSpeedFpm = obs.verticalSpeedFpm
                    if (obs.headingDeg != null) existing.targetHeadingDeg = obs.headingDeg
                    existing.lastObservationMs = nowMs
                }
            }
        }
    }

    /**
     * Advances interpolation & bounded prediction by one frame and returns the filtered,
     * sorted list of [Aircraft] around the user's home location.
     */
    fun step(
        settings: AppSettings,
        nowMs: Long = System.currentTimeMillis()
    ): List<Aircraft> {
        val homeLat = settings.homeLocation.latitude
        val homeLon = settings.homeLocation.longitude
        val maxTrailAgeMs = settings.trailLengthMinutes * 60_000L
        val maxTrailPoints = settings.graphicsQuality.maxTrailPoints
        val maxRadiusNm = settings.trackingRadiusNm * 1.12 // slight hysteresis margin

        val result = ArrayList<Aircraft>(tracks.size)
        val iterator = tracks.entries.iterator()

        while (iterator.hasNext()) {
            val entry = iterator.next()
            val track = entry.value
            synchronized(track) {
                val ageMs = nowMs - track.lastObservationMs
                if (ageMs > EXPIRE_THRESHOLD_MS) {
                    iterator.remove()
                    return@synchronized
                }

                val dtSec = ((nowMs - track.lastStepMs) / 1000.0).coerceIn(0.0, 1.0)
                track.lastStepMs = nowMs

                val posAgeMs = nowMs - track.lastPositionMs
                val quality = when {
                    posAgeMs > STALE_THRESHOLD_MS -> DataQuality.STALE
                    posAgeMs > ESTIMATED_THRESHOLD_MS -> DataQuality.ESTIMATED
                    else -> DataQuality.LIVE
                }

                // 1. Advance target with bounded dead reckoning between polls
                val canExtrapolate = !track.onGround && posAgeMs < MAX_EXTRAPOLATION_MS
                if (canExtrapolate && dtSec > 0.0) {
                    val gs = track.curGroundSpeedKt
                    val hdg = track.targetHeadingDeg ?: track.curHeadingDeg
                    if (gs != null && hdg != null && gs > 15.0) {
                        val (nextLat, nextLon) = AviationMath.deadReckon(
                            track.targetLat, track.targetLon, gs, hdg, dtSec
                        )
                        track.targetLat = nextLat
                        track.targetLon = nextLon
                    }
                    val vSpeed = track.curVerticalSpeedFpm
                    if (vSpeed != null && abs(vSpeed) > 60.0) {
                        val deltaFt = (vSpeed / 60.0) * dtSec
                        track.targetBaroAltFt = track.targetBaroAltFt?.let { (it + deltaFt).coerceAtLeast(0.0) }
                        track.targetGeomAltFt = track.targetGeomAltFt?.let { (it + deltaFt).coerceAtLeast(0.0) }
                    }
                }

                // 2. Exponential smoothing toward target state (smoothly absorbs API corrections)
                val blend = (1.0 - kotlin.math.exp(-dtSec * 3.8)).coerceIn(0.05, 1.0)
                track.curLat += (track.targetLat - track.curLat) * blend
                track.curLon += (track.targetLon - track.curLon) * blend

                track.targetBaroAltFt?.let { tAlt ->
                    track.curBaroAltFt = track.curBaroAltFt?.let { it + (tAlt - it) * blend } ?: tAlt
                }
                track.targetGeomAltFt?.let { tAlt ->
                    track.curGeomAltFt = track.curGeomAltFt?.let { it + (tAlt - it) * blend } ?: tAlt
                }
                track.targetHeadingDeg?.let { tHdg ->
                    track.curHeadingDeg = track.curHeadingDeg?.let {
                        AviationMath.lerpAngleDeg(it, tHdg, blend)
                    } ?: tHdg
                }

                // 3. Maintain trail history
                val effAlt = track.curBaroAltFt ?: track.curGeomAltFt ?: 0.0
                if (nowMs - track.lastTrailAppendMs >= TRAIL_SAMPLE_INTERVAL_MS && quality != DataQuality.STALE) {
                    track.trail.addLast(
                        TrailPoint(
                            latitude = track.curLat,
                            longitude = track.curLon,
                            altitudeFt = effAlt,
                            timestampMs = nowMs,
                            estimated = quality != DataQuality.LIVE
                        )
                    )
                    track.lastTrailAppendMs = nowMs
                }
                while (track.trail.size > maxTrailPoints ||
                    (track.trail.size > 2 && nowMs - track.trail.first().timestampMs > maxTrailAgeMs)
                ) {
                    track.trail.removeFirst()
                }

                // 4. Compute observer-relative geometry & filters
                val distNm = AviationMath.haversineDistanceNm(homeLat, homeLon, track.curLat, track.curLon)
                if (distNm > maxRadiusNm) return@synchronized

                val altForFilter = track.curBaroAltFt ?: track.curGeomAltFt
                if (altForFilter != null) {
                    if (altForFilter < settings.minAltitudeFt || altForFilter > settings.maxAltitudeFt) return@synchronized
                }
                if (track.category !in settings.enabledCategories) return@synchronized

                val bearing = AviationMath.initialBearingDeg(homeLat, homeLon, track.curLat, track.curLon)
                val enu = AviationMath.toLocalEnu(homeLat, homeLon, track.curLat, track.curLon, effAlt)
                val elevDeg = AviationMath.elevationAngleDeg(enu)
                val cpa = AviationMath.computeClosestApproach(
                    homeLat, homeLon, track.curLat, track.curLon,
                    track.curGroundSpeedKt, track.curHeadingDeg
                )

                val climbStatus = when {
                    track.curVerticalSpeedFpm == null -> ClimbStatus.UNKNOWN
                    track.curVerticalSpeedFpm!! > 250.0 -> ClimbStatus.CLIMBING
                    track.curVerticalSpeedFpm!! < -250.0 -> ClimbStatus.DESCENDING
                    else -> ClimbStatus.LEVEL
                }

                result.add(
                    Aircraft(
                        icao24 = track.icao24,
                        callsign = track.callsign,
                        flightNumber = track.flightNumber,
                        airlineName = track.airlineName,
                        registration = track.registration,
                        aircraftTypeCode = track.aircraftTypeCode,
                        aircraftModel = track.aircraftModel,
                        originAirport = track.originAirport,
                        destinationAirport = track.destinationAirport,
                        latitude = track.curLat,
                        longitude = track.curLon,
                        barometricAltitudeFt = track.curBaroAltFt,
                        geometricAltitudeFt = track.curGeomAltFt,
                        groundSpeedKt = track.curGroundSpeedKt,
                        verticalSpeedFpm = track.curVerticalSpeedFpm,
                        headingDeg = track.curHeadingDeg,
                        squawk = track.squawk,
                        onGround = track.onGround,
                        distanceNm = distNm,
                        bearingDeg = bearing,
                        elevationAngleDeg = elevDeg,
                        estimatedClosestApproachSec = cpa?.timeToClosestSec,
                        estimatedClosestDistanceNm = cpa?.closestDistanceNm,
                        climbStatus = climbStatus,
                        category = track.category,
                        dataQuality = quality,
                        lastContactEpochMs = track.lastObservationMs,
                        lastPositionEpochMs = track.lastPositionMs,
                        providerId = track.providerId,
                        trail = track.trail.toList()
                    )
                )
            }
        }

        result.sortBy { it.distanceNm }
        return result
    }

    fun clear() {
        tracks.clear()
    }
}
