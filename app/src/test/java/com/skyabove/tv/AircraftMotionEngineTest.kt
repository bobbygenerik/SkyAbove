package com.skyabove.tv

import com.skyabove.tv.domain.engine.AircraftMotionEngine
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.domain.model.DataQuality
import com.skyabove.tv.domain.model.HomeLocation
import com.skyabove.tv.domain.model.RawAircraftObservation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AircraftMotionEngineTest {

    @Test
    fun interpolatesPredictsAndMarksStaleGracefully() {
        val engine = AircraftMotionEngine()
        val settings = AppSettings(
            homeLocation = HomeLocation(40.0, -74.0, "Test"),
            trackingRadiusMiles = 60
        )
        val t0 = 1_000_000L

        engine.ingestObservations(
            listOf(
                RawAircraftObservation(
                    icao24 = "abc123",
                    callsign = "DAL101",
                    latitude = 40.05,
                    longitude = -74.0,
                    barometricAltitudeFt = 20000.0,
                    groundSpeedKt = 420.0,
                    verticalSpeedFpm = 600.0,
                    headingDeg = 0.0,
                    observedAtEpochMs = t0,
                    providerId = "adsb_fi"
                )
            ),
            nowMs = t0
        )

        val live = engine.step(settings, t0 + 1_000L)
        assertEquals(1, live.size)
        assertEquals(DataQuality.LIVE, live.first().dataQuality)
        assertTrue(live.first().latitude > 40.05)

        // Advance 18s without new observation -> ESTIMATED
        val est = engine.step(settings, t0 + 18_000L)
        assertEquals(1, est.size)
        assertEquals(DataQuality.ESTIMATED, est.first().dataQuality)

        // Advance 40s without new observation -> STALE
        val stale = engine.step(settings, t0 + 40_000L)
        assertEquals(1, stale.size)
        assertEquals(DataQuality.STALE, stale.first().dataQuality)

        // Advance 100s without new observation -> expired & removed
        val expired = engine.step(settings, t0 + 100_000L)
        assertTrue(expired.isEmpty())
    }
}
