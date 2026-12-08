package com.skyabove.tv.ui.visualizations

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.skyabove.tv.domain.math.AviationMath
import com.skyabove.tv.domain.model.Aircraft
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.domain.model.DistanceUnit
import com.skyabove.tv.domain.model.LabelDensity
import com.skyabove.tv.domain.model.RadarColorScheme
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private data class RadarPalette(
    val background: Color,
    val primary: Color,
    val secondary: Color,
    val dim: Color,
    val highlight: Color
)

private fun paletteFor(scheme: RadarColorScheme): RadarPalette = when (scheme) {
    RadarColorScheme.GREEN -> RadarPalette(
        background = Color(0xFF020B06),
        primary = Color(0xFF22C55E),
        secondary = Color(0xFF86EFAC),
        dim = Color(0x3322C55E),
        highlight = Color(0xFFFEF08A)
    )
    RadarColorScheme.AMBER -> RadarPalette(
        background = Color(0xFF0D0802),
        primary = Color(0xFFF59E0B),
        secondary = Color(0xFFFDE68A),
        dim = Color(0x33F59E0B),
        highlight = Color(0xFFFFFFFF)
    )
    RadarColorScheme.BLUE -> RadarPalette(
        background = Color(0xFF030A14),
        primary = Color(0xFF38BDF8),
        secondary = Color(0xFFBAE6FD),
        dim = Color(0x3338BDF8),
        highlight = Color(0xFFFBBF24)
    )
    RadarColorScheme.MONOCHROME -> RadarPalette(
        background = Color(0xFF060708),
        primary = Color(0xFFE2E8F0),
        secondary = Color(0xFFFFFFFF),
        dim = Color(0x2EE2E8F0),
        highlight = Color(0xFF38BDF8)
    )
}

/**
 * Visualization Mode 3: Modern Aviation Radar.
 * Animated sweep beam with persistence wedge, concentric distance rings, heading velocity vectors,
 * glowing phosphor trails, 4 color schemes, and authentic ATC typography.
 */
