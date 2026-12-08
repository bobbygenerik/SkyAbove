package com.skyabove.tv.data.terrain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import com.skyabove.tv.domain.math.AviationMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * Real-world Digital Elevation Model (DEM) heightmap centered on the user's home location,
 * plus a 360-degree angular horizon skyline profile for Virtual Sky.
 */
class TerrainHeightmap(
    val homeLat: Double,
    val homeLon: Double,
    val radiusNm: Double,
    val gridSize: Int,
    val elevationsMeters: FloatArray, // (gridSize + 1) * (gridSize + 1), row-major z in [0..gridSize], x in [0..gridSize]
    val minElevationM: Float,
    val maxElevationM: Float,
    val homeElevationM: Float,
    val horizonProfileDeg: FloatArray, // 180 samples (every 2 degrees from 0..358 deg azimuth)
    val terrainTexture: Bitmap? = null,
    val sourceLabel: String = "USGS 3DEP / Terrarium"
) {
    /**
     * Bilinearly samples real elevation in meters at 3D world coordinates (wx, wz) in [-worldExtent, +worldExtent].
     */
    fun sampleElevationMeters(wx: Float, wz: Float, worldExtent: Float): Float {
        val u = ((wx / worldExtent) * 0.5f + 0.5f).coerceIn(0f, 1f) * gridSize
        val v = ((wz / worldExtent) * 0.5f + 0.5f).coerceIn(0f, 1f) * gridSize
        val ix0 = floor(u).toInt().coerceIn(0, gridSize - 1)
        val iz0 = floor(v).toInt().coerceIn(0, gridSize - 1)
        val fx = (u - ix0).coerceIn(0f, 1f)
        val fz = (v - iz0).coerceIn(0f, 1f)

        val stride = gridSize + 1
        val h00 = elevationsMeters[iz0 * stride + ix0]
        val h10 = elevationsMeters[iz0 * stride + ix0 + 1]
        val h01 = elevationsMeters[(iz0 + 1) * stride + ix0]
        val h11 = elevationsMeters[(iz0 + 1) * stride + ix0 + 1]

        val top = h00 + (h10 - h00) * fx
        val bot = h01 + (h11 - h01) * fx
        return top + (bot - top) * fz
    }

    /**
     * Maps real elevation in meters to 3D scene vertical world units with tasteful topographic relief
     * so rolling hills, river valleys, coastlines, and mountains all read clearly below aircraft.
     */
    fun sampleWorldHeight(wx: Float, wz: Float, worldExtent: Float): Float {
        val elevM = sampleElevationMeters(wx, wz, worldExtent)
        if (elevM <= 0.5f) return 0f // Sea level / water surface
        val span = (maxElevationM - minElevationM).coerceAtLeast(120f)
        // Adaptive relief scale: gentle hills get subtle boost, large mountains stay well below aircraft
        val reliefCeiling = when {
            span < 350f -> 2.8f
            span < 1000f -> 4.2f
            else -> 6.0f
        }
        val normalized = ((elevM - minElevationM.coerceAtLeast(0f)) / span).coerceIn(0f, 1f)
        return 0.12f + normalized * reliefCeiling
    }
}

/**
 * Fetches and caches real-world elevation tiles from AWS Open Data Terrain Tiles (Terrarium PNG),
 * which combines USGS 3DEP (United States) with SRTM/GMTED/ETOPO globally.
 * Completely free, public domain / open data, no API key required.
 */
