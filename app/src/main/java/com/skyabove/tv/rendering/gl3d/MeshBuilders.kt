package com.skyabove.tv.rendering.gl3d

import com.skyabove.tv.data.terrain.OsmLandscapeData
import com.skyabove.tv.data.terrain.TerrainHeightmap
import com.skyabove.tv.domain.math.AviationMath
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Interleaved vertex buffer: [x, y, z, nx, ny, nz, r, g, b] (9 floats per vertex).
 */
data class LitMesh(
    val buffer: FloatBuffer,
    val vertexCount: Int
)

/**
 * Interleaved textured terrain buffer: [x, y, z, nx, ny, nz, u, v] (8 floats per vertex).
 */
data class TexturedTerrainMesh(
    val buffer: FloatBuffer,
    val vertexCount: Int
)

/**
 * Interleaved unlit line/glow buffer: [x, y, z, r, g, b, a] (7 floats per vertex).
 */
data class ColorMesh(
    val buffer: FloatBuffer,
    val vertexCount: Int
)

object MeshBuilders {

    fun allocateFloatBuffer(floats: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(floats.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(floats)
                position(0)
            }

    /**
     * Queries real USGS/Terrarium elevation if available, otherwise falls back to
     * deterministic procedural elevation while tiles load or offline.
     */
    fun terrainHeight(
        x: Float,
        z: Float,
        seedLat: Double,
        seedLon: Double,
        heightmap: TerrainHeightmap? = null,
        extent: Float = 48f
    ): Float {
        if (heightmap != null) {
            return heightmap.sampleWorldHeight(x, z, extent)
        }
        val dist = sqrt(x * x + z * z)
        val centerMask = ((dist - 3.5f) / 10f).coerceIn(0f, 1f)
        val p1 = (seedLat * 0.37).toFloat()
        val p2 = (seedLon * 0.29).toFloat()
        val h1 = sin(x * 0.085f + p1) * cos(z * 0.075f + p2) * 1.45f
        val h2 = sin((x * 0.19f - z * 0.14f) + p2 * 2f) * 0.55f
        val h3 = cos((x * 0.31f + z * 0.27f) - p1) * 0.22f
        val raw = (h1 + h2 + h3 + 0.6f).coerceAtLeast(0f)
        return raw * centerMask
    }

    /**
     * Builds the smooth 3D topographic terrain mesh with UV coordinates aligned 1:1 to the
     * CartoDB Dark Matter map texture and USGS 3DEP elevation heightmap.
     */
    fun buildTexturedTerrainMesh(
        gridSize: Int,
        extent: Float,
        seedLat: Double,
        seedLon: Double,
        heightmap: TerrainHeightmap? = null
    ): TexturedTerrainMesh {
        val step = (extent * 2f) / gridSize
        val heights = Array(gridSize + 1) { FloatArray(gridSize + 1) }
        for (iz in 0..gridSize) {
            val z = -extent + iz * step
            for (ix in 0..gridSize) {
                val x = -extent + ix * step
                heights[iz][ix] = terrainHeight(x, z, seedLat, seedLon, heightmap, extent)
            }
        }

        val triCount = gridSize * gridSize * 2
        val data = FloatArray(triCount * 3 * 8)
        var ptr = 0

        fun emitVertex(ix: Int, iz: Int) {
            val x = -extent + ix * step
            val z = -extent + iz * step
            val y = heights[iz][ix]

            val hL = heights[iz][(ix - 1).coerceAtLeast(0)]
            val hR = heights[iz][(ix + 1).coerceAtMost(gridSize)]
            val hD = heights[(iz - 1).coerceAtLeast(0)][ix]
            val hU = heights[(iz + 1).coerceAtMost(gridSize)][ix]

            var nx = hL - hR
            var ny = 2f * step
            var nz = hD - hU
            val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
            nx /= len; ny /= len; nz /= len

            val u = ix.toFloat() / gridSize
            val v = iz.toFloat() / gridSize

            data[ptr++] = x; data[ptr++] = y; data[ptr++] = z
            data[ptr++] = nx; data[ptr++] = ny; data[ptr++] = nz
            data[ptr++] = u; data[ptr++] = v
        }

        for (iz in 0 until gridSize) {
            for (ix in 0 until gridSize) {
                emitVertex(ix, iz)
                emitVertex(ix, iz + 1)
                emitVertex(ix + 1, iz)

                emitVertex(ix + 1, iz)
                emitVertex(ix, iz + 1)
                emitVertex(ix + 1, iz + 1)
            }
        }

        return TexturedTerrainMesh(allocateFloatBuffer(data), triCount * 3)
    }

    /**
     * Builds concentric glowing range rings and cardinal radar axes draped accurately over terrain.
     */
    fun buildTerrainRingsMesh(
        extent: Float,
        ringCount: Int,
        seedLat: Double,
        seedLon: Double,
        heightmap: TerrainHeightmap? = null
    ): ColorMesh {
        val segsPerRing = 96
        val list = ArrayList<Float>(ringCount * segsPerRing * 2 * 7 + 4 * 60 * 7)

        fun pushPt(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, a: Float) {
            list.add(x); list.add(y); list.add(z)
            list.add(r); list.add(g); list.add(b); list.add(a)
        }

        for (ring in 1..ringCount) {
            val radius = (extent * 0.92f) * (ring.toFloat() / ringCount)
            val alpha = if (ring == ringCount) 0.42f else 0.22f
            for (s in 0 until segsPerRing) {
                val a0 = (s.toFloat() / segsPerRing) * (2f * PI.toFloat())
                val a1 = ((s + 1).toFloat() / segsPerRing) * (2f * PI.toFloat())
                val x0 = cos(a0) * radius; val z0 = sin(a0) * radius
                val x1 = cos(a1) * radius; val z1 = sin(a1) * radius
                val y0 = terrainHeight(x0, z0, seedLat, seedLon, heightmap, extent) + 0.09f
                val y1 = terrainHeight(x1, z1, seedLat, seedLon, heightmap, extent) + 0.09f
                pushPt(x0, y0, z0, 0.22f, 0.74f, 0.97f, alpha)
                pushPt(x1, y1, z1, 0.22f, 0.74f, 0.97f, alpha)
            }
        }

        // Cardinal N/S/E/W lines
        val axisSteps = 48
        val maxR = extent * 0.92f
        val dirs = arrayOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)
        for ((dx, dz) in dirs) {
            for (i in 0 until axisSteps) {
                val r0 = maxR * (i.toFloat() / axisSteps)
                val r1 = maxR * ((i + 1).toFloat() / axisSteps)
                val x0 = dx * r0; val z0 = dz * r0
                val x1 = dx * r1; val z1 = dz * r1
                val y0 = terrainHeight(x0, z0, seedLat, seedLon, heightmap, extent) + 0.08f
                val y1 = terrainHeight(x1, z1, seedLat, seedLon, heightmap, extent) + 0.08f
                val isNorth = (dx == 0f && dz == -1f)
                val cr = if (isNorth) 0.96f else 0.22f
                val cg = if (isNorth) 0.62f else 0.74f
                val cb = if (isNorth) 0.04f else 0.97f
                pushPt(x0, y0, z0, cr, cg, cb, if (isNorth) 0.45f else 0.16f)
                pushPt(x1, y1, z1, cr, cg, cb, if (isNorth) 0.45f else 0.16f)
            }
        }

        return ColorMesh(allocateFloatBuffer(list.toFloatArray()), list.size / 7)
    }