@Composable
fun RadarScreen(
    aircraft: List<Aircraft>,
    settings: AppSettings,
    spotlightIcao24: String?,
    radarRangeNm: Double,
    modifier: Modifier = Modifier
) {
    val palette = remember(settings.radarColorScheme) { paletteFor(settings.radarColorScheme) }
    var sweepDeg by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(settings.animationIntensity, settings.targetFps) {
        val frameMs = if (settings.targetFps <= 30) 33L else 16L
        while (true) {
            delay(frameMs)
            val dt = frameMs / 1000f
            sweepDeg = (sweepDeg + dt * 48f * settings.animationIntensity) % 360f
        }
    }

    var screenW = 1920f
    var screenH = 1080f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            screenW = size.width
            screenH = size.height
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val maxRadius = min(size.width, size.height) * 0.44f
            val center = Offset(cx, cy)

            // Subtle radial radar screen vignette
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.primary.copy(alpha = 0.08f), Color.Transparent),
                    center = center,
                    radius = maxRadius * 1.15f
                ),
                radius = maxRadius * 1.15f,
                center = center
            )

            // Concentric distance rings (4 rings)
            val ringCount = 4
            for (i in 1..ringCount) {
                val r = maxRadius * (i.toFloat() / ringCount)
                drawCircle(
                    color = if (i == ringCount) palette.primary.copy(alpha = 0.55f) else palette.dim,
                    radius = r,
                    center = center,
                    style = Stroke(width = if (i == ringCount) 2f else 1.2f)
                )
            }

            // Cardinal crosshairs & 30-degree radials
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
            for (deg in 0 until 360 step 30) {
                val rad = Math.toRadians(deg - 90.0)
                val endX = cx + (cos(rad) * maxRadius).toFloat()
                val endY = cy + (sin(rad) * maxRadius).toFloat()
                drawLine(
                    color = if (deg % 90 == 0) palette.primary.copy(alpha = 0.35f) else palette.dim,
                    start = center,
                    end = Offset(endX, endY),
                    strokeWidth = if (deg % 90 == 0) 1.5f else 1f,
                    pathEffect = if (deg % 90 == 0) null else dashEffect
                )
            }

            // Outer compass tick marks every 5°
            for (deg in 0 until 360 step 5) {
                val rad = Math.toRadians(deg - 90.0)
                val inner = maxRadius - if (deg % 30 == 0) 14f else if (deg % 10 == 0) 9f else 5f
                drawLine(
                    color = palette.primary.copy(alpha = if (deg % 30 == 0) 0.75f else 0.35f),
                    start = Offset(cx + (cos(rad) * inner).toFloat(), cy + (sin(rad) * inner).toFloat()),
                    end = Offset(cx + (cos(rad) * maxRadius).toFloat(), cy + (sin(rad) * maxRadius).toFloat()),
                    strokeWidth = if (deg % 30 == 0) 2f else 1f
                )
            }

            // Animated phosphor sweep wedge
            val wedgeAngle = 48f
            val sweepSteps = 16
            for (s in 0 until sweepSteps) {
                val frac = s.toFloat() / sweepSteps
                val startAng = (sweepDeg - 90f) - (s + 1) * (wedgeAngle / sweepSteps)
                val alpha = (1f - frac) * (1f - frac) * 0.24f
                drawArc(
                    color = palette.primary.copy(alpha = alpha),
                    startAngle = startAng,
                    sweepAngle = wedgeAngle / sweepSteps + 0.4f,
                    useCenter = true,
                    topLeft = Offset(cx - maxRadius, cy - maxRadius),
                    size = Size(maxRadius * 2f, maxRadius * 2f)
                )
            }
            // Leading sweep line
            val leadRad = Math.toRadians(sweepDeg - 90.0)
            drawLine(
                color = palette.secondary,
                start = center,
                end = Offset(cx + (cos(leadRad) * maxRadius).toFloat(), cy + (sin(leadRad) * maxRadius).toFloat()),
                strokeWidth = 2.4f
            )

            // Home center symbol
            drawCircle(color = palette.highlight, radius = 4.5f, center = center)
            drawCircle(color = palette.highlight.copy(alpha = 0.4f), radius = 11f, center = center, style = Stroke(1.4f))

            // Aircraft trails, blips & heading velocity vectors
            val homeLat = settings.homeLocation.latitude
            val homeLon = settings.homeLocation.longitude

            for (ac in aircraft) {
                if (ac.distanceNm > radarRangeNm) continue
                val isSpot = ac.icao24 == spotlightIcao24
                val blipColor = if (isSpot) palette.highlight else palette.secondary

                // Glowing trail
                if (ac.trail.size >= 2) {
                    val n = ac.trail.size
                    for (i in 0 until n - 1) {
                        val p0 = projectToRadar(homeLat, homeLon, ac.trail[i].latitude, ac.trail[i].longitude, radarRangeNm, center, maxRadius)
                        val p1 = projectToRadar(homeLat, homeLon, ac.trail[i + 1].latitude, ac.trail[i + 1].longitude, radarRangeNm, center, maxRadius)
                        val alpha = ((i + 1).toFloat() / n) * if (isSpot) 0.85f else 0.55f
                        drawLine(
                            color = blipColor.copy(alpha = alpha),
                            start = p0,
                            end = p1,
                            strokeWidth = if (isSpot) 2.6f else 1.8f
                        )
                    }
                }

                val pos = projectToRadar(homeLat, homeLon, ac.latitude, ac.longitude, radarRangeNm, center, maxRadius)

                // Phosphor glow pulse based on angular proximity to radar sweep
                val angDiff = ((sweepDeg - ac.bearingDeg.toFloat()) + 360f) % 360f
                val sweepBoost = if (angDiff < 60f) (1f - angDiff / 60f) * 0.55f else 0f

                drawCircle(
                    color = blipColor.copy(alpha = (0.22f + sweepBoost).coerceAtMost(0.85f)),
                    radius = if (isSpot) 15f else 9f,
                    center = pos
                )

                // Velocity heading vector
                ac.headingDeg?.let { hdg ->
                    val hdgRad = Math.toRadians(hdg - 90.0)
                    val vecLen = ((ac.groundSpeedKt ?: 200.0) / 16.0).toFloat().coerceIn(10f, 36f)
                    drawLine(
                        color = blipColor,
                        start = pos,
                        end = Offset(pos.x + (cos(hdgRad) * vecLen).toFloat(), pos.y + (sin(hdgRad) * vecLen).toFloat()),
                        strokeWidth = 2f
                    )
                }

                // Target square/diamond marker (authentic ATC symbol)
                val sz = if (isSpot) 6.5f else 4.5f
                drawRect(
                    color = blipColor,
                    topLeft = Offset(pos.x - sz, pos.y - sz),
                    size = Size(sz * 2f, sz * 2f),
                    style = Stroke(width = if (isSpot) 2.2f else 1.6f)
                )
            }
        }

        // Range ring labels & ATC data blocks
        val cx = screenW * 0.5f
        val cy = screenH * 0.5f
        val maxRadius = min(screenW, screenH) * 0.44f
        val density = LocalDensity.current

        for (i in 1..4) {
            val ringNm = radarRangeNm * (i.toDouble() / 4.0)
            val labelText = when (settings.distanceUnit) {
                DistanceUnit.MILES -> "${(ringNm * AviationMath.MILES_PER_NM).roundToInt()} MI"
                DistanceUnit.KILOMETERS -> "${(ringNm * AviationMath.KM_PER_NM).roundToInt()} KM"
            }
            val yPos = cy - maxRadius * (i.toFloat() / 4f) + with(density) { 4.dp.toPx() }
            Text(
                text = labelText,
                color = palette.primary.copy(alpha = 0.78f),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.offset { IntOffset((cx + 8f).roundToInt(), yPos.roundToInt()) }
            )
        }

        // ATC aircraft data blocks
        val maxLabels = when (settings.labelDensity) {
            LabelDensity.MINIMAL -> 6
            LabelDensity.BALANCED -> 16
            LabelDensity.DETAILED -> 28
        }
        val homeLat = settings.homeLocation.latitude
        val homeLon = settings.homeLocation.longitude
        val labeled = aircraft
            .filter { it.distanceNm <= radarRangeNm }
            .sortedWith(compareByDescending<Aircraft> { it.icao24 == spotlightIcao24 }.thenBy { it.distanceNm })
            .take(maxLabels)

        for (ac in labeled) {
            val pos = projectToRadar(homeLat, homeLon, ac.latitude, ac.longitude, radarRangeNm, Offset(cx, cy), maxRadius)
            val isSpot = ac.icao24 == spotlightIcao24
            val flText = ac.effectiveAltitudeFt?.let { "FL%03d".format((it / 100.0).roundToInt()) } ?: "---"
            val spdText = ac.groundSpeedKt?.let { "%03d".format(it.roundToInt()) } ?: "---"

            Column(
                modifier = Modifier.offset {
                    IntOffset((pos.x + 12f).roundToInt(), (pos.y - 14f).roundToInt())
                }
            ) {
                Text(
                    text = "${ac.displayIdentifier} ${ac.climbStatus.symbol}",
                    color = if (isSpot) palette.highlight else palette.secondary,
                    fontSize = if (isSpot) 13.sp else 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                if (settings.labelDensity != LabelDensity.MINIMAL || isSpot) {
                    Text(
                        text = "$flText $spdText",
                        color = palette.primary.copy(alpha = 0.9f),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // Bottom-center radar range indicator
        Text(
            text = "RANGE ${AviationMath.formatDistance(radarRangeNm, settings.distanceUnit)} · ${settings.radarColorScheme.label.uppercase()} · UP/DOWN ZOOM",
            color = palette.primary.copy(alpha = 0.85f),
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 26.dp)
        )
    }
}

private fun projectToRadar(
    homeLat: Double,
    homeLon: Double,
    lat: Double,
    lon: Double,
    rangeNm: Double,
    center: Offset,
    maxRadiusPx: Float
): Offset {
    val enu = AviationMath.toLocalEnu(homeLat, homeLon, lat, lon, 0.0)
    val eastNm = enu.eastMeters / AviationMath.METERS_PER_NM
    val northNm = enu.northMeters / AviationMath.METERS_PER_NM
    val pxPerNm = maxRadiusPx / rangeNm.toFloat().coerceAtLeast(1f)
    return Offset(
        x = center.x + (eastNm.toFloat() * pxPerNm),
        y = center.y - (northNm.toFloat() * pxPerNm)
    )
}
