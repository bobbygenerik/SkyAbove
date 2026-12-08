package com.skyabove.tv.ui.visualizations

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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Text
import com.skyabove.tv.data.terrain.OsmLandscapeData
import com.skyabove.tv.data.terrain.TerrainHeightmap
import com.skyabove.tv.domain.math.SolarState
import com.skyabove.tv.domain.model.Aircraft
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.domain.model.DataQuality
import com.skyabove.tv.domain.model.LabelDensity
import com.skyabove.tv.rendering.gl3d.Airspace3DRenderer
import com.skyabove.tv.rendering.gl3d.AirspaceGLSurfaceView
import com.skyabove.tv.rendering.gl3d.ProjectedAircraftLabel
import com.skyabove.tv.rendering.gl3d.RenderSceneSnapshot
import com.skyabove.tv.ui.theme.SkyColors
import kotlin.math.roundToInt

@Composable
fun Cinematic3DScreen(
    aircraft: List<Aircraft>,
    settings: AppSettings,
    solarState: SolarState,
    spotlightIcao24: String?,
    terrainHeightmap: TerrainHeightmap?,
    osmLandscape: OsmLandscapeData?,
    cloudCoverPercent: Int,
    isOverheadMode: Boolean,
    cameraNudgeTrigger: Triple<Float, Float, Float>?,
    onCameraNudgeConsumed: () -> Unit,
    modifier: Modifier = Modifier
) {
    var projectedLabels by remember { mutableStateOf<List<ProjectedAircraftLabel>>(emptyList()) }
    val renderer = remember {
        Airspace3DRenderer { labels -> projectedLabels = labels }
    }

    LaunchedEffect(aircraft, settings, solarState, spotlightIcao24, terrainHeightmap, osmLandscape, cloudCoverPercent, isOverheadMode) {
        renderer.updateScene(
            RenderSceneSnapshot(
                aircraft = aircraft,
                settings = settings,
                solarState = solarState,
                spotlightIcao24 = spotlightIcao24,
                terrainHeightmap = terrainHeightmap,
                osmLandscape = osmLandscape,
                cloudCoverPercent = cloudCoverPercent,
                isOverheadMode = isOverheadMode
            )
        )
    }

    LaunchedEffect(cameraNudgeTrigger) {
        cameraNudgeTrigger?.let { (dAz, dEl, dZoom) ->
            renderer.nudgeCamera(dAz, dEl, dZoom)
            onCameraNudgeConsumed()
        }
    }

    var glViewRef by remember { mutableStateOf<AirspaceGLSurfaceView?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, glViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> glViewRef?.onResume()
                Lifecycle.Event.ON_PAUSE -> glViewRef?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                AirspaceGLSurfaceView(ctx, renderer).also { glViewRef = it }
            }
        )

        // Floating 4K-crisp Compose labels projected from 3D space
        val maxLabels = when (settings.labelDensity) {
            LabelDensity.MINIMAL -> if (settings.ambientMinimalist) 3 else 6
            LabelDensity.BALANCED -> 14
            LabelDensity.DETAILED -> 26
        }

        val visibleLabels = remember(projectedLabels, maxLabels) {
            projectedLabels
                .sortedWith(compareByDescending<ProjectedAircraftLabel> { it.isSpotlight }.thenBy { it.distanceNm })
                .take(maxLabels)
        }

        val density = LocalDensity.current
        for (label in visibleLabels) {
            val offsetX = (label.screenX - with(density) { 46.dp.toPx() }).roundToInt()
            val offsetY = (label.screenY - with(density) { 36.dp.toPx() }).roundToInt()
            val borderColor = if (label.isSpotlight) SkyColors.AmberAccent else SkyColors.GlassBorder
            val bg = if (label.isSpotlight) Color(0xDD1A1508) else Color(0xB8071222)

            Box(
                modifier = Modifier
                    .offset { IntOffset(offsetX, offsetY) }
                    .background(bg, RoundedCornerShape(6.dp))
                    .border(
                        width = if (label.isSpotlight) 1.5.dp else 0.75.dp,
                        color = borderColor,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = label.callsign,
                            color = if (label.isSpotlight) SkyColors.AmberGlow else SkyColors.TextPrimary,
                            fontSize = if (label.isSpotlight) 13.sp else 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        if (label.dataQuality != DataQuality.LIVE) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = label.dataQuality.label,
                                color = if (label.dataQuality == DataQuality.STALE) SkyColors.CoralMilitary else SkyColors.AmberAccent,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    if (settings.labelDensity != LabelDensity.MINIMAL || label.isSpotlight) {
                        val subLine = buildString {
                            append(label.altitudeText)
                            if (settings.labelDensity == LabelDensity.DETAILED || label.isSpotlight) {
                                append(" · ")
                                append(label.speedText)
                            }
                            if (label.routeSummary != null && (settings.labelDensity == LabelDensity.DETAILED || label.isSpotlight)) {
                                append(" · ")
                                append(label.routeSummary)
                            }
                        }
                        Text(
                            text = subLine,
                            color = SkyColors.CyanGlow,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}