    /**
     * Smoothly lofted realistic twin-engine swept-wing airliner mesh (pointing toward -Z = North):
     * 12-sided curved cylindrical fuselage, tapered nose radome, dark cockpit glass band,
     * tapered tailcone, swept dihedral wings with sharklet winglets, cylindrical underwing
     * turbofan nacelles, and swept empennage.
     */
    fun buildJetAircraftMesh(): LitMesh {
        val verts = ArrayList<Float>(5400)

        // 1. Lofted cylindrical fuselage along Z (-1.45 nose tip -> +1.35 tail tip)
        // Profile: (z, radiusX, radiusY, yOffset, r, g, b)
        data class Ring(val z: Float, val rx: Float, val ry: Float, val cy: Float, val r: Float, val g: Float, val b: Float)
        val fuselage = listOf(
            Ring(-1.46f, 0.008f, 0.008f, -0.02f, 0.90f, 0.94f, 0.98f), // nose tip
            Ring(-1.34f, 0.075f, 0.068f, -0.01f, 0.94f, 0.97f, 1.00f), // radome
            Ring(-1.14f, 0.125f, 0.118f, 0.005f, 0.22f, 0.30f, 0.42f), // cockpit windshield band
            Ring(-0.96f, 0.145f, 0.142f, 0.010f, 0.95f, 0.97f, 1.00f), // forward cabin
            Ring(-0.20f, 0.150f, 0.148f, 0.010f, 0.96f, 0.98f, 1.00f), // mid cabin
            Ring( 0.58f, 0.144f, 0.142f, 0.012f, 0.94f, 0.96f, 0.99f), // aft cabin
            Ring( 0.98f, 0.095f, 0.096f, 0.032f, 0.88f, 0.92f, 0.96f), // aft taper
            Ring( 1.34f, 0.014f, 0.018f, 0.055f, 0.80f, 0.86f, 0.92f)  // APU tail cone
        )
        addLoftedTube(verts, fuselage.map { floatArrayOf(it.z, it.rx, it.ry, it.cy, it.r, it.g, it.b) }, radialSegs = 12)

        // 2. Swept main wings with subtle dihedral & sharklet winglets (left & right)
        addSweptAirfoilWing(
            verts, side = -1f,
            rootZLead = -0.34f, rootZTrail = 0.24f, rootY = -0.02f, rootThick = 0.042f,
            tipX = -1.32f, tipZLead = 0.34f, tipZTrail = 0.52f, tipY = 0.09f, tipThick = 0.014f,
            r = 0.86f, g = 0.91f, b = 0.97f
        )
        addSweptAirfoilWing(
            verts, side = 1f,
            rootZLead = -0.34f, rootZTrail = 0.24f, rootY = -0.02f, rootThick = 0.042f,
            tipX = 1.32f, tipZLead = 0.34f, tipZTrail = 0.52f, tipY = 0.09f, tipThick = 0.014f,
            r = 0.86f, g = 0.91f, b = 0.97f
        )
        // Upward sharklet winglets
        addFin(verts, -1.32f, 0.09f, 0.34f, 0.52f, -1.38f, 0.24f, 0.44f, 0.54f, 0.32f, 0.78f, 0.98f)
        addFin(verts,  1.32f, 0.09f, 0.34f, 0.52f,  1.38f, 0.24f, 0.44f, 0.54f, 0.32f, 0.78f, 0.98f)

        // 3. Swept horizontal tailplanes
        addSweptAirfoilWing(
            verts, side = -1f,
            rootZLead = 0.86f, rootZTrail = 1.18f, rootY = 0.04f, rootThick = 0.022f,
            tipX = -0.52f, tipZLead = 1.12f, tipZTrail = 1.26f, tipY = 0.08f, tipThick = 0.010f,
            r = 0.82f, g = 0.88f, b = 0.95f
        )
        addSweptAirfoilWing(
            verts, side = 1f,
            rootZLead = 0.86f, rootZTrail = 1.18f, rootY = 0.04f, rootThick = 0.022f,
            tipX = 0.52f, tipZLead = 1.12f, tipZTrail = 1.26f, tipY = 0.08f, tipThick = 0.010f,
            r = 0.82f, g = 0.88f, b = 0.95f
        )

        // 4. Swept vertical tail fin (double-sided tapered airfoil)
        addFin(verts, 0f, 0.09f, 0.68f, 1.22f, 0f, 0.58f, 1.06f, 1.28f, 0.34f, 0.78f, 0.98f)

        // 5. Smooth cylindrical underwing turbofan nacelles (left & right)
        for (side in floatArrayOf(-1f, 1f)) {
            val ex = side * 0.46f
            val ey = -0.075f
            val engineRings = listOf(
                floatArrayOf(-0.28f, 0.052f, 0.052f, ey, 0.25f, 0.30f, 0.38f), // intake lip
                floatArrayOf(-0.24f, 0.068f, 0.068f, ey, 0.78f, 0.84f, 0.92f),
                floatArrayOf( 0.02f, 0.064f, 0.064f, ey, 0.74f, 0.80f, 0.88f),
                floatArrayOf( 0.16f, 0.040f, 0.040f, ey, 0.42f, 0.48f, 0.56f)  // exhaust nozzle
            )
            addLoftedTube(verts, engineRings, radialSegs = 8, offsetX = ex)
        }

        return LitMesh(allocateFloatBuffer(verts.toFloatArray()), verts.size / 9)
    }

