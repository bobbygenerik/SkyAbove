package com.skyabove.tv.data.provider

import com.skyabove.tv.domain.model.RawAircraftObservation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Shared parser for readsb / tar1090 / dump1090 / adsb.fi / adsb.lol / airplanes.live
 * JSON payloads (`ac` or `aircraft` array).
 */
object ReadsbJsonParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(body: String, providerId: String, nowMs: Long = System.currentTimeMillis()): List<RawAircraftObservation> {
        val root = json.parseToJsonElement(body).jsonObject
        val errorMsg = root["error"]?.jsonPrimitive?.content
        if (!errorMsg.isNullOrBlank()) {
            throw IllegalStateException("Provider $providerId error: $errorMsg")
        }

        val array: JsonArray = root["ac"]?.jsonArray
            ?: root["aircraft"]?.jsonArray
            ?: return emptyList()

        val result = ArrayList<RawAircraftObservation>(array.size)
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val hex = obj.stringOrNull("hex")?.lowercase() ?: continue
            val lat = obj.doubleOrNull("lat") ?: continue
            val lon = obj.doubleOrNull("lon") ?: continue
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue

            val altBaroPrim = obj["alt_baro"] as? JsonPrimitive
            val isOnGround = altBaroPrim?.isString == true &&
                altBaroPrim.content.equals("ground", ignoreCase = true)
            val baroAlt = if (isOnGround) 0.0 else altBaroPrim?.doubleOrNull
            val geomAlt = obj.doubleOrNull("alt_geom")
            val vRate = obj.doubleOrNull("baro_rate") ?: obj.doubleOrNull("geom_rate")

            result.add(
                RawAircraftObservation(
                    icao24 = hex,
                    callsign = obj.stringOrNull("flight")?.trim()?.takeIf { it.isNotEmpty() },
                    registration = obj.stringOrNull("r")?.trim()?.takeIf { it.isNotEmpty() },
                    aircraftTypeCode = obj.stringOrNull("t")?.trim()?.takeIf { it.isNotEmpty() },
                    aircraftModel = obj.stringOrNull("desc")?.trim()?.takeIf { it.isNotEmpty() },
                    operatorName = obj.stringOrNull("ownOp")?.trim()?.takeIf { it.isNotEmpty() },
                    latitude = lat,
                    longitude = lon,
                    barometricAltitudeFt = baroAlt,
                    geometricAltitudeFt = geomAlt,
                    groundSpeedKt = obj.doubleOrNull("gs"),
                    verticalSpeedFpm = vRate,
                    headingDeg = obj.doubleOrNull("track") ?: obj.doubleOrNull("true_heading"),
                    squawk = obj.stringOrNull("squawk")?.trim()?.takeIf { it.isNotEmpty() },
                    onGround = isOnGround,
                    emitterCategory = obj.stringOrNull("category"),
                    dbFlags = obj.intOrNull("dbFlags") ?: 0,
                    seenPosSeconds = obj.doubleOrNull("seen_pos") ?: obj.doubleOrNull("seen") ?: 0.0,
                    observedAtEpochMs = nowMs,
                    providerId = providerId
                )
            )
        }
        return result
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.doubleOrNull(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.intOrNull(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull
}