class TerrainElevationService(
    private val context: Context,
    private val client: OkHttpClient
) {
    private val cacheDir: File by lazy {
        File(context.cacheDir, "terrain_terrarium").apply { mkdirs() }
    }

    private val mapTexCacheDir: File by lazy {
        File(context.cacheDir, "terrain_maptex").apply { mkdirs() }
    }

    suspend fun fetchTerrainHeightmap(
        homeLat: Double,
        homeLon: Double,
        radiusNm: Double,
        gridSize: Int = 64
    ): Result<TerrainHeightmap> = withContext(Dispatchers.IO) {
        runCatching {
            val zoom = when {
                radiusNm <= 18.0 -> 10
                radiusNm <= 65.0 -> 9
                else -> 8
            }

            val extentNm = radiusNm.coerceIn(10.0, 140.0)
            val latDelta = extentNm / 60.0
            val lonDelta = extentNm / (60.0 * cos(Math.toRadians(homeLat)).coerceAtLeast(0.15))

            val minLat = (homeLat - latDelta).coerceIn(-82.0, 82.0)
            val maxLat = (homeLat + latDelta).coerceIn(-82.0, 82.0)
            val minLon = (homeLon - lonDelta).coerceIn(-179.9, 179.9)
            val maxLon = (homeLon + lonDelta).coerceIn(-179.9, 179.9)

            val (minTx, minTy) = latLonToTile(maxLat, minLon, zoom)
            val (maxTx, maxTy) = latLonToTile(minLat, maxLon, zoom)

            val tileCoords = mutableListOf<Pair<Int, Int>>()
            val nTiles = 1 shl zoom
            for (ty in minTy..maxTy) {
                if (ty < 0 || ty >= nTiles) continue
                for (tx in minTx..maxTx) {
                    val wrappedTx = ((tx % nTiles) + nTiles) % nTiles
                    tileCoords.add(wrappedTx to ty)
                }
            }

            // Cap tile count to keep memory & bandwidth light on streaming sticks
            val limitedCoords = tileCoords.take(25)
            val bitmaps: Map<Pair<Int, Int>, Bitmap> = coroutineScope {
                limitedCoords.map { (tx, ty) ->
                    async { (tx to ty) to loadOrDownloadTile(zoom, tx, ty) }
                }.awaitAll().mapNotNull { (coord, bmp) ->
                    if (bmp != null) coord to bmp else null
                }.toMap()
            }

            if (bitmaps.isEmpty()) {
                error("Unable to download terrain elevation tiles")
            }

            fun sampleLatLonMeters(lat: Double, lon: Double): Float {
                val (fx, fy) = latLonToExactTile(lat, lon, zoom)
                val tx = ((floor(fx).toInt() % nTiles) + nTiles) % nTiles
                val ty = floor(fy).toInt().coerceIn(0, nTiles - 1)
                val bmp = bitmaps[tx to ty] ?: return 0f
                val px = ((fx - floor(fx)) * bmp.width).toInt().coerceIn(0, bmp.width - 1)
                val py = ((fy - floor(fy)) * bmp.height).toInt().coerceIn(0, bmp.height - 1)
                val pixel = bmp.getPixel(px, py)
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                return ((r * 256.0 + g + b / 256.0) - 32768.0).toFloat()
            }

            val stride = gridSize + 1
            val elevations = FloatArray(stride * stride)
            var minElev = Float.MAX_VALUE
            var maxElev = -Float.MAX_VALUE

            // World +X = East, World -Z = North, World +Z = South
            for (iz in 0..gridSize) {
                val fracZ = (iz.toDouble() / gridSize) * 2.0 - 1.0 // -1 = North, +1 = South
                val lat = homeLat - fracZ * latDelta
                for (ix in 0..gridSize) {
                    val fracX = (ix.toDouble() / gridSize) * 2.0 - 1.0 // -1 = West, +1 = East
                    val lon = homeLon + fracX * lonDelta
                    val elev = sampleLatLonMeters(lat, lon)
                    elevations[iz * stride + ix] = elev
                    if (elev < minElev) minElev = elev
                    if (elev > maxElev) maxElev = elev
                }
            }

            val homeElev = sampleLatLonMeters(homeLat, homeLon)

            // Compute real 360-degree horizon skyline profile (every 2 degrees) for Virtual Sky
            val horizonProfile = FloatArray(180)
            val obsElevM = homeElev + 12.0 // observer slightly above bare-earth ground
            val scanStepsKm = doubleArrayOf(1.5, 3.0, 5.5, 9.0, 14.0, 20.0, 28.0, 38.0)
            for (i in 0 until 180) {
                val azDeg = i * 2.0
                val azRad = Math.toRadians(azDeg)
                var maxAngleDeg = 0.0
                for (distKm in scanStepsKm) {
                    val distNm = distKm / AviationMath.KM_PER_NM
                    if (distNm > extentNm * 0.95) break
                    val dLat = (distNm * cos(azRad)) / 60.0
                    val dLon = (distNm * sin(azRad)) / (60.0 * cos(Math.toRadians(homeLat)).coerceAtLeast(0.15))
                    val terrainM = sampleLatLonMeters(homeLat + dLat, homeLon + dLon)
                    val distM = distKm * 1000.0
                    val curvatureDropM = (distM * distM) / (2.0 * AviationMath.EARTH_RADIUS_METERS)
                    val relHeightM = (terrainM - obsElevM) - curvatureDropM
                    val angleDeg = Math.toDegrees(atan2(relHeightM, distM))
                    if (angleDeg > maxAngleDeg) maxAngleDeg = angleDeg
                }
                horizonProfile[i] = maxAngleDeg.toFloat().coerceIn(0f, 35f)
            }

            // Release decoded DEM bitmaps promptly
            bitmaps.values.forEach { it.recycle() }

            // Fetch & stitch aligned dark-aviation map texture (CartoDB Dark Matter) for the 3D terrain mesh
            val mapTexture = buildAlignedMapTexture(
                minLat = minLat,
                maxLat = maxLat,
                minLon = minLon,
                maxLon = maxLon,
                zoom = zoom,
                tileCoords = limitedCoords
            )

            TerrainHeightmap(
                homeLat = homeLat,
                homeLon = homeLon,
                radiusNm = extentNm,
                gridSize = gridSize,
                elevationsMeters = elevations,
                minElevationM = minElev,
                maxElevationM = maxElev,
                homeElevationM = homeElev,
                horizonProfileDeg = horizonProfile,
                terrainTexture = mapTexture
            )
        }
    }

    private suspend fun buildAlignedMapTexture(
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        zoom: Int,
        tileCoords: List<Pair<Int, Int>>
    ): Bitmap? = runCatching {
        val texTiles: Map<Pair<Int, Int>, Bitmap> = coroutineScope {
            tileCoords.map { (tx, ty) ->
                async { (tx to ty) to loadOrDownloadMapTile(zoom, tx, ty) }
            }.awaitAll().mapNotNull { (coord, bmp) ->
                if (bmp != null) coord to bmp else null
            }.toMap()
        }
        if (texTiles.isEmpty()) return@runCatching null

        val (minFx, minFy) = latLonToExactTile(maxLat, minLon, zoom)
        val (maxFx, maxFy) = latLonToExactTile(minLat, maxLon, zoom)
        val spanX = (maxFx - minFx).coerceAtLeast(0.01)
        val spanY = (maxFy - minFy).coerceAtLeast(0.01)

        val texSize = 1024
        val stitched = Bitmap.createBitmap(texSize, texSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(stitched)
        canvas.drawColor(0xFF061020.toInt())

        for ((coord, bmp) in texTiles) {
            val (tx, ty) = coord
            val left = ((tx - minFx) / spanX * texSize).toFloat()
            val top = ((ty - minFy) / spanY * texSize).toFloat()
            val right = ((tx + 1 - minFx) / spanX * texSize).toFloat()
            val bottom = ((ty + 1 - minFy) / spanY * texSize).toFloat()
            canvas.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), RectF(left, top, right, bottom), null)
            bmp.recycle()
        }
        stitched
    }.getOrNull()

    private fun loadOrDownloadMapTile(zoom: Int, x: Int, y: Int): Bitmap? {
        val file = File(mapTexCacheDir, "esri_sat_${zoom}_${y}_${x}.jpg")
        if (file.exists() && file.length() > 100L) {
            BitmapFactory.decodeFile(file.absolutePath)?.let { return it }
        }
        // Esri World Imagery uses {z}/{y}/{x} ordering; verified clean & keyless
        val url = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$zoom/$y/$x"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "SkyAbove-AndroidTV/1.0")
            .build()
        return runCatching {
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val bytes = response.body?.bytes() ?: return@use null
                file.writeBytes(bytes)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        }.getOrNull()
    }

    private fun loadOrDownloadTile(zoom: Int, x: Int, y: Int): Bitmap? {
        val file = File(cacheDir, "${zoom}_${x}_${y}.png")
        if (file.exists() && file.length() > 100L) {
            BitmapFactory.decodeFile(file.absolutePath)?.let { return it }
        }
        val url = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/$zoom/$x/$y.png"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "SkyAbove-AndroidTV/1.0")
            .build()
        return runCatching {
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val bytes = response.body?.bytes() ?: return@use null
                file.writeBytes(bytes)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        }.getOrNull()
    }

    private fun latLonToTile(lat: Double, lon: Double, zoom: Int): Pair<Int, Int> {
        val (fx, fy) = latLonToExactTile(lat, lon, zoom)
        return floor(fx).toInt() to floor(fy).toInt()
    }

    private fun latLonToExactTile(lat: Double, lon: Double, zoom: Int): Pair<Double, Double> {
        val n = 2.0.pow(zoom)
        val latRad = Math.toRadians(lat)
        val x = (lon + 180.0) / 360.0 * n
        val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
        return x to y
    }
}