    /**
     * Sleek helicopter mesh (teardrop cabin, tapered tail boom, main rotor disc & tail rotor).
     */
    fun buildHelicopterMesh(): LitMesh {
        val verts = ArrayList<Float>(1800)
        val cabin = listOf(
            floatArrayOf(-0.62f, 0.02f, 0.02f, -0.02f, 0.35f, 0.88f, 0.70f),
            floatArrayOf(-0.44f, 0.14f, 0.12f,  0.01f, 0.22f, 0.34f, 0.46f),
            floatArrayOf(-0.08f, 0.17f, 0.15f,  0.02f, 0.86f, 0.94f, 0.98f),
            floatArrayOf( 0.24f, 0.11f, 0.10f,  0.04f, 0.82f, 0.90f, 0.96f),
            floatArrayOf( 0.98f, 0.025f, 0.03f, 0.06f, 0.72f, 0.84f, 0.92f)
        )
        addLoftedTube(verts, cabin, radialSegs = 10)
        // Main rotor blades (X-cross)
        addWingQuad(verts, -0.95f, 0.22f, -0.04f, 0.95f, 0.22f, -0.04f, 0.95f, 0.22f, 0.04f, -0.95f, 0.22f, 0.04f, 0.82f, 0.96f, 0.92f)
        addWingQuad(verts, -0.04f, 0.22f, -0.95f, 0.04f, 0.22f, -0.95f, 0.04f, 0.22f, 0.95f, -0.04f, 0.22f, 0.95f, 0.82f, 0.96f, 0.92f)
        // Tail fin
        addFin(verts, 0f, 0.06f, 0.84f, 1.04f, 0f, 0.28f, 0.94f, 1.08f, 0.32f, 0.92f, 0.68f)
        return LitMesh(allocateFloatBuffer(verts.toFloatArray()), verts.size / 9)
    }

