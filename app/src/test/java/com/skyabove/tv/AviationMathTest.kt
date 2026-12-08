package com.skyabove.tv

import com.skyabove.tv.domain.math.AviationMath
import com.skyabove.tv.domain.model.AltitudeUnit
import com.skyabove.tv.domain.model.DistanceUnit
import com.skyabove.tv.domain.model.SpeedUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AviationMathTest {

    @Test
    fun haversineDistance_jfkToLga_isAccurate() {
        val distNm = AviationMath.haversineDistanceNm(40.6413, -73.7781, 40.7769, -73.8740)
        // JFK to LGA is approximately 9.2 NM
        assertEquals(9.2, distNm, 0.4)
    }

    @Test
    fun initialBearing_dueNorth_isZero() {
        val bearing = AviationMath.initialBearingDeg(40.0, -74.0, 41.0, -74.0)
        assertEquals(0.0, bearing, 0.5)
    }

    @Test
    fun elevationAngle_overheadAt10000ft_isHigh() {
        val enu = AviationMath.toLocalEnu(40.0, -74.0, 40.01, -74.0, 10000.0)
        val el = AviationMath.elevationAngleDeg(enu)
        assertTrue("Expected elevation > 60 deg, got $el", el > 60.0)
    }

    @Test
    fun closestApproach_approachingAircraft_returnsPositiveEta() {
        // Aircraft 10 NM south heading due North at 300 kt -> ~120s ETA
        val cpa = AviationMath.computeClosestApproach(
            homeLat = 40.0,
            homeLon = -74.0,
            acLat = 40.0 - 10.0 / 60.0,
            acLon = -74.0,
            groundSpeedKt = 300.0,
            headingDeg = 0.0
        )
        assertNotNull(cpa)
        assertEquals(120.0, cpa!!.timeToClosestSec.toDouble(), 5.0)
        assertTrue(cpa.closestDistanceNm < 0.2)
    }

    @Test
    fun closestApproach_recedingAircraft_returnsNull() {
        val cpa = AviationMath.computeClosestApproach(
            homeLat = 40.0,
            homeLon = -74.0,
            acLat = 40.2,
            acLon = -74.0,
            groundSpeedKt = 350.0,
            headingDeg = 0.0
        )
        assertNull(cpa)
    }

    @Test
    fun deadReckoning_movesNorthAtExpectedSpeed() {
        // 360 kt for 60 seconds = 6 NM = 0.1 deg latitude
        val (lat2, lon2) = AviationMath.deadReckon(40.0, -74.0, 360.0, 0.0, 60.0)
        assertEquals(40.1, lat2, 0.005)
        assertEquals(-74.0, lon2, 0.005)
    }

    @Test
    fun shortestAngleDelta_wrapsAcrossNorth() {
        assertEquals(20.0, AviationMath.shortestAngleDeltaDeg(350.0, 10.0), 0.001)
        assertEquals(-20.0, AviationMath.shortestAngleDeltaDeg(10.0, 350.0), 0.001)
    }

    @Test
    fun formatting_handlesNullsWithoutFabricating() {
        assertEquals("—", AviationMath.formatAltitude(null, AltitudeUnit.FEET))
        assertEquals("—", AviationMath.formatSpeed(null, SpeedUnit.KNOTS))
        assertEquals("—", AviationMath.formatVerticalSpeed(null, AltitudeUnit.METERS))
        assertEquals("—", AviationMath.formatEta(null))
        assertTrue(AviationMath.formatDistance(10.0, DistanceUnit.MILES).contains("mi"))
    }
}
