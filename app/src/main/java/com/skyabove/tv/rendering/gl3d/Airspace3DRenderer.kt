package com.skyabove.tv.rendering.gl3d

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import com.skyabove.tv.data.terrain.OsmLandscapeData
import com.skyabove.tv.data.terrain.TerrainHeightmap
import com.skyabove.tv.domain.math.AviationMath
import com.skyabove.tv.domain.math.SolarPhase
import com.skyabove.tv.domain.math.SolarState
import com.skyabove.tv.domain.model.Aircraft
import com.skyabove.tv.domain.model.AircraftCategory
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.domain.model.DataQuality
import com.skyabove.tv.domain.model.GraphicsQuality
import com.skyabove.tv.domain.model.ThemeMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class ProjectedAircraftLabel(
    val icao24: String,
    val callsign: String,
    val altitudeText: String,
    val speedText: String,
    val routeSummary: String?,
    val category: AircraftCategory,
    val dataQuality: DataQuality,
    val screenX: Float,
    val screenY: Float,
    val distanceNm: Double,
    val isSpotlight: Boolean
)

data class RenderSceneSnapshot(
    val aircraft: List<Aircraft> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val solarState: SolarState = SolarState(15.0, 180.0, SolarPhase.DAY, 0.8f),
    val spotlightIcao24: String? = null,
    val terrainHeightmap: TerrainHeightmap? = null,
    val osmLandscape: OsmLandscapeData? = null,
    val cloudCoverPercent: Int = 55,
    val isOverheadMode: Boolean = false
)

/**
 * Hardware-accelerated OpenGL ES 3.0 renderer for SkyAbove's signature Cinematic 3D Airspace.
 *
 * Features:
 * - Procedural 3D topographic terrain with range rings & home beacon
 * - Smoothly animated 3D aircraft models with LOD switching & frustum culling
 * - Altitude color-coded glowing flight trails & optional vertical ground drop-lines
 * - Dynamic sunrise, sunset, day, and nighttime atmospheric lighting, sky dome, clouds & haze
 * - Slowly orbiting cinematic camera with smooth automatic spotlight tracking & manual D-pad override
 * - Configurable 60 FPS / 30 FPS frame pacing
 */