    /**
     * Smooth lofted tube with outward radial per-vertex normals for aerodynamic fuselages & engines.
     */
    private fun addLoftedTube(
        out: MutableList<Float>,
        rings: List<FloatArray>, // [z, rx, ry, cy, r, g, b]
        radialSegs: Int,
        offsetX: Float = 0f
    ) {
        fun pushV(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, r: Float, g: Float, b: Float) {
            out.add(x); out.add(y); out.add(z)
            out.add(nx); out.add(ny); out.add(nz)
            out.add(r); out.add(g); out.add(b)
        }
        for (k in 0 until rings.size - 1) {
            val a = rings[k]
            val b = rings[k + 1]
            for (i in 0 until radialSegs) {
                val t0 = (i.toFloat() / radialSegs) * (2f * PI.toFloat())
                val t1 = ((i + 1).toFloat() / radialSegs) * (2f * PI.toFloat())
                val c0 = cos(t0); val s0 = sin(t0)
                val c1 = cos(t1); val s1 = sin(t1)

                val ax0 = offsetX + c0 * a[1]; val ay0 = a[3] + s0 * a[2]; val az = a[0]
                val ax1 = offsetX + c1 * a[1]; val ay1 = a[3] + s1 * a[2]
                val bx0 = offsetX + c0 * b[1]; val by0 = b[3] + s0 * b[2]; val bz = b[0]
                val bx1 = offsetX + c1 * b[1]; val by1 = b[3] + s1 * b[2]

                pushV(ax0, ay0, az, c0, s0, 0f, a[4], a[5], a[6])
                pushV(bx0, by0, bz, c0, s0, 0f, b[4], b[5], b[6])
                pushV(bx1, by1, bz, c1, s1, 0f, b[4], b[5], b[6])

                pushV(ax0, ay0, az, c0, s0, 0f, a[4], a[5], a[6])
                pushV(bx1, by1, bz, c1, s1, 0f, b[4], b[5], b[6])
                pushV(ax1, ay1, az, c1, s1, 0f, a[4], a[5], a[6])
            }
        }
    }

