package com.skyabove.tv

import com.skyabove.tv.data.provider.AircraftClassifier
import com.skyabove.tv.data.provider.ReadsbJsonParser
import com.skyabove.tv.domain.model.AircraftCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadsbJsonParserAndClassifierTest {

    @Test
    fun parsesAdsbFiPayloadAccurately() {
        val sample = """
            {
              "ac": [
                {
                  "hex": "a1ff90",
                  "flight": "RPA5752 ",
                  "r": "N228JQ",
                  "t": "E75L",
                  "desc": "EMBRAER ERJ-170-200 (long wing)",
                  "ownOp": "DELTA AIR LINES INC",
                  "alt_baro": 5575,
                  "alt_geom": 5400,
                  "gs": 211.7,
                  "track": 35.19,
                  "baro_rate": -384,
                  "category": "A3",
                  "lat": 40.605469,
                  "lon": -74.032184,
                  "seen_pos": 0.4
                },
                {
                  "hex": "ae1234",
                  "flight": "RCH841",
                  "t": "C17",
                  "dbFlags": 1,
                  "alt_baro": "ground",
                  "lat": 40.64,
                  "lon": -73.78
                }
              ]
            }
        """.trimIndent()

        val parsed = ReadsbJsonParser.parse(sample, "adsb_fi", 1_700_000_000_000L)
        assertEquals(2, parsed.size)

        val first = parsed[0]
        assertEquals("a1ff90", first.icao24)
        assertEquals("RPA5752", first.callsign)
        assertEquals("N228JQ", first.registration)
        assertEquals(5575.0, first.barometricAltitudeFt!!, 0.01)
        assertEquals(AircraftCategory.COMMERCIAL, AircraftClassifier.classify(first))

        val second = parsed[1]
        assertTrue(second.onGround)
        assertEquals(0.0, second.barometricAltitudeFt!!, 0.01)
        assertNull(second.groundSpeedKt)
        assertEquals(AircraftCategory.MILITARY, AircraftClassifier.classify(second))
    }

    @Test(expected = IllegalStateException::class)
    fun throwsOnProviderErrorJson() {
        val errJson = """{"error": "Please visit https://airplanes.live/api-plans"}"""
        ReadsbJsonParser.parse(errJson, "airplanes_live")
    }
}
