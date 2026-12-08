package com.skyabove.tv.data.provider

import com.skyabove.tv.domain.math.AviationMath
import com.skyabove.tv.domain.model.AirportRef
import com.skyabove.tv.domain.model.RawAircraftObservation
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Offline simulated airspace provider for development, demos, and testing without internet access.
 * Spawns realistic commercial, cargo, private, military, and helicopter traffic around any home location
 * and advances their trajectories smoothly using real-world kinematics.
 */
class SimulatedAirspaceProvider : AdsbProvider {
    override val id = "simulated"
    override val displayName = "Simulated Airspace"
    override val minRefreshIntervalSec = 2
    override val requiresAuth = false

    private data class SimFlight(
        val icao24: String,
        val callsign: String,
        val registration: String,
        val typeCode: String,
        val model: String,
        val operator: String,
        val emitterCategory: String,
        val dbFlags: Int,
        val squawk: String,
        val origin: AirportRef?,
        val destination: AirportRef?,
        var lat: Double,
        var lon: Double,
        var altitudeFt: Double,
        var targetAltitudeFt: Double,
        var groundSpeedKt: Double,
        var headingDeg: Double,
        var turnRateDegPerSec: Double
    )

    private var anchorLat: Double = Double.NaN
    private var anchorLon: Double = Double.NaN
    private var lastTickMs: Long = 0L
    private val flights = mutableListOf<SimFlight>()

    private data class Template(
        val callsign: String,
        val reg: String,
        val type: String,
        val model: String,
        val operator: String,
        val emitterCat: String,
        val dbFlags: Int,
        val altFt: Double,
        val speedKt: Double,
        val originCode: String?,
        val destCode: String?
    )

    private val templates = listOf(
        Template("DAL402", "N856DN", "B739", "Boeing 737-900", "Delta Air Lines", "A3", 0, 28000.0, 445.0, "ATL", "JFK"),
        Template("UAL184", "N27519", "B789", "Boeing 787-9 Dreamliner", "United Airlines", "A5", 0, 37000.0, 492.0, "SFO", "LHR"),
        Template("AAL100", "N735AT", "B77W", "Boeing 777-300ER", "American Airlines", "A5", 0, 35000.0, 488.0, "JFK", "LHR"),
        Template("JBU516", "N982JB", "A21N", "Airbus A321neo", "JetBlue Airways", "A3", 0, 14500.0, 335.0, "BOS", "FLL"),
        Template("BAW178", "G-STBN", "B77W", "Boeing 777-300ER", "British Airways", "A5", 0, 36000.0, 495.0, "JFK", "LHR"),
        Template("DLH401", "D-ABYT", "B748", "Boeing 747-8", "Lufthansa", "A5", 0, 34000.0, 502.0, "JFK", "FRA"),
        Template("AFR007", "F-HTYA", "A359", "Airbus A350-900", "Air France", "A5", 0, 38000.0, 498.0, "JFK", "CDG"),
        Template("SWA2214", "N8812Q", "B38M", "Boeing 737 MAX 8", "Southwest Airlines", "A3", 0, 19000.0, 395.0, "MDW", "LGA"),
        Template("RPA4420", "N228JQ", "E75L", "Embraer E175 (Long Wing)", "Republic Airways", "A3", 0, 7200.0, 248.0, "DCA", "LGA"),
        Template("SKW3910", "N294SY", "E75S", "Embraer E175", "SkyWest Airlines", "A3", 0, 11400.0, 295.0, "ORD", "EWR"),
        Template("FDX119", "N892FD", "B77L", "Boeing 777F", "FedEx Express", "A5", 0, 31000.0, 472.0, "MEM", "EWR"),
        Template("UPS204", "N577UP", "B748", "Boeing 747-8F", "UPS Airlines", "A5", 0, 29000.0, 480.0, "SDF", "CGN"),
        Template("GTI742", "N458MC", "B744", "Boeing 747-400F", "Atlas Air", "A5", 0, 33000.0, 485.0, "ANC", "JFK"),
        Template("N650GA", "N650GA", "G650", "Gulfstream G650", "Private Aviation", "A2", 0, 43000.0, 505.0, "TEB", "VNY"),
        Template("N172SP", "N172SP", "C172", "Cessna 172 Skyhawk", "Private", "A1", 0, 3500.0, 108.0, null, null),
        Template("N822SR", "N822SR", "SR22", "Cirrus SR22", "Private", "A1", 0, 6500.0, 168.0, null, null),
        Template("EJA354", "N354QS", "C56X", "Cessna Citation Excel", "NetJets", "A2", 0, 24000.0, 410.0, "TEB", "PBI"),
        Template("RCH841", "08-8192", "C17", "Boeing C-17 Globemaster III", "US Air Force", "A5", 1, 26000.0, 435.0, "WRI", "RMS"),
        Template("REACH19", "62-3540", "K35R", "Boeing KC-135 Stratotanker", "US Air Force", "A5", 1, 27500.0, 440.0, null, null),
        Template("N407NY", "N407NY", "H135", "Airbus H135", "Metro Air Support", "A7", 0, 1400.0, 118.0, null, null),
        Template("UAE202", "A6-EUX", "A388", "Airbus A380-800", "Emirates", "A5", 0, 39000.0, 510.0, "JFK", "DXB"),
        Template("ASA31", "N938AK", "B39M", "Boeing 737 MAX 9", "Alaska Airlines", "A3", 0, 16500.0, 360.0, "SEA", "JFK")
    )