    private fun addSweptAirfoilWing(
        out: MutableList<Float>,
        side: Float,
        rootZLead: Float, rootZTrail: Float, rootY: Float, rootThick: Float,
        tipX: Float, tipZLead: Float, tipZTrail: Float, tipY: Float, tipThick: Float,
        r: Float, g: Float, b: Float
    ) {
        val rx = side * 0.11f
        // Upper surface
        addTri(out, rx, rootY + rootThick, rootZLead, tipX, tipY + tipThick, tipZLead, tipX, tipY + tipThick, tipZTrail, r, g, b)
        addTri(out, rx, rootY + rootThick, rootZLead, tipX, tipY + tipThick, tipZTrail, rx, rootY + rootThick, rootZTrail, r, g, b)
        // Lower surface
        addTri(out, rx, rootY - rootThick * 0.5f, rootZLead, tipX, tipY - tipThick * 0.5f, tipZTrail, tipX, tipY - tipThick * 0.5f, tipZLead, r * 0.72f, g * 0.74f, b * 0.80f)
        addTri(out, rx, rootY - rootThick * 0.5f, rootZLead, rx, rootY - rootThick * 0.5f, rootZTrail, tipX, tipY - tipThick * 0.5f, tipZTrail, r * 0.72f, g * 0.74f, b * 0.80f)
        // Leading edge bevel
        addTri(out, rx, rootY + rootThick, rootZLead, rx, rootY - rootThick * 0.5f, rootZLead, tipX, tipY - tipThick * 0.5f, tipZLead, r * 0.92f, g * 0.94f, b * 0.98f)
        addTri(out, rx, rootY + rootThick, rootZLead, tipX, tipY - tipThick * 0.5f, tipZLead, tipX, tipY + tipThick, tipZLead, r * 0.92f, g * 0.94f, b * 0.98f)
    }

    private fun addFin(
        out: MutableList<Float>,
        baseX: Float, baseY: Float, baseZ0: Float, baseZ1: Float,
        tipX: Float, tipY: Float, tipZ0: Float, tipZ1: Float,
        r: Float, g: Float, b: Float
    ) {
        addTri(out, baseX, baseY, baseZ0, baseX, baseY, baseZ1, tipX, tipY, tipZ1, r, g, b)
        addTri(out, baseX, baseY, baseZ0, tipX, tipY, tipZ1, tipX, tipY, tipZ0, r, g, b)
        addTri(out, baseX, baseY, baseZ1, baseX, baseY, baseZ0, tipX, tipY, tipZ1, r * 0.88f, g * 0.90f, b * 0.94f)
        addTri(out, baseX, baseY, baseZ0, tipX, tipY, tipZ0, tipX, tipY, tipZ1, r * 0.88f, g * 0.90f, b * 0.94f)
    }

    /**
     * Low-LOD streamlined chevron mesh for distant aircraft (> 55% of tracking radius).
     */
    fun buildLowLodAircraftMesh(): LitMesh {
        val verts = ArrayList<Float>(120)
        addTri(verts, 0f, 0.05f, -0.95f, -0.85f, 0f, 0.55f, 0f, 0.12f, 0.25f, 0.92f, 0.96f, 1.0f)
        addTri(verts, 0f, 0.05f, -0.95f, 0f, 0.12f, 0.25f, 0.85f, 0f, 0.55f, 0.92f, 0.96f, 1.0f)
        addTri(verts, 0f, 0.05f, -0.95f, 0.85f, 0f, 0.55f, -0.85f, 0f, 0.55f, 0.75f, 0.84f, 0.95f)
        return LitMesh(allocateFloatBuffer(verts.toFloatArray()), verts.size / 9)
    }