class Airspace3DRenderer(
    private val onProjectedLabelsUpdated: (List<ProjectedAircraftLabel>) -> Unit
) : GLSurfaceView.Renderer {

    private val sceneRef = AtomicReference(RenderSceneSnapshot())

    // Shaders
    private var skyProgram = 0
    private var terrainTexProgram = 0
    private var litProgram = 0
    private var colorProgram = 0
    private var cloudProgram = 0

    // Textures
    private var terrainTextureId = 0
    private var hasTerrainTexture = false
    private var uploadedTextureBitmap: Bitmap? = null

    // Meshes
    private var skyQuadBuffer: FloatBuffer? = null
    private var cloudQuadBuffer: FloatBuffer? = null
    private var terrainMesh: TexturedTerrainMesh? = null
    private var ringsMesh: ColorMesh? = null
    private var osmBuildingsMesh: LitMesh? = null
    private var jetMesh: LitMesh? = null
    private var heliMesh: LitMesh? = null
    private var lowLodMesh: LitMesh? = null
    private var homeBeaconMesh: ColorMesh? = null
    private var shadowDiscMesh: ColorMesh? = null

    private var builtGridSize = -1
    private var builtHomeLat = Double.NaN
    private var builtHomeLon = Double.NaN
    private var builtRadiusMiles = -1
    private var builtHeightmap: TerrainHeightmap? = null
    private var builtOsm: OsmLandscapeData? = null

    // Reusable pooled buffers (zero per-frame allocations)
    private val maxTrailFloats = 120 * 120 * 2 * 7
    private val trailBuffer: FloatBuffer = ByteBuffer.allocateDirect(maxTrailFloats * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val dropLineBuffer: FloatBuffer = ByteBuffer.allocateDirect(200 * 2 * 7 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    // Matrices & frustum planes
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val frustumPlanes = FloatArray(24) // 6 planes * 4 floats
    private val tempVec4 = FloatArray(4)
    private val projVec4 = FloatArray(4)

    // Camera state
    private var viewportWidth = 1920
    private var viewportHeight = 1080
    private var cameraAngleDeg = 28f
    private var cameraElevationDeg = 27f
    private var cameraDistance = 42f
    private var lookTargetX = 0f
    private var lookTargetY = 3.2f
    private var lookTargetZ = 0f
    private var manualOverrideUntilMs = 0L
    private var lastFrameNs = System.nanoTime()
    private var lastLabelDispatchMs = 0L
    private var cloudDriftOffset = 0f

    companion object {
        private const val WORLD_EXTENT = 48f
    }

    fun updateScene(snapshot: RenderSceneSnapshot) {
        sceneRef.set(snapshot)
    }

    fun nudgeCamera(deltaAzimuthDeg: Float, deltaElevationDeg: Float, deltaZoom: Float = 0f) {
        val snap = sceneRef.get()
        if (snap.isOverheadMode) {
            lookTargetX = (lookTargetX + deltaAzimuthDeg * 0.28f).coerceIn(-32f, 32f)
            lookTargetZ = (lookTargetZ - deltaElevationDeg * 0.45f).coerceIn(-32f, 32f)
            cameraDistance = (cameraDistance + deltaZoom).coerceIn(16f, 88f)
        } else {
            cameraAngleDeg = (cameraAngleDeg + deltaAzimuthDeg + 360f) % 360f
            cameraElevationDeg = (cameraElevationDeg + deltaElevationDeg).coerceIn(10f, 78f)
            cameraDistance = (cameraDistance + deltaZoom).coerceIn(18f, 82f)
        }
        manualOverrideUntilMs = System.currentTimeMillis() + 14_000L
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        skyProgram = compileProgram(SKY_VERT, SKY_FRAG)
        terrainTexProgram = compileProgram(TERRAIN_TEX_VERT, TERRAIN_TEX_FRAG)
        litProgram = compileProgram(LIT_VERT, LIT_FRAG)
        colorProgram = compileProgram(COLOR_VERT, COLOR_FRAG)
        cloudProgram = compileProgram(CLOUD_VERT, CLOUD_FRAG)

        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        terrainTextureId = texIds[0]
        uploadedTextureBitmap = null
        hasTerrainTexture = false

        skyQuadBuffer = MeshBuilders.allocateFloatBuffer(
            floatArrayOf(
                -1f, -1f, 1f, -1f, -1f, 1f,
                1f, -1f, 1f, 1f, -1f, 1f
            )
        )
        cloudQuadBuffer = MeshBuilders.buildCloudDeckQuad(WORLD_EXTENT)
        jetMesh = MeshBuilders.buildJetAircraftMesh()
        heliMesh = MeshBuilders.buildHelicopterMesh()
        lowLodMesh = MeshBuilders.buildLowLodAircraftMesh()
        homeBeaconMesh = MeshBuilders.buildHomeBeaconMesh()
        shadowDiscMesh = MeshBuilders.buildShadowDiscMesh()
        val snap = sceneRef.get()
        rebuildTerrainIfNeeded(snap.settings, snap.terrainHeightmap, snap.osmLandscape)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
        val aspect = viewportWidth.toFloat() / viewportHeight.toFloat()
        Matrix.perspectiveM(projMatrix, 0, 48f, aspect, 0.5f, 260f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = System.nanoTime()
        val snapshot = sceneRef.get()
        val settings = snapshot.settings

        // Frame pacing for 30 FPS low-power TV hardware mode
        val minFrameNs = if (settings.targetFps <= 30) 33_333_333L else 15_500_000L
        val elapsedNs = nowNs - lastFrameNs
        if (settings.targetFps <= 30 && elapsedNs < minFrameNs) {
            val sleepMs = (minFrameNs - elapsedNs) / 1_000_000L
            if (sleepMs > 1L) runCatching { Thread.sleep(sleepMs) }
        }
        val frameNowNs = System.nanoTime()
        val dtSec = ((frameNowNs - lastFrameNs) / 1_000_000_000.0f).coerceIn(0.001f, 0.1f)
        lastFrameNs = frameNowNs

        val heightmap = snapshot.terrainHeightmap
        rebuildTerrainIfNeeded(settings, heightmap, snapshot.osmLandscape)

        val effectivePhase = resolveLightingPhase(settings.themeMode, snapshot.solarState)
        val palette = skyPaletteFor(effectivePhase)

        // Advance cinematic camera & procedural cloud drift time
        val animScale = settings.animationIntensity
        cloudDriftOffset = (cloudDriftOffset + dtSec * 0.14f * animScale) % 1000f
        updateCamera(snapshot, dtSec)

        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
        extractFrustumPlanes(vpMatrix)

        GLES30.glClearColor(palette.horizonR, palette.horizonG, palette.horizonB, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        // 1. Atmospheric Sky Dome
        drawSkyDome(palette)

        // 2. Smooth 3D USGS Terrain draped with real dark aviation map texture (zero jagged lines)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        terrainMesh?.let { drawTexturedTerrain(it, palette) }

        // 2b. Real 3D OpenStreetMap Buildings seated on terrain
        osmBuildingsMesh?.let { drawLitMesh(it, identityMatrix(), palette, 1f, 1f, 1f) }

        // 3. Concentric Terrain Range Rings & Home Beacon
        GLES30.glDepthMask(false)
        ringsMesh?.let { drawColorLines(it, identityMatrix(), 1.35f) }
        homeBeaconMesh?.let {
            val homeY = MeshBuilders.terrainHeight(0f, 0f, settings.homeLocation.latitude, settings.homeLocation.longitude, heightmap, WORLD_EXTENT)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, 0f, homeY, 0f)
            drawColorLines(it, modelMatrix, 2.8f)
        }

        // 4. Organic Smooth GLSL Procedural fBM Noise Clouds (zero geometric polygons)
        drawProceduralClouds(palette, snapshot.cloudCoverPercent, settings.graphicsQuality.cloudLayers)
        GLES30.glDepthMask(true)

        // 5. Aircraft, Shadows, Drop-lines & Glowing Flight Trails
        val worldScalePerNm = WORLD_EXTENT / settings.trackingRadiusNm.toFloat().coerceAtLeast(5f)
        val altScale = (settings.altitudeExaggeration * 0.00042f) // maps 35,000ft -> ~14.7..36 world units
        val homeLat = settings.homeLocation.latitude
        val homeLon = settings.homeLocation.longitude

        trailBuffer.clear()
        dropLineBuffer.clear()
        var trailVertCount = 0
        var dropLineVertCount = 0
        val projected = ArrayList<ProjectedAircraftLabel>(snapshot.aircraft.size)

        val jet = jetMesh
        val heli = heliMesh
        val lowLod = lowLodMesh
        val shadow = shadowDiscMesh

        for (ac in snapshot.aircraft) {
            val enu = AviationMath.toLocalEnu(
                homeLat, homeLon, ac.latitude, ac.longitude, ac.effectiveAltitudeFt ?: 0.0
            )
            val wx = (enu.eastMeters / AviationMath.METERS_PER_NM).toFloat() * worldScalePerNm
            val wz = -(enu.northMeters / AviationMath.METERS_PER_NM).toFloat() * worldScalePerNm
            val groundY = MeshBuilders.terrainHeight(wx, wz, homeLat, homeLon, heightmap, WORLD_EXTENT)
            val altFt = (ac.effectiveAltitudeFt ?: 0.0).toFloat().coerceAtLeast(0f)
            val wy = groundY + (altFt * altScale).coerceAtLeast(0.45f)

            val isSpotlight = ac.icao24 == snapshot.spotlightIcao24
            val (cr, cg, cb) = altitudeColor(altFt, ac.category, isSpotlight)

            // Build 3D trail vertices
            val trail = ac.trail
            if (trail.size >= 2) {
                val n = trail.size
                for (i in 0 until n - 1) {
                    if (trailVertCount + 2 >= maxTrailFloats / 7) break
                    val p0 = trail[i]
                    val p1 = trail[i + 1]
                    val e0 = AviationMath.toLocalEnu(homeLat, homeLon, p0.latitude, p0.longitude, p0.altitudeFt)
                    val e1 = AviationMath.toLocalEnu(homeLat, homeLon, p1.latitude, p1.longitude, p1.altitudeFt)
                    val x0 = (e0.eastMeters / AviationMath.METERS_PER_NM).toFloat() * worldScalePerNm
                    val z0 = -(e0.northMeters / AviationMath.METERS_PER_NM).toFloat() * worldScalePerNm
                    val y0 = MeshBuilders.terrainHeight(x0, z0, homeLat, homeLon, heightmap, WORLD_EXTENT) +
                        (p0.altitudeFt.toFloat() * altScale).coerceAtLeast(0.45f)

                    val x1 = (e1.eastMeters / AviationMath.METERS_PER_NM).toFloat() * worldScalePerNm
                    val z1 = -(e1.northMeters / AviationMath.METERS_PER_NM).toFloat() * worldScalePerNm
                    val y1 = MeshBuilders.terrainHeight(x1, z1, homeLat, homeLon, heightmap, WORLD_EXTENT) +
                        (p1.altitudeFt.toFloat() * altScale).coerceAtLeast(0.45f)

                    val frac0 = i.toFloat() / (n - 1)
                    val frac1 = (i + 1).toFloat() / (n - 1)
                    val alphaMul = if (isSpotlight) 0.95f else 0.72f
                    trailBuffer.put(x0).put(y0).put(z0).put(cr).put(cg).put(cb).put(frac0 * alphaMul)
                    trailBuffer.put(x1).put(y1).put(z1).put(cr).put(cg).put(cb).put(frac1 * alphaMul)
                    trailVertCount += 2
                }
            }

            // Frustum culling check before drawing aircraft mesh & shadow
            if (!isInsideFrustum(wx, wy, wz, 2.5f)) continue

            // Vertical ground drop-line
            if (settings.showGroundDropLines && dropLineVertCount + 2 < 400) {
                val lineAlpha = if (isSpotlight) 0.72f else 0.28f
                dropLineBuffer.put(wx).put(wy - 0.25f).put(wz).put(cr).put(cg).put(cb).put(lineAlpha)
                dropLineBuffer.put(wx).put(groundY + 0.08f).put(wz).put(cr).put(cg).put(cb).put(0.05f)
                dropLineVertCount += 2
            }

            // Ground shadow disc
            if (shadow != null) {
                GLES30.glDepthMask(false)
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, wx, groundY + 0.06f, wz)
                val shadowScale = (1.1f + (wy - groundY) * 0.06f).coerceIn(0.8f, 2.4f)
                Matrix.scaleM(modelMatrix, 0, shadowScale, 1f, shadowScale)
                drawColorTriangles(shadow, modelMatrix)
                GLES30.glDepthMask(true)
            }

            // 3D Aircraft mesh with category & LOD selection
            val distFromCam = sqrt(
                (wx - lookTargetX) * (wx - lookTargetX) + (wz - lookTargetZ) * (wz - lookTargetZ)
            )
            val meshToDraw = when {
                ac.category == AircraftCategory.HELICOPTER && (distFromCam < 36f || isSpotlight) -> heli
                distFromCam < 38f || isSpotlight -> jet
                else -> lowLod
            }
            if (meshToDraw != null) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, wx, wy, wz)
                val heading = (ac.headingDeg ?: 0.0).toFloat()
                Matrix.rotateM(modelMatrix, 0, -heading, 0f, 1f, 0f)
                val pitch = ((ac.verticalSpeedFpm ?: 0.0) / 220.0).toFloat().coerceIn(-12f, 12f)
                Matrix.rotateM(modelMatrix, 0, pitch, 1f, 0f, 0f)
                val modelScale = if (isSpotlight) 1.35f else 0.95f
                Matrix.scaleM(modelMatrix, 0, modelScale, modelScale, modelScale)
                drawLitMesh(meshToDraw, modelMatrix, palette, cr, cg, cb)
            }

            // Project 3D position -> 2D screen space for floating Compose labels
            tempVec4[0] = wx; tempVec4[1] = wy + 1.15f; tempVec4[2] = wz; tempVec4[3] = 1f
            Matrix.multiplyMV(projVec4, 0, vpMatrix, 0, tempVec4, 0)
            if (projVec4[3] > 0.1f) {
                val ndcX = projVec4[0] / projVec4[3]
                val ndcY = projVec4[1] / projVec4[3]
                if (ndcX in -0.96f..0.96f && ndcY in -0.92f..0.92f) {
                    val sx = (ndcX * 0.5f + 0.5f) * viewportWidth
                    val sy = (1f - (ndcY * 0.5f + 0.5f)) * viewportHeight
                    projected.add(
                        ProjectedAircraftLabel(
                            icao24 = ac.icao24,
                            callsign = ac.displayIdentifier,
                            altitudeText = AviationMath.formatAltitude(ac.effectiveAltitudeFt, settings.altitudeUnit),
                            speedText = AviationMath.formatSpeed(ac.groundSpeedKt, settings.speedUnit),
                            routeSummary = ac.routeSummary,
                            category = ac.category,
                            dataQuality = ac.dataQuality,
                            screenX = sx,
                            screenY = sy,
                            distanceNm = ac.distanceNm,
                            isSpotlight = isSpotlight
                        )
                    )
                }
            }
        }

        // Draw batched glowing trails (additive blend for authentic aviation glow)
        if (trailVertCount > 0) {
            trailBuffer.position(0)
            GLES30.glDepthMask(false)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            drawDynamicColorLines(trailBuffer, trailVertCount, 3.2f)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(true)
        }

        // Draw batched vertical drop-lines
        if (dropLineVertCount > 0) {
            dropLineBuffer.position(0)
            GLES30.glDepthMask(false)
            drawDynamicColorLines(dropLineBuffer, dropLineVertCount, 1.5f)
            GLES30.glDepthMask(true)
        }

        // Dispatch screen-space label coordinates to Compose at ~20Hz to keep UI thread super light
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastLabelDispatchMs >= 50L) {
            lastLabelDispatchMs = nowMs
            onProjectedLabelsUpdated(projected)
        }
    }

    private fun updateCamera(snapshot: RenderSceneSnapshot, dtSec: Float) {
        val settings = snapshot.settings
        val nowMs = System.currentTimeMillis()
        val smooth = (dtSec * 2.0f).coerceAtMost(1f)

        if (snapshot.isOverheadMode) {
            // Steep bird's-eye top-down 3D camera (North-up) looking down through clouds & flights onto real terrain/buildings
            val targetElev = 82f
            cameraElevationDeg += (targetElev - cameraElevationDeg) * smooth
            // Smoothly return azimuth toward North-up (0 deg)
            val azDelta = AviationMath.shortestAngleDeltaDeg(cameraAngleDeg.toDouble(), 0.0).toFloat()
            cameraAngleDeg = (cameraAngleDeg + azDelta * smooth + 360f) % 360f
            if (nowMs > manualOverrideUntilMs) {
                val targetDist = 52f
                cameraDistance += (targetDist - cameraDistance) * smooth
                lookTargetX += (0f - lookTargetX) * (dtSec * 0.8f).coerceAtMost(1f)
                lookTargetZ += (0f - lookTargetZ) * (dtSec * 0.8f).coerceAtMost(1f)
            }
            lookTargetY += (1.5f - lookTargetY) * smooth
        } else {
            if (nowMs > manualOverrideUntilMs) {
                cameraAngleDeg = (cameraAngleDeg + dtSec * 4.5f * settings.cameraSpeed * settings.animationIntensity) % 360f
                val targetElev = 26f + sin(Math.toRadians(cameraAngleDeg * 0.5)).toFloat() * 5f
                cameraElevationDeg += (targetElev - cameraElevationDeg) * (dtSec * 1.4f).coerceAtMost(1f)
                val targetDist = 42f
                cameraDistance += (targetDist - cameraDistance) * (dtSec * 1.4f).coerceAtMost(1f)
            }

            // Smoothly track spotlight aircraft if ambient spotlighting is active
            var desiredX = 0f
            var desiredY = 3.2f
            var desiredZ = 0f
            if (settings.ambientSpotlight && snapshot.spotlightIcao24 != null) {
                val targetAc = snapshot.aircraft.firstOrNull { it.icao24 == snapshot.spotlightIcao24 }
                if (targetAc != null) {
                    val scale = WORLD_EXTENT / settings.trackingRadiusNm.toFloat().coerceAtLeast(5f)
                    val enu = AviationMath.toLocalEnu(
                        settings.homeLocation.latitude,
                        settings.homeLocation.longitude,
                        targetAc.latitude,
                        targetAc.longitude,
                        targetAc.effectiveAltitudeFt ?: 0.0
                    )
                    desiredX = ((enu.eastMeters / AviationMath.METERS_PER_NM).toFloat() * scale * 0.45f)
                        .coerceIn(-18f, 18f)
                    desiredZ = (-(enu.northMeters / AviationMath.METERS_PER_NM).toFloat() * scale * 0.45f)
                        .coerceIn(-18f, 18f)
                    desiredY = (3.0f + ((targetAc.effectiveAltitudeFt ?: 8000.0).toFloat() * settings.altitudeExaggeration * 0.00022f))
                        .coerceIn(2.5f, 14f)
                }
            }
            lookTargetX += (desiredX - lookTargetX) * smooth
            lookTargetY += (desiredY - lookTargetY) * smooth
            lookTargetZ += (desiredZ - lookTargetZ) * smooth
        }

        val azRad = Math.toRadians(cameraAngleDeg.toDouble())
        val elRad = Math.toRadians(cameraElevationDeg.toDouble())
        val camX = lookTargetX + (cameraDistance * cos(elRad) * sin(azRad)).toFloat()
        val camY = lookTargetY + (cameraDistance * sin(elRad)).toFloat()
        val camZ = lookTargetZ + (cameraDistance * cos(elRad) * cos(azRad)).toFloat()

        Matrix.setLookAtM(
            viewMatrix, 0,
            camX, camY, camZ,
            lookTargetX, lookTargetY, lookTargetZ,
            0f, 1f, 0f
        )
    }

    private fun rebuildTerrainIfNeeded(
        settings: AppSettings,
        heightmap: TerrainHeightmap?,
        osm: OsmLandscapeData?
    ) {
        val grid = settings.graphicsQuality.terrainGridSize
        val lat = settings.homeLocation.latitude
        val lon = settings.homeLocation.longitude
        val rad = settings.trackingRadiusMiles

        val terrainChanged = grid != builtGridSize || lat != builtHomeLat || lon != builtHomeLon || heightmap !== builtHeightmap
        if (terrainChanged) {
            terrainMesh = MeshBuilders.buildTexturedTerrainMesh(grid, WORLD_EXTENT, lat, lon, heightmap)
            ringsMesh = MeshBuilders.buildTerrainRingsMesh(WORLD_EXTENT, 4, lat, lon, heightmap)
            builtGridSize = grid
            builtHomeLat = lat
            builtHomeLon = lon
            builtHeightmap = heightmap
        }

        val bmp = heightmap?.terrainTexture
        if (bmp != null && !bmp.isRecycled && bmp !== uploadedTextureBitmap && terrainTextureId != 0) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, terrainTextureId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            uploadedTextureBitmap = bmp
            hasTerrainTexture = true
        }

        if (terrainChanged || osm !== builtOsm || rad != builtRadiusMiles) {
            osmBuildingsMesh = osm?.let {
                MeshBuilders.buildOsmBuildingsMesh(it, lat, lon, settings.trackingRadiusNm, WORLD_EXTENT, heightmap)
            }
            builtOsm = osm
            builtRadiusMiles = rad
        }
    }

    private fun drawTexturedTerrain(mesh: TexturedTerrainMesh, p: SkyPalette) {
        GLES30.glUseProgram(terrainTexProgram)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(terrainTexProgram, "uMvp"), 1, false, vpMatrix, 0)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(terrainTexProgram, "uLightDir"), p.lightX, p.lightY, p.lightZ)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(terrainTexProgram, "uFogColor"), p.horizonR, p.horizonG, p.horizonB)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(terrainTexProgram, "uAmbient"), p.ambient)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(terrainTexProgram, "uHasTex"), if (hasTerrainTexture) 1.0f else 0.0f)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, terrainTextureId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(terrainTexProgram, "uTex"), 0)

        val stride = 8 * 4
        val posLoc = GLES30.glGetAttribLocation(terrainTexProgram, "aPos")
        val normLoc = GLES30.glGetAttribLocation(terrainTexProgram, "aNormal")
        val uvLoc = GLES30.glGetAttribLocation(terrainTexProgram, "aUv")

        mesh.buffer.position(0)
        GLES30.glEnableVertexAttribArray(posLoc)
        GLES30.glVertexAttribPointer(posLoc, 3, GLES30.GL_FLOAT, false, stride, mesh.buffer)

        mesh.buffer.position(3)
        GLES30.glEnableVertexAttribArray(normLoc)
        GLES30.glVertexAttribPointer(normLoc, 3, GLES30.GL_FLOAT, false, stride, mesh.buffer)

        mesh.buffer.position(6)
        GLES30.glEnableVertexAttribArray(uvLoc)
        GLES30.glVertexAttribPointer(uvLoc, 2, GLES30.GL_FLOAT, false, stride, mesh.buffer)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, mesh.vertexCount)

        GLES30.glDisableVertexAttribArray(posLoc)
        GLES30.glDisableVertexAttribArray(normLoc)
        GLES30.glDisableVertexAttribArray(uvLoc)
    }

    private fun drawProceduralClouds(p: SkyPalette, cloudCoverPercent: Int, layerCount: Int) {
        val quad = cloudQuadBuffer ?: return
        GLES30.glUseProgram(cloudProgram)
        val cover = (cloudCoverPercent / 100f).coerceIn(0.28f, 0.92f)
        val layers = layerCount.coerceIn(1, 2)
        val posLoc = GLES30.glGetAttribLocation(cloudProgram, "aPos")
        GLES30.glEnableVertexAttribArray(posLoc)

        for (i in 0 until layers) {
            val y = 8.5f + i * 4.2f
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, 0f, y, 0f)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

            GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(cloudProgram, "uMvp"), 1, false, mvpMatrix, 0)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(cloudProgram, "uTime"), cloudDriftOffset * (1f + i * 0.45f) + i * 17.3f)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(cloudProgram, "uCover"), cover)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(cloudProgram, "uLayerAlpha"), if (i == 0) 0.46f else 0.30f)
            GLES30.glUniform3f(
                GLES30.glGetUniformLocation(cloudProgram, "uCloudTint"),
                (0.70f + p.glowR * 0.25f).coerceAtMost(1f),
                (0.80f + p.glowG * 0.18f).coerceAtMost(1f),
                (0.92f + p.glowB * 0.08f).coerceAtMost(1f)
            )

            quad.position(0)
            GLES30.glVertexAttribPointer(posLoc, 3, GLES30.GL_FLOAT, false, 0, quad)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        }
        GLES30.glDisableVertexAttribArray(posLoc)
    }

    private fun drawSkyDome(p: SkyPalette) {
        val quad = skyQuadBuffer ?: return
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glUseProgram(skyProgram)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(skyProgram, "uZenithColor"), p.zenithR, p.zenithG, p.zenithB)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(skyProgram, "uHorizonColor"), p.horizonR, p.horizonG, p.horizonB)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(skyProgram, "uGlowColor"), p.glowR, p.glowG, p.glowB)

        val posLoc = GLES30.glGetAttribLocation(skyProgram, "aPos")
        GLES30.glEnableVertexAttribArray(posLoc)
        GLES30.glVertexAttribPointer(posLoc, 2, GLES30.GL_FLOAT, false, 0, quad)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        GLES30.glDisableVertexAttribArray(posLoc)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun drawLitMesh(
        mesh: LitMesh,
        model: FloatArray,
        p: SkyPalette,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, model, 0)
        GLES30.glUseProgram(litProgram)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(litProgram, "uMvp"), 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(litProgram, "uModel"), 1, false, model, 0)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(litProgram, "uLightDir"), p.lightX, p.lightY, p.lightZ)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(litProgram, "uFogColor"), p.horizonR, p.horizonG, p.horizonB)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(litProgram, "uTint"), tintR, tintG, tintB)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(litProgram, "uAmbient"), p.ambient)

        val stride = 9 * 4
        val posLoc = GLES30.glGetAttribLocation(litProgram, "aPos")
        val normLoc = GLES30.glGetAttribLocation(litProgram, "aNormal")
        val colLoc = GLES30.glGetAttribLocation(litProgram, "aColor")

        mesh.buffer.position(0)
        GLES30.glEnableVertexAttribArray(posLoc)
        GLES30.glVertexAttribPointer(posLoc, 3, GLES30.GL_FLOAT, false, stride, mesh.buffer)

        mesh.buffer.position(3)
        GLES30.glEnableVertexAttribArray(normLoc)
        GLES30.glVertexAttribPointer(normLoc, 3, GLES30.GL_FLOAT, false, stride, mesh.buffer)

        mesh.buffer.position(6)
        GLES30.glEnableVertexAttribArray(colLoc)
        GLES30.glVertexAttribPointer(colLoc, 3, GLES30.GL_FLOAT, false, stride, mesh.buffer)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, mesh.vertexCount)

        GLES30.glDisableVertexAttribArray(posLoc)
        GLES30.glDisableVertexAttribArray(normLoc)
        GLES30.glDisableVertexAttribArray(colLoc)
    }

    private fun drawColorLines(mesh: ColorMesh, model: FloatArray, lineWidth: Float) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, model, 0)
        drawColorBuffer(mesh.buffer, mesh.vertexCount, mvpMatrix, GLES30.GL_LINES, lineWidth)
    }

    private fun drawColorTriangles(mesh: ColorMesh, model: FloatArray) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, model, 0)
        drawColorBuffer(mesh.buffer, mesh.vertexCount, mvpMatrix, GLES30.GL_TRIANGLES, 1f)
    }

    private fun drawDynamicColorLines(buffer: FloatBuffer, vertexCount: Int, lineWidth: Float) {
        drawColorBuffer(buffer, vertexCount, vpMatrix, GLES30.GL_LINES, lineWidth)
    }

    private fun drawColorBuffer(
        buffer: FloatBuffer,
        vertexCount: Int,
        mvp: FloatArray,
        mode: Int,
        lineWidth: Float
    ) {
        GLES30.glUseProgram(colorProgram)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(colorProgram, "uMvp"), 1, false, mvp, 0)
        GLES30.glLineWidth(lineWidth)

        val stride = 7 * 4
        val posLoc = GLES30.glGetAttribLocation(colorProgram, "aPos")
        val colLoc = GLES30.glGetAttribLocation(colorProgram, "aColor")

        buffer.position(0)
        GLES30.glEnableVertexAttribArray(posLoc)
        GLES30.glVertexAttribPointer(posLoc, 3, GLES30.GL_FLOAT, false, stride, buffer)

        buffer.position(3)
        GLES30.glEnableVertexAttribArray(colLoc)
        GLES30.glVertexAttribPointer(colLoc, 4, GLES30.GL_FLOAT, false, stride, buffer)

        GLES30.glDrawArrays(mode, 0, vertexCount)

        GLES30.glDisableVertexAttribArray(posLoc)
        GLES30.glDisableVertexAttribArray(colLoc)
    }

    private fun extractFrustumPlanes(m: FloatArray) {
        // Left, Right, Bottom, Top, Near, Far
        setPlane(0, m[3] + m[0], m[7] + m[4], m[11] + m[8], m[15] + m[12])
        setPlane(1, m[3] - m[0], m[7] - m[4], m[11] - m[8], m[15] - m[12])
        setPlane(2, m[3] + m[1], m[7] + m[5], m[11] + m[9], m[15] + m[13])
        setPlane(3, m[3] - m[1], m[7] - m[5], m[11] - m[9], m[15] - m[13])
        setPlane(4, m[3] + m[2], m[7] + m[6], m[11] + m[10], m[15] + m[14])
        setPlane(5, m[3] - m[2], m[7] - m[6], m[11] - m[10], m[15] - m[14])
    }

    private fun setPlane(index: Int, a: Float, b: Float, c: Float, d: Float) {
        val len = sqrt(a * a + b * b + c * c).coerceAtLeast(1e-5f)
        val o = index * 4
        frustumPlanes[o] = a / len
        frustumPlanes[o + 1] = b / len
        frustumPlanes[o + 2] = c / len
        frustumPlanes[o + 3] = d / len
    }

    private fun isInsideFrustum(x: Float, y: Float, z: Float, radius: Float): Boolean {
        for (i in 0 until 6) {
            val o = i * 4
            val dist = frustumPlanes[o] * x + frustumPlanes[o + 1] * y +
                frustumPlanes[o + 2] * z + frustumPlanes[o + 3]
            if (dist < -radius) return false
        }
        return true
    }

    private fun altitudeColor(
        altFt: Float,
        category: AircraftCategory,
        isSpotlight: Boolean
    ): Triple<Float, Float, Float> {
        if (isSpotlight) return Triple(1.0f, 0.78f, 0.22f) // Luminous gold for spotlighted aircraft
        if (category == AircraftCategory.MILITARY) return Triple(0.98f, 0.45f, 0.35f)
        if (category == AircraftCategory.HELICOPTER) return Triple(0.32f, 0.95f, 0.65f)
        return when {
            altFt < 6000f -> Triple(0.22f, 0.88f, 0.98f)   // Low: electric cyan
            altFt < 18000f -> Triple(0.35f, 0.75f, 1.0f)   // Mid: sky blue
            altFt < 32000f -> Triple(0.62f, 0.56f, 1.0f)   // High: indigo-violet
            else -> Triple(0.96f, 0.68f, 0.24f)            // Cruise FL320+: warm amber
        }
    }

    private fun resolveLightingPhase(themeMode: ThemeMode, solar: SolarState): SolarPhase = when (themeMode) {
        ThemeMode.NIGHT -> SolarPhase.NIGHT
        ThemeMode.DAY -> SolarPhase.DAY
        ThemeMode.AUTO -> solar.phase
    }

    private data class SkyPalette(
        val zenithR: Float, val zenithG: Float, val zenithB: Float,
        val horizonR: Float, val horizonG: Float, val horizonB: Float,
        val glowR: Float, val glowG: Float, val glowB: Float,
        val lightX: Float, val lightY: Float, val lightZ: Float,
        val ambient: Float
    )

    private fun skyPaletteFor(phase: SolarPhase): SkyPalette = when (phase) {
        SolarPhase.NIGHT -> SkyPalette(
            0.015f, 0.03f, 0.075f,
            0.04f, 0.08f, 0.16f,
            0.08f, 0.18f, 0.32f,
            -0.3f, 0.8f, 0.4f, 0.42f
        )
        SolarPhase.DAWN -> SkyPalette(
            0.04f, 0.08f, 0.20f,
            0.28f, 0.18f, 0.24f,
            0.85f, 0.44f, 0.22f,
            0.7f, 0.35f, -0.4f, 0.52f
        )
        SolarPhase.GOLDEN_HOUR -> SkyPalette(
            0.06f, 0.15f, 0.32f,
            0.34f, 0.24f, 0.22f,
            0.95f, 0.58f, 0.20f,
            -0.75f, 0.42f, 0.35f, 0.62f
        )
        SolarPhase.DUSK -> SkyPalette(
            0.03f, 0.06f, 0.16f,
            0.20f, 0.12f, 0.22f,
            0.72f, 0.32f, 0.24f,
            -0.7f, 0.28f, 0.45f, 0.46f
        )
        SolarPhase.DAY -> SkyPalette(
            0.05f, 0.15f, 0.34f,
            0.14f, 0.28f, 0.46f,
            0.32f, 0.54f, 0.72f,
            0.4f, 0.85f, 0.35f, 0.68f
        )
    }

    private val idMat = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private fun identityMatrix(): FloatArray = idMat

    private fun compileProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        return shader
    }
}