    override suspend fun fetchAircraft(
        latitude: Double,
        longitude: Double,
        radiusNm: Double
    ): Result<ProviderFetchResult> {
        val nowMs = System.currentTimeMillis()
        synchronized(flights) {
            val movedHome = anchorLat.isNaN() ||
                AviationMath.haversineDistanceNm(anchorLat, anchorLon, latitude, longitude) > 5.0
            if (movedHome || flights.isEmpty()) {
                initializeFlights(latitude, longitude, radiusNm)
                anchorLat = latitude
                anchorLon = longitude
                lastTickMs = nowMs
            } else {
                val dtSec = ((nowMs - lastTickMs) / 1000.0).coerceIn(0.0, 15.0)
                lastTickMs = nowMs
                advanceFlights(latitude, longitude, radiusNm, dtSec)
            }

            val observations = flights.map { f ->
                val vSpeed = when {
                    f.targetAltitudeFt - f.altitudeFt > 150.0 -> 1400.0
                    f.targetAltitudeFt - f.altitudeFt < -150.0 -> -1200.0
                    else -> 0.0
                }
                RawAircraftObservation(
                    icao24 = f.icao24,
                    callsign = f.callsign,
                    registration = f.registration,
                    aircraftTypeCode = f.typeCode,
                    aircraftModel = f.model,
                    operatorName = f.operator,
                    latitude = f.lat,
                    longitude = f.lon,
                    barometricAltitudeFt = f.altitudeFt,
                    geometricAltitudeFt = f.altitudeFt + 150.0,
                    groundSpeedKt = f.groundSpeedKt,
                    verticalSpeedFpm = vSpeed,
                    headingDeg = f.headingDeg,
                    squawk = f.squawk,
                    onGround = false,
                    emitterCategory = f.emitterCategory,
                    dbFlags = f.dbFlags,
                    seenPosSeconds = 0.2,
                    observedAtEpochMs = nowMs,
                    providerId = id,
                    originAirport = f.origin,
                    destinationAirport = f.destination
                )
            }
            return Result.success(
                ProviderFetchResult(
                    providerId = id,
                    providerName = displayName,
                    observations = observations,
                    latencyMs = 1L,
                    isSimulated = true
                )
            )
        }
    }