    /**
     * Extrudes real OpenStreetMap building footprints into distinct, non-overlapping 3D
     * architectural structures seated on the real USGS terrain heightmap.
     */
    fun buildOsmBuildingsMesh(
        osm: OsmLandscapeData,
        homeLat: Double,
        homeLon: Double,
        trackingRadiusNm: Double,
        extent: Float,
        heightmap: TerrainHeightmap?
    ): LitMesh? {
        if (osm.buildings.isEmpty()) return null
        val worldScalePerNm = extent / trackingRadiusNm.toFloat().coerceAtLeast(5f)
        val verts = ArrayList<Float>(osm.buildings.size * 90)
        // Spatial grid prevents dense houses from merging into a single overlapping blob at wide zoom
        val occupiedCells = HashSet<Long>(512)
        val cellSize = 0.34f

        val sorted = osm.buildings.sortedByDescending { it.heightMeters }
        for (b in sorted) {
            val pts = b.footprint
            val n = if (pts.first() == pts.last() && pts.size > 3) pts.size - 1 else pts.size
            if (n < 3) continue

            var cx = 0f; var cz = 0f
            var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
            var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
            for (i in 0 until n) {
                val enu = AviationMath.toLocalEnu(homeLat, homeLon, pts[i].lat, pts[i].lon, 0.0)
                val wx = (enu.eastMeters / AviationMath.METERS_PER_NM).toFloat() * worldScalePerNm
                val wz = -(enu.northMeters / AviationMath.METERS_PER_NM).toFloat() * worldScalePerNm
                cx += wx; cz += wz
                if (wx < minX) minX = wx; if (wx > maxX) maxX = wx
                if (wz < minZ) minZ = wz; if (wz > maxZ) maxZ = wz
            }
            cx /= n; cz /= n
            if (cx < -extent * 0.94f || cx > extent * 0.94f || cz < -extent * 0.94f || cz > extent * 0.94f) continue

            val gx = kotlin.math.floor((cx / cellSize).toDouble()).toLong()
            val gz = kotlin.math.floor((cz / cellSize).toDouble()).toLong()
            val cellKey = (gx shl 32) xor (gz and 0xffffffffL)
            if (!occupiedCells.add(cellKey)) continue

            val baseY = terrainHeight(cx, cz, homeLat, homeLon, heightmap, extent) - 0.03f
            val h = (b.heightMeters * 0.036f).coerceIn(0.32f, 2.8f)
            val halfW = ((maxX - minX) * 0.5f).coerceIn(0.085f, 0.24f)
            val halfD = ((maxZ - minZ) * 0.5f).coerceIn(0.085f, 0.24f)

            // Refined dark steel-glass walls + subtle warm-slate/amber roofs
            val wallR = if (b.isLandmark) 0.22f else 0.14f
            val wallG = if (b.isLandmark) 0.28f else 0.21f
            val wallB = if (b.isLandmark) 0.38f else 0.31f

            val roofR = if (b.isLandmark) 0.82f else 0.44f
            val roofG = if (b.isLandmark) 0.66f else 0.54f
            val roofB = if (b.isLandmark) 0.34f else 0.66f

            addBox(verts, cx, baseY + h * 0.5f, cz, halfW, h * 0.5f, halfD, wallR, wallG, wallB)
            val topY = baseY + h + 0.008f
            addTri(verts, cx - halfW, topY, cz - halfD, cx - halfW, topY, cz + halfD, cx + halfW, topY, cz + halfD, roofR, roofG, roofB)
            addTri(verts, cx - halfW, topY, cz - halfD, cx + halfW, topY, cz + halfD, cx + halfW, topY, cz - halfD, roofR, roofG, roofB)
        }

        if (verts.isEmpty()) return null
        return LitMesh(allocateFloatBuffer(verts.toFloatArray()), verts.size / 9)
    }

    /**
     * Smooth horizontal cloud-deck quad for procedural GLSL fBM volumetric noise clouds
     * (zero geometric polygons or hard edges).
     */
    fun buildCloudDeckQuad(extent: Float): FloatBuffer {
        val e = extent * 1.15f
        return allocateFloatBuffer(
            floatArrayOf(
                -e, 0f, -e,
                 e, 0f, -e,
                -e, 0f,  e,
                 e, 0f, -e,
                 e, 0f,  e,
                -e, 0f,  e
            )
        )
    }

    /**
     * Home beacon spire at world origin (0, 0, 0).
     */
    fun buildHomeBeaconMesh(): ColorMesh {
        val list = ArrayList<Float>(200)
        fun pt(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, a: Float) {
            list.add(x); list.add(y); list.add(z)
            list.add(r); list.add(g); list.add(b); list.add(a)
        }
        // Vertical glowing amber beam
        pt(0f, 0f, 0f, 0.96f, 0.62f, 0.04f, 0.95f)
        pt(0f, 3.2f, 0f, 0.96f, 0.62f, 0.04f, 0.0f)
        // Small ring around home
        val segs = 32
        for (i in 0 until segs) {
            val a0 = (i.toFloat() / segs) * (2f * PI.toFloat())
            val a1 = ((i + 1).toFloat() / segs) * (2f * PI.toFloat())
            pt(cos(a0) * 1.1f, 0.12f, sin(a0) * 1.1f, 0.96f, 0.62f, 0.04f, 0.75f)
            pt(cos(a1) * 1.1f, 0.12f, sin(a1) * 1.1f, 0.96f, 0.62f, 0.04f, 0.75f)
        }
        return ColorMesh(allocateFloatBuffer(list.toFloatArray()), list.size / 7)
    }