private const val SKY_VERT = """#version 300 es
in vec2 aPos;
out vec2 vUv;
void main() {
    vUv = aPos * 0.5 + 0.5;
    gl_Position = vec4(aPos, 0.999, 1.0);
}
"""

private const val SKY_FRAG = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform vec3 uZenithColor;
uniform vec3 uHorizonColor;
uniform vec3 uGlowColor;
out vec4 fragColor;
void main() {
    float t = clamp(vUv.y, 0.0, 1.0);
    vec3 col = mix(uHorizonColor, uZenithColor, pow(t, 0.75));
    float band = exp(-abs(t - 0.34) * 9.0) * 0.28;
    col += uGlowColor * band;
    fragColor = vec4(col, 1.0);
}
"""

private const val TERRAIN_TEX_VERT = """#version 300 es
in vec3 aPos;
in vec3 aNormal;
in vec2 aUv;
uniform mat4 uMvp;
out vec3 vNormal;
out vec2 vUv;
out float vDist;
void main() {
    vNormal = normalize(aNormal);
    vUv = aUv;
    vDist = length(aPos.xz);
    gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

private const val TERRAIN_TEX_FRAG = """#version 300 es
precision mediump float;
in vec3 vNormal;
in vec2 vUv;
in float vDist;
uniform sampler2D uTex;
uniform vec3 uLightDir;
uniform vec3 uFogColor;
uniform float uAmbient;
uniform float uHasTex;
out vec4 fragColor;
void main() {
    float diff = max(dot(normalize(vNormal), normalize(uLightDir)), 0.0);
    vec3 baseCol = vec3(0.05, 0.11, 0.20);
    if (uHasTex > 0.5) {
        vec3 texCol = texture(uTex, vUv).rgb;
        // Color-grade real satellite landscape into SkyAbove's deep sapphire/cyan aviation palette
        // while preserving crisp detail for lakes, rivers, forests, highways, and towns.
        float lum = clamp(dot(texCol, vec3(0.299, 0.587, 0.114)) * 1.35, 0.0, 1.0);
        vec3 deepNavy = vec3(0.020, 0.055, 0.140);
        vec3 midBlue  = vec3(0.070, 0.210, 0.430);
        vec3 iceCyan  = vec3(0.280, 0.640, 0.900);
        vec3 blueMap = (lum < 0.40)
            ? mix(deepNavy, midBlue, lum / 0.40)
            : mix(midBlue, iceCyan, (lum - 0.40) / 0.60);
        baseCol = blueMap;
    }
    vec3 lit = baseCol * (uAmbient + 0.30 + diff * 0.78);
    float fog = smoothstep(28.0, 50.0, vDist);
    fragColor = vec4(mix(lit, uFogColor, fog * 0.86), 1.0);
}
"""

private const val CLOUD_VERT = """#version 300 es
in vec3 aPos;
uniform mat4 uMvp;
out vec2 vWorldXZ;
void main() {
    vWorldXZ = aPos.xz;
    gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

private const val CLOUD_FRAG = """#version 300 es
precision mediump float;
in vec2 vWorldXZ;
uniform float uTime;
uniform float uCover;
uniform float uLayerAlpha;
uniform vec3 uCloudTint;
out vec4 fragColor;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash(i + vec2(0.0, 0.0)), hash(i + vec2(1.0, 0.0)), u.x),
        mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), u.x),
        u.y
    );
}

