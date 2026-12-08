package com.skyabove.tv.ui.visualizations

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.skyabove.tv.data.terrain.TerrainHeightmap
import com.skyabove.tv.domain.math.AviationMath
import com.skyabove.tv.domain.math.SolarPhase
import com.skyabove.tv.domain.math.SolarState
import com.skyabove.tv.domain.model.Aircraft
import com.skyabove.tv.domain.model.AircraftCategory
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.domain.model.LabelDensity
import com.skyabove.tv.domain.model.ThemeMode
import com.skyabove.tv.ui.theme.SkyColors
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Visualization Mode 2: Virtual Sky Window.
 * Projects live aircraft by real-world azimuth, elevation angle, and slant distance onto
 * a panoramic horizon window with dynamic solar sky lighting, stars, drifting clouds,
 * compass tape, and D-pad / automatic panoramic camera control.
 */
@Composable
fun VirtualSkyScreen(
    aircraft: List<Aircraft>,
    settings: AppSettings,
    solarState: SolarState,
    spotlightIcao24: String?,
    terrainHeightmap: TerrainHeightmap?,
    viewAzimuthDeg: Float,
    viewElevationDeg: Float,
    onPanoramicTick: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var cloudPhase by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(settings.virtualSkyPanoramic, settings.cameraSpeed, settings.animationIntensity, settings.targetFps) {
        val frameMs = if (settings.targetFps <= 30) 33L else 16L
        while (true) {
            delay(frameMs)
            val dt = frameMs / 1000f
            cloudPhase = (cloudPhase + dt * 4.5f * settings.animationIntensity) % 360f
            if (settings.virtualSkyPanoramic) {
                onPanoramicTick(dt * 3.8f * settings.cameraSpeed * settings.animationIntensity)
            }
        }
    }

    val phase = when (settings.themeMode) {
        ThemeMode.NIGHT -> SolarPhase.NIGHT
        ThemeMode.DAY -> SolarPhase.DAY
        ThemeMode.AUTO -> solarState.phase
    }

    val stars = remember {
        val rng = Random(1337)
        List(140) {
            Triple(rng.nextFloat() * 360f, rng.nextFloat() * 68f + 4f, rng.nextFloat() * 1.8f + 0.6f)
        }
    }

    val horizontalFov = 104f
    val verticalFov = 58f

    Box(modifier = modifier.fillMaxSize()) {
        var canvasWidth = 1920f
        var canvasHeight = 1080f

        Canvas(modifier = Modifier.fillMaxSize()) {
            canvasWidth = size.width
            canvasHeight = size.height
            val horizonY = size.height * (0.76f + (viewElevationDeg - 18f) / verticalFov)

            // 1. Dynamic time-of-day sky gradient
            val skyColors = when (phase) {
                SolarPhase.NIGHT -> listOf(Color(0xFF020611), Color(0xFF081428), Color(0xFF10223E))
                SolarPhase.DAWN -> listOf(Color(0xFF091430), Color(0xFF2B2B52), Color(0xFFD97742))
                SolarPhase.GOLDEN_HOUR -> listOf(Color(0xFF0D2854), Color(0xFF3E5A82), Color(0xFFE69043))
                SolarPhase.DUSK -> listOf(Color(0xFF07112A), Color(0xFF2A214A), Color(0xFFB3543B))
                SolarPhase.DAY -> listOf(Color(0xFF0B2A5A), Color(0xFF1C538E), Color(0xFF5694C2))
            }
            drawRect(brush = Brush.verticalGradient(skyColors))

            // 2. Stars during night / dawn / dusk
            if (phase == SolarPhase.NIGHT || phase == SolarPhase.DAWN || phase == SolarPhase.DUSK) {
                val starAlpha = if (phase == SolarPhase.NIGHT) 0.85f else 0.35f
                for ((starAz, starEl, radius) in stars) {
                    val dAz = AviationMath.shortestAngleDeltaDeg(viewAzimuthDeg.toDouble(), starAz.toDouble()).toFloat()
                    if (abs(dAz) <= horizontalFov * 0.55f) {
                        val sx = size.width * (0.5f + dAz / horizontalFov)
                        val sy = horizonY - (starEl / verticalFov) * size.height
                        if (sy in 0f..horizonY) {
                            drawCircle(
                                color = Color.White.copy(alpha = starAlpha * (0.5f + 0.5f * sin(cloudPhase * 0.1f + starAz))),
                                radius = radius,
                                center = Offset(sx, sy)
                            )
                        }
                    }
                }
            }

            // 3. Sun / Moon celestial body at true azimuth & elevation
            val celAz = solarState.azimuthDeg
            val celEl = if (phase == SolarPhase.NIGHT) 28.0 else solarState.elevationDeg.coerceAtLeast(3.0)
            val dCelAz = AviationMath.shortestAngleDeltaDeg(viewAzimuthDeg.toDouble(), celAz).toFloat()
            if (abs(dCelAz) < horizontalFov * 0.6f) {
                val cx = size.width * (0.5f + dCelAz / horizontalFov)
                val cy = horizonY - (celEl.toFloat() / verticalFov) * size.height
                val glowColor = if (phase == SolarPhase.NIGHT) Color(0x44CBD5E1) else Color(0x66FDE68A)
                drawCircle(
                    brush = Brush.radialGradient(listOf(glowColor, Color.Transparent), Offset(cx, cy), 140f),
                    radius = 140f,
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = if (phase == SolarPhase.NIGHT) Color(0xFFE2E8F0) else Color(0xFFFEF3C7),
                    radius = if (phase == SolarPhase.NIGHT) 16f else 24f,
                    center = Offset(cx, cy)
                )
            }

            // 4. Soft atmospheric cloud bands
            val cloudTint = if (phase == SolarPhase.NIGHT) Color(0x1694A3B8) else Color(0x28F8FAFC)
            for (i in 0 until 7) {
                val baseAz = (i * 52f + cloudPhase * (0.5f + (i % 3) * 0.25f)) % 360f
                val dAz = AviationMath.shortestAngleDeltaDeg(viewAzimuthDeg.toDouble(), baseAz.toDouble()).toFloat()
                if (abs(dAz) < horizontalFov * 0.7f) {
                    val cx = size.width * (0.5f + dAz / horizontalFov)
                    val cy = horizonY - ((10f + (i % 4) * 7.5f) / verticalFov) * size.height
                    drawOval(
                        color = cloudTint,
                        topLeft = Offset(cx - 170f, cy - 22f),
                        size = androidx.compose.ui.geometry.Size(340f, 44f)
                    )
                }
            }

            // 5. Subtle elevation reference arcs (15°, 30°, 45°)
            for (el in listOf(15f, 30f, 45f)) {
                val y = horizonY - (el / verticalFov) * size.height
                if (y in 40f..(horizonY - 20f)) {
                    drawLine(
                        color = SkyColors.CyanAccent.copy(alpha = 0.12f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f
                    )
                }
            }

            // 6. Distant horizon silhouette (real USGS/Terrarium 360° skyline when available)
            val realProfile = terrainHeightmap?.horizonProfileDeg
            val ridgePath = Path().apply {
                moveTo(0f, size.height)
                lineTo(0f, horizonY)
                val steps = 72
                for (i in 0..steps) {
                    val frac = i.toFloat() / steps
                    val worldAz = ((viewAzimuthDeg - horizontalFov * 0.5f + frac * horizontalFov) % 360f + 360f) % 360f
                    val ridgePx = if (realProfile != null && realProfile.size == 180) {
                        val exactIdx = worldAz / 2f
                        val i0 = exactIdx.toInt() % 180
                        val i1 = (i0 + 1) % 180
                        val f = exactIdx - exactIdx.toInt()
                        val elevDeg = realProfile[i0] + (realProfile[i1] - realProfile[i0]) * f
                        (elevDeg / verticalFov) * size.height * 2.2f // subtle visual prominence while staying true to bearings
                    } else {
                        (sin(worldAz * 0.08f) * 14f + cos(worldAz * 0.19f) * 7f).coerceAtLeast(-6f)
                    }
                    lineTo(frac * size.width, horizonY - ridgePx)
                }
                lineTo(size.width, size.height)
                close()
            }
            drawPath(
                path = ridgePath,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A1424), Color(0xFF03070E)),
                    startY = horizonY - 20f,
                    endY = size.height
                )
            )
            // Horizon glow line
            drawLine(
                color = SkyColors.CyanAccent.copy(alpha = 0.35f),
                start = Offset(0f, horizonY),
                end = Offset(size.width, horizonY),
                strokeWidth = 1.5f
            )

            // 7. Aircraft silhouettes & contrails positioned by true azimuth + elevation
            for (ac in aircraft) {
                if (ac.elevationAngleDeg < -1.0) continue
                val dAz = AviationMath.shortestAngleDeltaDeg(viewAzimuthDeg.toDouble(), ac.bearingDeg).toFloat()
                if (abs(dAz) > horizontalFov * 0.52f) continue

                val sx = size.width * (0.5f + dAz / horizontalFov)
                val sy = horizonY - (ac.elevationAngleDeg.toFloat() / verticalFov) * size.height
                if (sy < 24f || sy > horizonY + 8f) continue

                val isSpot = ac.icao24 == spotlightIcao24
                val scale = (1.6f / (1f + ac.distanceNm.toFloat() * 0.055f)).coerceIn(0.45f, 1.85f)
                val relHeading = AviationMath.shortestAngleDeltaDeg(viewAzimuthDeg.toDouble(), ac.headingDeg ?: 0.0).toFloat()

                // High-altitude contrail
                if ((ac.effectiveAltitudeFt ?: 0.0) > 22000.0) {
                    val trailLen = 85f * scale
                    val trailDirX = -sin(Math.toRadians(relHeading.toDouble())).toFloat()
                    val trailDirY = cos(Math.toRadians(relHeading.toDouble())).toFloat() * 0.3f
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
                            start = Offset(sx, sy),
                            end = Offset(sx + trailDirX * trailLen, sy + trailDirY * trailLen)
                        ),
                        start = Offset(sx, sy),
                        end = Offset(sx + trailDirX * trailLen, sy + trailDirY * trailLen),
                        strokeWidth = 3f * scale
                    )
                }

                // Subtle navigation strobe halo
                val acColor = when {
                    isSpot -> SkyColors.AmberGlow
                    ac.category == AircraftCategory.MILITARY -> SkyColors.CoralMilitary
                    else -> Color(0xFFE0F2FE)
                }
                drawCircle(
                    color = acColor.copy(alpha = if (isSpot) 0.28f else 0.14f),
                    radius = 22f * scale,
                    center = Offset(sx, sy)
                )
                drawAircraftSilhouette(
                    center = Offset(sx, sy),
                    scale = scale * 15f,
                    rotationDeg = relHeading * 0.45f,
                    color = acColor
                )
            }

            // 8. Compass tick marks along horizon
            val startDeg = ((viewAzimuthDeg - horizontalFov * 0.5f).toInt() / 5) * 5
            val endDeg = startDeg + horizontalFov.toInt() + 10
            for (deg in startDeg..endDeg step 5) {
                val norm = ((deg % 360) + 360) % 360
                val dAz = AviationMath.shortestAngleDeltaDeg(viewAzimuthDeg.toDouble(), norm.toDouble()).toFloat()
                val x = size.width * (0.5f + dAz / horizontalFov)
                val major = norm % 45 == 0
                val med = norm % 15 == 0
                val tickH = when {
                    major -> 16f
                    med -> 10f
                    else -> 5f
                }
                drawLine(
                    color = if (major) SkyColors.AmberAccent else SkyColors.CyanAccent.copy(alpha = 0.5f),
                    start = Offset(x, horizonY),
                    end = Offset(x, horizonY + tickH),
                    strokeWidth = if (major) 2.2f else 1.2f
                )
            }
        }

        // Compass cardinal labels along horizon
        val cardinals = listOf(0 to "N", 45 to "NE", 90 to "E", 135 to "SE", 180 to "S", 225 to "SW", 270 to "W", 315 to "NW")
        val density = LocalDensity.current
        val horizonYpx = canvasHeight * (0.76f + (viewElevationDeg - 18f) / verticalFov)

        for ((deg, name) in cardinals) {
            val dAz = AviationMath.shortestAngleDeltaDeg(viewAzimuthDeg.toDouble(), deg.toDouble()).toFloat()
            if (abs(dAz) <= horizontalFov * 0.48f) {
                val xPx = canvasWidth * (0.5f + dAz / horizontalFov) - with(density) { 14.dp.toPx() }
                val yPx = horizonYpx + with(density) { 18.dp.toPx() }
                Text(
                    text = name,
                    color = if (deg == 0) SkyColors.AmberGlow else SkyColors.CyanGlow,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.offset { IntOffset(xPx.roundToInt(), yPx.roundToInt()) }
                )
            }
        }

        // Floating aircraft labels in the Virtual Sky
        val maxLabels = when (settings.labelDensity) {
            LabelDensity.MINIMAL -> 5
            LabelDensity.BALANCED -> 12
            LabelDensity.DETAILED -> 22
        }
        val visibleAc = aircraft
            .filter { ac ->
                ac.elevationAngleDeg >= 0.0 &&
                    abs(AviationMath.shortestAngleDeltaDeg(viewAzimuthDeg.toDouble(), ac.bearingDeg)) <= horizontalFov * 0.48
            }
            .sortedWith(compareByDescending<Aircraft> { it.icao24 == spotlightIcao24 }.thenBy { it.distanceNm })
            .take(maxLabels)

        for (ac in visibleAc) {
            val dAz = AviationMath.shortestAngleDeltaDeg(viewAzimuthDeg.toDouble(), ac.bearingDeg).toFloat()
            val sx = canvasWidth * (0.5f + dAz / horizontalFov) + with(density) { 14.dp.toPx() }
            val sy = horizonYpx - (ac.elevationAngleDeg.toFloat() / verticalFov) * canvasHeight - with(density) { 18.dp.toPx() }
            if (sy < 50f || sy > horizonYpx - 24f) continue
            val isSpot = ac.icao24 == spotlightIcao24

            Box(
                modifier = Modifier
                    .offset { IntOffset(sx.roundToInt(), sy.roundToInt()) }
                    .background(
                        if (isSpot) Color(0xDD1A1508) else Color(0xA6071222),
                        RoundedCornerShape(6.dp)
                    )
                    .border(
                        width = if (isSpot) 1.5.dp else 0.75.dp,
                        color = if (isSpot) SkyColors.AmberAccent else SkyColors.GlassBorder,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = ac.displayIdentifier,
                            color = if (isSpot) SkyColors.AmberGlow else SkyColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        if (ac.routeSummary != null) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = ac.routeSummary!!,
                                color = SkyColors.CyanGlow,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    Text(
                        text = "${AviationMath.formatAltitude(ac.effectiveAltitudeFt, settings.altitudeUnit)} · " +
                            "${AviationMath.formatDistance(ac.distanceNm, settings.distanceUnit)} · " +
                            "EL ${ac.elevationAngleDeg.toInt()}°",
                        color = SkyColors.TextSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // Heading indicator pill at bottom-center
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 26.dp)
                .background(SkyColors.GlassPanel, RoundedCornerShape(20.dp))
                .border(1.dp, SkyColors.GlassBorder, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            val hdg = ((viewAzimuthDeg % 360f) + 360f) % 360f
            Text(
                text = "LOOKING ${AviationMath.cardinalDirection(hdg.toDouble())} · %03d° · EL ${viewElevationDeg.toInt()}°".format(hdg.toInt()) +
                    if (settings.virtualSkyPanoramic) " · AUTO PAN" else " · MANUAL",
                color = SkyColors.CyanGlow,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private fun DrawScope.drawAircraftSilhouette(
    center: Offset,
    scale: Float,
    rotationDeg: Float,
    color: Color
) {
    rotate(degrees = rotationDeg, pivot = center) {
        val path = Path().apply {
            moveTo(center.x, center.y - scale)
            lineTo(center.x + scale * 0.16f, center.y - scale * 0.25f)
            lineTo(center.x + scale * 0.95f, center.y + scale * 0.18f)
            lineTo(center.x + scale * 0.95f, center.y + scale * 0.34f)
            lineTo(center.x + scale * 0.16f, center.y + scale * 0.18f)
            lineTo(center.x + scale * 0.13f, center.y + scale * 0.72f)
            lineTo(center.x + scale * 0.44f, center.y + scale * 0.92f)
            lineTo(center.x + scale * 0.44f, center.y + scale * 1.02f)
            lineTo(center.x, center.y + scale * 0.88f)
            lineTo(center.x - scale * 0.44f, center.y + scale * 1.02f)
            lineTo(center.x - scale * 0.44f, center.y + scale * 0.92f)
            lineTo(center.x - scale * 0.13f, center.y + scale * 0.72f)
            lineTo(center.x - scale * 0.16f, center.y + scale * 0.18f)
            lineTo(center.x - scale * 0.95f, center.y + scale * 0.34f)
            lineTo(center.x - scale * 0.95f, center.y + scale * 0.18f)
            lineTo(center.x - scale * 0.16f, center.y - scale * 0.25f)
            close()
        }
        drawPath(path = path, color = color)
    }
}