    private fun initializeFlights(homeLat: Double, homeLon: Double, radiusNm: Double) {
        flights.clear()
        val rng = Random(4207)
        val effectiveRadius = radiusNm.coerceIn(12.0, 120.0)

        templates.forEachIndexed { idx, tpl ->
            val angleRad = (idx.toDouble() / templates.size) * 2.0 * Math.PI + rng.nextDouble(-0.2, 0.2)
            val distFrac = when {
                idx % 5 == 0 -> rng.nextDouble(0.06, 0.22) // close overhead traffic
                idx % 3 == 0 -> rng.nextDouble(0.22, 0.52)
                else -> rng.nextDouble(0.45, 0.88)
            }
            val distNm = effectiveRadius * distFrac
            val (lat, lon) = offsetByNm(homeLat, homeLon, distNm, Math.toDegrees(angleRad))

            // Aim flights across the airspace so several pass near overhead
            val bearingToHome = AviationMath.initialBearingDeg(lat, lon, homeLat, homeLon)
            val heading = (bearingToHome + rng.nextDouble(-55.0, 55.0) + 360.0) % 360.0
            val altDelta = when (idx % 4) {
                0 -> 4000.0
                1 -> -3500.0
                else -> 0.0
            }
            val targetAlt = (tpl.altFt + altDelta).coerceIn(1200.0, 45000.0)

            flights.add(
                SimFlight(
                    icao24 = "a0%04x".format(idx + 100),
                    callsign = tpl.callsign,
                    registration = tpl.reg,
                    typeCode = tpl.type,
                    model = tpl.model,
                    operator = tpl.operator,
                    emitterCategory = tpl.emitterCat,
                    dbFlags = tpl.dbFlags,
                    squawk = "%04d".format(1200 + idx * 111),
                    origin = tpl.originCode?.let { AirportRef(it, null, null, null, null, null) },
                    destination = tpl.destCode?.let { AirportRef(it, null, null, null, null, null) },
                    lat = lat,
                    lon = lon,
                    altitudeFt = tpl.altFt,
                    targetAltitudeFt = targetAlt,
                    groundSpeedKt = tpl.speedKt,
                    headingDeg = heading,
                    turnRateDegPerSec = if (tpl.emitterCat == "A7" || tpl.emitterCat == "A1") 1.4 else 0.0
                )
            )
        }
    }

    private fun advanceFlights(homeLat: Double, homeLon: Double, radiusNm: Double, dtSec: Double) {
        val boundaryNm = radiusNm.coerceIn(12.0, 140.0) * 1.05
        for (f in flights) {
            if (f.turnRateDegPerSec != 0.0) {
                f.headingDeg = (f.headingDeg + f.turnRateDegPerSec * dtSec + 360.0) % 360.0
            }
            val (nextLat, nextLon) = AviationMath.deadReckon(
                f.lat, f.lon, f.groundSpeedKt, f.headingDeg, dtSec
            )
            f.lat = nextLat
            f.lon = nextLon

            val altDiff = f.targetAltitudeFt - f.altitudeFt
            if (kotlin.math.abs(altDiff) > 50.0) {
                val step = (if (altDiff > 0) 24.0 else -20.0) * dtSec
                f.altitudeFt = (f.altitudeFt + step).coerceIn(800.0, 45000.0)
            }

            // Gently steer flights back through the airspace if they reach the outer edge
            val dist = AviationMath.haversineDistanceNm(homeLat, homeLon, f.lat, f.lon)
            if (dist > boundaryNm) {
                val bearingHome = AviationMath.initialBearingDeg(f.lat, f.lon, homeLat, homeLon)
                f.headingDeg = (bearingHome + ((f.icao24.hashCode() % 40) - 20) + 360.0) % 360.0
            }
        }
    }

    private fun offsetByNm(lat: Double, lon: Double, distNm: Double, bearingDeg: Double): Pair<Double, Double> {
        val rad = Math.toRadians(bearingDeg)
        val dLat = (distNm * cos(rad)) / 60.0
        val dLon = (distNm * sin(rad)) / (60.0 * cos(Math.toRadians(lat)).coerceAtLeast(0.1))
        return (lat + dLat) to (lon + dLon)
    }
}
