package com.skyabove.tv.domain.math

import com.skyabove.tv.domain.model.AltitudeUnit
import com.skyabove.tv.domain.model.DistanceUnit
import com.skyabove.tv.domain.model.SpeedUnit
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class SolarPhase {
    NIGHT,
    DAWN,
    DAY,
    GOLDEN_HOUR,
    DUSK
}

data class SolarState(
    val elevationDeg: Double,
    val azimuthDeg: Double,
    val phase: SolarPhase,
    val daylightFactor: Float // 0f = deep night, 1f = full midday
)

data class EnuCoordinates(
    val eastMeters: Double,
    val northMeters: Double,
    val upMeters: Double
)

data class ClosestApproachResult(
    val timeToClosestSec: Int,
    val closestDistanceNm: Double
)

object AviationMath {
    const val EARTH_RADIUS_METERS = 6_371_000.0
    const val EARTH_RADIUS_NM = 3_440.065
    const val METERS_PER_FOOT = 0.3048
    const val METERS_PER_NM = 1_852.0
    const val MILES_PER_NM = 1.15078
    const val KM_PER_NM = 1.852
    const val NM_PER_MILE = 0.868976

    fun haversineDistanceNm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(rLat1) * cos(rLat2) * sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_NM * c
    }

    fun initialBearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(rLat2)
        val x = cos(rLat1) * sin(rLat2) - sin(rLat1) * cos(rLat2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /**
     * Converts target (lat, lon, altitudeFt) to local East-North-Up (meters) relative to observer,
     * applying Earth curvature drop for accurate horizon elevation angles.
     */
    fun toLocalEnu(
        homeLat: Double,
        homeLon: Double,
        targetLat: Double,
        targetLon: Double,
        targetAltitudeFt: Double
    ): EnuCoordinates {
        val dLatRad = Math.toRadians(targetLat - homeLat)
        val dLonRad = Math.toRadians(targetLon - homeLon)
        val avgLatRad = Math.toRadians((homeLat + targetLat) * 0.5)
        val north = dLatRad * EARTH_RADIUS_METERS
        val east = dLonRad * EARTH_RADIUS_METERS * cos(avgLatRad)
        val horizDistSq = east * east + north * north
        val curvatureDrop = horizDistSq / (2.0 * EARTH_RADIUS_METERS)
        val up = (targetAltitudeFt * METERS_PER_FOOT) - curvatureDrop
        return EnuCoordinates(east, north, up)
    }

    fun elevationAngleDeg(enu: EnuCoordinates): Double {
        val horiz = sqrt(enu.eastMeters * enu.eastMeters + enu.northMeters * enu.northMeters)
        if (horiz < 1.0) return 90.0
        return Math.toDegrees(atan2(enu.upMeters, horiz))
    }

    /**
     * Computes Closest Point of Approach (CPA) in 2D horizontal plane.
     * Returns null if aircraft is receding or stationary.
     */
    fun computeClosestApproach(
        homeLat: Double,
        homeLon: Double,
        acLat: Double,
        acLon: Double,
        groundSpeedKt: Double?,
        headingDeg: Double?
    ): ClosestApproachResult? {
        if (groundSpeedKt == null || headingDeg == null || groundSpeedKt < 15.0) return null
        val enu = toLocalEnu(homeLat, homeLon, acLat, acLon, 0.0)
        val rx = enu.eastMeters
        val ry = enu.northMeters

        val speedMps = groundSpeedKt * (METERS_PER_NM / 3600.0)
        val headingRad = Math.toRadians(headingDeg)
        val vx = speedMps * sin(headingRad)
        val vy = speedMps * cos(headingRad)

        val vSq = vx * vx + vy * vy
        if (vSq < 1e-3) return null

        val tCpaSec = -(rx * vx + ry * vy) / vSq
        if (tCpaSec <= 0.0 || tCpaSec > 7200.0) return null

        val cpaX = rx + vx * tCpaSec
        val cpaY = ry + vy * tCpaSec
        val cpaDistNm = sqrt(cpaX * cpaX + cpaY * cpaY) / METERS_PER_NM
        return ClosestApproachResult(
            timeToClosestSec = tCpaSec.toInt(),
            closestDistanceNm = cpaDistNm
        )
    }

    /**
     * Dead-reckoning step along current heading & ground speed over dtSeconds.
     */
    fun deadReckon(
        lat: Double,
        lon: Double,
        groundSpeedKt: Double,
        headingDeg: Double,
        dtSeconds: Double
    ): Pair<Double, Double> {
        if (dtSeconds <= 0.0 || groundSpeedKt <= 0.5) return lat to lon
        val distMeters = groundSpeedKt * (METERS_PER_NM / 3600.0) * dtSeconds
        val angularDist = distMeters / EARTH_RADIUS_METERS
        val bearingRad = Math.toRadians(headingDeg)
        val lat1 = Math.toRadians(lat)
        val lon1 = Math.toRadians(lon)

        val lat2 = asin(
            (sin(lat1) * cos(angularDist) + cos(lat1) * sin(angularDist) * cos(bearingRad))
                .coerceIn(-1.0, 1.0)
        )
        val lon2 = lon1 + atan2(
            sin(bearingRad) * sin(angularDist) * cos(lat1),
            cos(angularDist) - sin(lat1) * sin(lat2)
        )
        return Math.toDegrees(lat2) to ((Math.toDegrees(lon2) + 540.0) % 360.0 - 180.0)
    }

    fun shortestAngleDeltaDeg(fromDeg: Double, toDeg: Double): Double {
        return ((toDeg - fromDeg + 540.0) % 360.0) - 180.0
    }

    fun lerpAngleDeg(fromDeg: Double, toDeg: Double, alpha: Double): Double {
        val delta = shortestAngleDeltaDeg(fromDeg, toDeg)
        return (fromDeg + delta * alpha + 360.0) % 360.0
    }

    fun cardinalDirection(bearingDeg: Double): String {
        val dirs = arrayOf(
            "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
            "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"
        )
        val idx = (((bearingDeg % 360.0) + 360.0) % 360.0 / 22.5 + 0.5).toInt() % 16
        return dirs[idx]
    }

    fun formatDistance(distanceNm: Double, unit: DistanceUnit): String = when (unit) {
        DistanceUnit.MILES -> String.format("%.1f %s", distanceNm * MILES_PER_NM, unit.suffix)
        DistanceUnit.KILOMETERS -> String.format("%.1f %s", distanceNm * KM_PER_NM, unit.suffix)
    }

    fun formatAltitude(altitudeFt: Double?, unit: AltitudeUnit): String {
        if (altitudeFt == null) return "—"
        return when (unit) {
            AltitudeUnit.FEET -> "%,d %s".format(altitudeFt.toInt(), unit.suffix)
            AltitudeUnit.METERS -> "%,d %s".format((altitudeFt * METERS_PER_FOOT).toInt(), unit.suffix)
        }
    }

    fun formatSpeed(speedKt: Double?, unit: SpeedUnit): String {
        if (speedKt == null) return "—"
        return when (unit) {
            SpeedUnit.KNOTS -> "${speedKt.toInt()} ${unit.suffix}"
            SpeedUnit.MPH -> "${(speedKt * MILES_PER_NM).toInt()} ${unit.suffix}"
            SpeedUnit.KMH -> "${(speedKt * KM_PER_NM).toInt()} ${unit.suffix}"
        }
    }

    fun formatVerticalSpeed(fpm: Double?, unit: AltitudeUnit): String {
        if (fpm == null) return "—"
        val sign = if (fpm >= 0) "+" else ""
        return when (unit) {
            AltitudeUnit.FEET -> "$sign${fpm.toInt()} fpm"
            AltitudeUnit.METERS -> "$sign${String.format("%.1f", fpm * METERS_PER_FOOT / 60.0)} m/s"
        }
    }

    fun formatEta(seconds: Int?): String {
        if (seconds == null || seconds < 0) return "—"
        val mins = seconds / 60
        val secs = seconds % 60
        return if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
    }

    /**
     * Computes solar elevation & azimuth for accurate dawn/day/sunset/night lighting.
     */
    fun computeSolarState(
        latitude: Double,
        longitude: Double,
        now: ZonedDateTime = ZonedDateTime.now()
    ): SolarState {
        val dayOfYear = now.dayOfYear
        val utcHours = now.withZoneSameInstant(java.time.ZoneOffset.UTC).let {
            it.hour + it.minute / 60.0 + it.second / 3600.0
        }
        val gamma = 2.0 * PI / 365.0 * (dayOfYear - 1 + (utcHours - 12.0) / 24.0)
        val decl = 0.006918 - 0.399912 * cos(gamma) + 0.070257 * sin(gamma) -
            0.006758 * cos(2 * gamma) + 0.000907 * sin(2 * gamma)
        val eqTime = 229.18 * (0.000075 + 0.001868 * cos(gamma) - 0.032077 * sin(gamma) -
            0.014615 * cos(2 * gamma) - 0.040849 * sin(2 * gamma))
        val solarTimeMin = (utcHours * 60.0 + eqTime + 4.0 * longitude + 1440.0) % 1440.0
        val hourAngleRad = Math.toRadians(solarTimeMin / 4.0 - 180.0)
        val latRad = Math.toRadians(latitude)

        val sinElev = (sin(latRad) * sin(decl) + cos(latRad) * cos(decl) * cos(hourAngleRad))
            .coerceIn(-1.0, 1.0)
        val elevDeg = Math.toDegrees(asin(sinElev))

        val cosAz = ((sin(decl) - sin(latRad) * sinElev) / (cos(latRad) * cos(asin(sinElev)).coerceAtLeast(1e-4)))
            .coerceIn(-1.0, 1.0)
        var azDeg = Math.toDegrees(kotlin.math.acos(cosAz))
        if (hourAngleRad > 0) azDeg = 360.0 - azDeg

        val isMorning = hourAngleRad < 0
        val phase = when {
            elevDeg < -6.0 -> SolarPhase.NIGHT
            elevDeg < 2.0 -> if (isMorning) SolarPhase.DAWN else SolarPhase.DUSK
            elevDeg < 14.0 -> SolarPhase.GOLDEN_HOUR
            else -> SolarPhase.DAY
        }
        val daylight = ((elevDeg + 8.0) / 26.0).coerceIn(0.0, 1.0).toFloat()
        return SolarState(
            elevationDeg = elevDeg,
            azimuthDeg = azDeg,
            phase = phase,
            daylightFactor = daylight
        )
    }

    /**
     * Computes bounding box (minLat, minLon, maxLat, maxLon) for OpenSky queries.
     */
    fun boundingBox(lat: Double, lon: Double, radiusNm: Double): DoubleArray {
        val latDelta = radiusNm / 60.0
        val lonDelta = radiusNm / (60.0 * cos(Math.toRadians(lat)).coerceAtLeast(0.1))
        return doubleArrayOf(
            (lat - latDelta).coerceIn(-89.9, 89.9),
            (lon - lonDelta).coerceIn(-179.9, 179.9),
            (lat + latDelta).coerceIn(-89.9, 89.9),
            (lon + lonDelta).coerceIn(-179.9, 179.9)
        )
    }
}
