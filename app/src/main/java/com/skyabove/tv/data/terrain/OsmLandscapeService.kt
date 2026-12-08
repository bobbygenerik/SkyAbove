package com.skyabove.tv.data.terrain

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

data class GeoPoint(val lat: Double, val lon: Double)

data class OsmBuilding(
    val footprint: List<GeoPoint>,
    val heightMeters: Float,
    val isLandmark: Boolean
)

data class OsmPolyline(
    val points: List<GeoPoint>,
    val isMajor: Boolean
)

data class OsmLandscapeData(
    val homeLat: Double,
    val homeLon: Double,
    val buildings: List<OsmBuilding>,
    val roads: List<OsmPolyline>,
    val waterways: List<OsmPolyline>
)

/**
 * Fetches and caches real 3D OpenStreetMap building footprints & heights from the fast,
 * keyless OSMBuildings GeoJSON tile CDN (z=15 tiles), so buildings load in < 1 second
 * without public Overpass API 502/504 timeouts.
 */
class OsmLandscapeService(
    private val context: Context,
    private val client: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val cacheDir: File by lazy {
        File(context.cacheDir, "osm_buildings_z15").apply { mkdirs() }
    }

    suspend fun fetchLandscape(
        homeLat: Double,
        homeLon: Double
    ): Result<OsmLandscapeData> = withContext(Dispatchers.IO) {
        runCatching {
            val zoom = 15
            val (centerX, centerY) = latLonToTile(homeLat, homeLon, zoom)
            val nTiles = 1 shl zoom

            // 5x5 grid of z=15 tiles (~4.5 km x 4.5 km around home) fetched in parallel
            val coords = ArrayList<Pair<Int, Int>>(25)
            for (dy in -2..2) {
                val ty = centerY + dy
                if (ty < 0 || ty >= nTiles) continue
                for (dx in -2..2) {
                    val tx = ((centerX + dx) % nTiles + nTiles) % nTiles
                    coords.add(tx to ty)
                }
            }

            val tileBodies = coroutineScope {
                coords.map { (tx, ty) ->
                    async { loadOrFetchBuildingTile(zoom, tx, ty) }
                }.awaitAll().filterNotNull()
            }

            val buildings = ArrayList<OsmBuilding>(900)
            for (body in tileBodies) {
                parseGeoJsonBuildings(body, buildings)
                if (buildings.size >= 1100) break
            }

            OsmLandscapeData(
                homeLat = homeLat,
                homeLon = homeLon,
                buildings = buildings,
                roads = emptyList(),
                waterways = emptyList()
            )
        }
    }

    private fun loadOrFetchBuildingTile(zoom: Int, x: Int, y: Int): String? {
        val file = File(cacheDir, "${zoom}_${x}_${y}.json")
        if (file.exists() && file.length() > 10L) {
            return file.readText()
        }
        val url = "https://data.osmbuildings.org/0.2/59fcc2e8/tile/$zoom/$x/$y.json"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "SkyAbove-AndroidTV/1.0")
            .header("Accept", "application/json")
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val text = resp.body?.string() ?: return@use null
                if (!text.trimStart().startsWith("{")) return@use null
                file.writeText(text)
                text
            }
        }.getOrNull()
    }

    private fun parseGeoJsonBuildings(body: String, out: MutableList<OsmBuilding>) {
        runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            val features = root["features"] as? JsonArray ?: return
            for (featElem in features) {
                if (out.size >= 1100) break
                val feat = featElem as? JsonObject ?: continue
                val props = feat["properties"] as? JsonObject
                val geom = feat["geometry"] as? JsonObject ?: continue
                val type = (geom["type"] as? JsonPrimitive)?.content ?: continue
                if (type != "Polygon") continue

                val rings = geom["coordinates"] as? JsonArray ?: continue
                val outerRing = rings.firstOrNull() as? JsonArray ?: continue
                if (outerRing.size < 3) continue

                val pts = ArrayList<GeoPoint>(outerRing.size)
                for (ptElem in outerRing) {
                    val pair = ptElem as? JsonArray ?: continue
                    if (pair.size < 2) continue
                    val lon = (pair[0] as? JsonPrimitive)?.doubleOrNull ?: continue
                    val lat = (pair[1] as? JsonPrimitive)?.doubleOrNull ?: continue
                    pts.add(GeoPoint(lat, lon))
                }
                if (pts.size < 3) continue

                val heightM = (props?.get("height") as? JsonPrimitive)?.doubleOrNull?.toFloat()
                    ?: ((props?.get("levels") as? JsonPrimitive)?.doubleOrNull?.toFloat()?.times(3.6f))
                    ?: 8.0f
                val clampedH = heightM.coerceIn(4f, 380f)
                out.add(
                    OsmBuilding(
                        footprint = pts,
                        heightMeters = clampedH,
                        isLandmark = clampedH >= 18f
                    )
                )
            }
        }
    }

    private fun latLonToTile(lat: Double, lon: Double, zoom: Int): Pair<Int, Int> {
        val n = 2.0.pow(zoom)
        val latRad = Math.toRadians(lat)
        val x = floor((lon + 180.0) / 360.0 * n).toInt()
        val y = floor((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt()
        return x to y
    }
}