float fbm(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * noise(p);
        p = p * 2.04 + vec2(13.7, 7.3);
        a *= 0.5;
    }
    return v;
}

void main() {
    float dist = length(vWorldXZ);
    float edgeFade = 1.0 - smoothstep(24.0, 48.0, dist);
    vec2 uv = vWorldXZ * 0.075 + vec2(uTime * 0.55, uTime * 0.18);
    float n = fbm(uv);
    float threshold = mix(0.64, 0.36, uCover);
    float density = smoothstep(threshold, threshold + 0.30, n);
    float alpha = density * edgeFade * uLayerAlpha;
    if (alpha < 0.01) discard;
    vec3 col = mix(uCloudTint * 0.72, uCloudTint * 1.12, density);
    fragColor = vec4(col, alpha);
}
"""

private const val LIT_VERT = """#version 300 es
in vec3 aPos;
in vec3 aNormal;
in vec3 aColor;
uniform mat4 uMvp;
uniform mat4 uModel;
out vec3 vNormal;
out vec3 vColor;
out float vDist;
void main() {
    vec4 worldPos = uModel * vec4(aPos, 1.0);
    vNormal = normalize(mat3(uModel) * aNormal);
    vColor = aColor;
    vDist = length(worldPos.xz);
    gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

private const val LIT_FRAG = """#version 300 es
precision mediump float;
in vec3 vNormal;
in vec3 vColor;
in float vDist;
uniform vec3 uLightDir;
uniform vec3 uFogColor;
uniform vec3 uTint;
uniform float uAmbient;
out vec4 fragColor;
void main() {
    vec3 n = normalize(vNormal);
    vec3 l = normalize(uLightDir);
    float diff = max(dot(n, l), 0.0);
    // Subtle metallic fuselage rim/specular gleam
    float spec = pow(max(dot(reflect(-l, n), vec3(0.0, 0.7, 0.7)), 0.0), 18.0) * 0.28;
    vec3 lit = vColor * uTint * (uAmbient + diff * 0.74) + vec3(spec);
    float fog = smoothstep(28.0, 52.0, vDist);
    vec3 finalCol = mix(lit, uFogColor, fog * 0.82);
    fragColor = vec4(finalCol, 1.0);
}
"""

private const val COLOR_VERT = """#version 300 es
in vec3 aPos;
in vec4 aColor;
uniform mat4 uMvp;
out vec4 vColor;
void main() {
    vColor = aColor;
    gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

private const val COLOR_FRAG = """#version 300 es
precision mediump float;
in vec4 vColor;
out vec4 fragColor;
void main() {
    fragColor = vColor;
}
"""