    /**
     * Soft dark shadow disc projected on terrain underneath each aircraft.
     */
    fun buildShadowDiscMesh(): ColorMesh {
        val segs = 16
        val list = ArrayList<Float>(segs * 3 * 7)
        for (i in 0 until segs) {
            val a0 = (i.toFloat() / segs) * (2f * PI.toFloat())
            val a1 = ((i + 1).toFloat() / segs) * (2f * PI.toFloat())
            // Center
            list.add(0f); list.add(0f); list.add(0f)
            list.add(0.01f); list.add(0.02f); list.add(0.04f); list.add(0.45f)
            // Rim 0
            list.add(cos(a0)); list.add(0f); list.add(sin(a0))
            list.add(0.01f); list.add(0.02f); list.add(0.04f); list.add(0.0f)
            // Rim 1
            list.add(cos(a1)); list.add(0f); list.add(sin(a1))
            list.add(0.01f); list.add(0.02f); list.add(0.04f); list.add(0.0f)
        }
        return ColorMesh(allocateFloatBuffer(list.toFloatArray()), list.size / 7)
    }

    private fun addWingQuad(
        out: MutableList<Float>,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        r: Float, g: Float, b: Float
    ) {
        addTri(out, x0, y0, z0, x1, y1, z1, x2, y2, z2, r, g, b)
        addTri(out, x0, y0, z0, x2, y2, z2, x3, y3, z3, r, g, b)
        // Underside
        addTri(out, x0, y0 - 0.03f, z0, x2, y2 - 0.03f, z2, x1, y1 - 0.03f, z1, r * 0.7f, g * 0.7f, b * 0.75f)
        addTri(out, x0, y0 - 0.03f, z0, x3, y3 - 0.03f, z3, x2, y2 - 0.03f, z2, r * 0.7f, g * 0.7f, b * 0.75f)
    }

    private fun addBox(
        out: MutableList<Float>,
        cx: Float, cy: Float, cz: Float,
        hx: Float, hy: Float, hz: Float,
        r: Float, g: Float, b: Float
    ) {
        val x0 = cx - hx; val x1 = cx + hx
        val y0 = cy - hy; val y1 = cy + hy
        val z0 = cz - hz; val z1 = cz + hz
        // Top
        addTri(out, x0, y1, z0, x0, y1, z1, x1, y1, z1, r, g, b)
        addTri(out, x0, y1, z0, x1, y1, z1, x1, y1, z0, r, g, b)
        // Bottom
        addTri(out, x0, y0, z0, x1, y0, z1, x0, y0, z1, r * 0.65f, g * 0.65f, b * 0.7f)
        addTri(out, x0, y0, z0, x1, y0, z0, x1, y0, z1, r * 0.65f, g * 0.65f, b * 0.7f)
        // Left
        addTri(out, x0, y0, z0, x0, y0, z1, x0, y1, z1, r * 0.85f, g * 0.85f, b * 0.9f)
        addTri(out, x0, y0, z0, x0, y1, z1, x0, y1, z0, r * 0.85f, g * 0.85f, b * 0.9f)
        // Right
        addTri(out, x1, y0, z0, x1, y1, z1, x1, y0, z1, r * 0.85f, g * 0.85f, b * 0.9f)
        addTri(out, x1, y0, z0, x1, y1, z0, x1, y1, z1, r * 0.85f, g * 0.85f, b * 0.9f)
    }

    private fun addTri(
        out: MutableList<Float>,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        r: Float, g: Float, b: Float
    ) {
        val ux = x1 - x0; val uy = y1 - y0; val uz = z1 - z0
        val vx = x2 - x0; val vy = y2 - y0; val vz = z2 - z0
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
        nx /= len; ny /= len; nz /= len

        out.add(x0); out.add(y0); out.add(z0); out.add(nx); out.add(ny); out.add(nz); out.add(r); out.add(g); out.add(b)
        out.add(x1); out.add(y1); out.add(z1); out.add(nx); out.add(ny); out.add(nz); out.add(r); out.add(g); out.add(b)
        out.add(x2); out.add(y2); out.add(z2); out.add(nx); out.add(ny); out.add(nz); out.add(r); out.add(g); out.add(b)
    }
}
