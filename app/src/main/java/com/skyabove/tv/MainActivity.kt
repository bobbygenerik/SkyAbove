package com.skyabove.tv

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import com.skyabove.tv.domain.model.VisualizationMode
import com.skyabove.tv.ui.SkyAboveViewModel
import com.skyabove.tv.ui.aircraft.AircraftInspectorDrawer
import com.skyabove.tv.ui.hud.AmbientHudOverlay
import com.skyabove.tv.ui.navigation.TopModeBar
import com.skyabove.tv.ui.settings.SettingsOverlay
import com.skyabove.tv.ui.theme.SkyAboveTheme
import com.skyabove.tv.ui.theme.SkyColors
import com.skyabove.tv.ui.visualizations.Cinematic3DScreen
import com.skyabove.tv.ui.visualizations.LiveMapScreen
import com.skyabove.tv.ui.visualizations.MapCameraCommand
import com.skyabove.tv.ui.visualizations.RadarScreen
import com.skyabove.tv.ui.visualizations.VirtualSkyScreen
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val viewModel: SkyAboveViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep Android TV awake for always-on ambient airspace display
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            SkyAboveTheme {
                SkyAboveRoot(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun SkyAboveRoot(viewModel: SkyAboveViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    val settings = uiState.settings

    var menuVisible by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showAircraftList by remember { mutableStateOf(false) }
    var lastMenuActivityMs by remember { mutableStateOf(0L) }

    // Per-visualization interactive remote control state
    var camera3DNudge by remember { mutableStateOf<Triple<Float, Float, Float>?>(null) }
    var virtualSkyAzimuth by remember { mutableFloatStateOf(0f) }
    var virtualSkyElevation by remember { mutableFloatStateOf(18f) }
    var radarRangeNm by remember(settings.trackingRadiusMiles) {
        mutableDoubleStateOf(settings.trackingRadiusNm.coerceAtLeast(10.0))
    }
    var mapCommand by remember { mutableStateOf<MapCameraCommand?>(null) }

    // Auto-hide top TV mode bar after 6 seconds of inactivity
    LaunchedEffect(menuVisible, lastMenuActivityMs) {
        if (menuVisible) {
            delay(6_500L)
            menuVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SkyColors.DeepSpace)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                // Handle Back cleanly across overlays
                if (event.key == Key.Back || event.key == Key.Escape) {
                    when {
                        showSettings -> { showSettings = false; return@onPreviewKeyEvent true }
                        showAircraftList -> { showAircraftList = false; return@onPreviewKeyEvent true }
                        menuVisible -> { menuVisible = false; return@onPreviewKeyEvent true }
                        else -> {
                            menuVisible = true
                            lastMenuActivityMs = System.currentTimeMillis()
                            return@onPreviewKeyEvent true
                        }
                    }
                }

                // Menu button toggles top mode bar
                if (event.key == Key.Menu || event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_INFO) {
                    if (!showSettings && !showAircraftList) {
                        menuVisible = !menuVisible
                        lastMenuActivityMs = System.currentTimeMillis()
                        return@onPreviewKeyEvent true
                    }
                }

                // If an overlay or menu bar is open, let Compose focus handle D-pad normally
                if (showSettings || showAircraftList) return@onPreviewKeyEvent false
                if (menuVisible) {
                    lastMenuActivityMs = System.currentTimeMillis()
                    return@onPreviewKeyEvent false
                }

                // Direct remote control of the active visualization
                when (event.key) {
                    Key.DirectionCenter, Key.Enter -> {
                        if (uiState.activeMode == VisualizationMode.LIVE_MAP) {
                            mapCommand = MapCameraCommand(recenterHome = true)
                        } else {
                            menuVisible = true
                            lastMenuActivityMs = System.currentTimeMillis()
                        }
                        true
                    }
                    Key.DirectionLeft -> {
                        when (uiState.activeMode) {
                            VisualizationMode.CINEMATIC_3D, VisualizationMode.OVERHEAD_3D -> camera3DNudge = Triple(-14f, 0f, 0f)
                            VisualizationMode.VIRTUAL_SKY -> virtualSkyAzimuth = (virtualSkyAzimuth - 12f + 360f) % 360f
                            VisualizationMode.RADAR -> viewModel.cycleSpotlightAircraft(-1)
                            VisualizationMode.LIVE_MAP -> mapCommand = MapCameraCommand(deltaLon = -0.18)
                        }
                        true
                    }
                    Key.DirectionRight -> {
                        when (uiState.activeMode) {
                            VisualizationMode.CINEMATIC_3D, VisualizationMode.OVERHEAD_3D -> camera3DNudge = Triple(14f, 0f, 0f)
                            VisualizationMode.VIRTUAL_SKY -> virtualSkyAzimuth = (virtualSkyAzimuth + 12f) % 360f
                            VisualizationMode.RADAR -> viewModel.cycleSpotlightAircraft(1)
                            VisualizationMode.LIVE_MAP -> mapCommand = MapCameraCommand(deltaLon = 0.18)
                        }
                        true
                    }
                    Key.DirectionUp -> {
                        when (uiState.activeMode) {
                            VisualizationMode.CINEMATIC_3D -> camera3DNudge = Triple(0f, 6f, -4f)
                            VisualizationMode.OVERHEAD_3D -> camera3DNudge = Triple(0f, 10f, 0f)
                            VisualizationMode.VIRTUAL_SKY -> virtualSkyElevation = (virtualSkyElevation + 5f).coerceIn(5f, 55f)
                            VisualizationMode.RADAR -> radarRangeNm = (radarRangeNm * 0.78).coerceAtLeast(5.0)
                            VisualizationMode.LIVE_MAP -> mapCommand = MapCameraCommand(deltaLat = 0.15)
                        }
                        true
                    }
                    Key.DirectionDown -> {
                        when (uiState.activeMode) {
                            VisualizationMode.CINEMATIC_3D -> camera3DNudge = Triple(0f, -6f, 4f)
                            VisualizationMode.OVERHEAD_3D -> camera3DNudge = Triple(0f, -10f, 0f)
                            VisualizationMode.VIRTUAL_SKY -> virtualSkyElevation = (virtualSkyElevation - 5f).coerceIn(5f, 55f)
                            VisualizationMode.RADAR -> radarRangeNm = (radarRangeNm * 1.28).coerceAtMost(200.0)
                            VisualizationMode.LIVE_MAP -> mapCommand = MapCameraCommand(deltaLat = -0.15)
                        }
                        true
                    }
                    Key.ChannelUp, Key.PageUp -> {
                        when (uiState.activeMode) {
                            VisualizationMode.LIVE_MAP -> { mapCommand = MapCameraCommand(deltaZoom = 0.85); true }
                            VisualizationMode.CINEMATIC_3D, VisualizationMode.OVERHEAD_3D -> { camera3DNudge = Triple(0f, 0f, -6f); true }
                            else -> false
                        }
                    }
                    Key.ChannelDown, Key.PageDown -> {
                        when (uiState.activeMode) {
                            VisualizationMode.LIVE_MAP -> { mapCommand = MapCameraCommand(deltaZoom = -0.85); true }
                            VisualizationMode.CINEMATIC_3D, VisualizationMode.OVERHEAD_3D -> { camera3DNudge = Triple(0f, 0f, 6f); true }
                            else -> false
                        }
                    }
                    else -> false
                }
            }
    ) {
        // Active Visualization Layer (with touch support for phone/tablet testing)
        val touchModifier = if (!showSettings && !showAircraftList && uiState.activeMode != VisualizationMode.LIVE_MAP) {
            Modifier
                .fillMaxSize()
                .pointerInput(uiState.activeMode) {
                    detectTapGestures(
                        onTap = {
                            menuVisible = !menuVisible
                            lastMenuActivityMs = System.currentTimeMillis()
                        }
                    )
                }
                .pointerInput(uiState.activeMode) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        when (uiState.activeMode) {
                            VisualizationMode.CINEMATIC_3D, VisualizationMode.OVERHEAD_3D -> {
                                camera3DNudge = Triple(dragAmount.x * 0.25f, dragAmount.y * 0.12f, 0f)
                            }
                            VisualizationMode.VIRTUAL_SKY -> {
                                virtualSkyAzimuth = (virtualSkyAzimuth - dragAmount.x * 0.2f + 360f) % 360f
                                virtualSkyElevation = (virtualSkyElevation + dragAmount.y * 0.1f).coerceIn(5f, 55f)
                            }
                            VisualizationMode.RADAR -> {
                                if (kotlin.math.abs(dragAmount.y) > 4f) {
                                    val factor = if (dragAmount.y > 0) 1.03 else 0.97
                                    radarRangeNm = (radarRangeNm * factor).coerceIn(5.0, 200.0)
                                }
                            }
                            VisualizationMode.LIVE_MAP -> Unit
                        }
                    }
                }
        } else {
            Modifier.fillMaxSize()
        }

        Box(modifier = touchModifier) {
            when (uiState.activeMode) {
                VisualizationMode.CINEMATIC_3D, VisualizationMode.OVERHEAD_3D -> Cinematic3DScreen(
                    aircraft = uiState.aircraft,
                    settings = settings,
                    solarState = uiState.solarState,
                    spotlightIcao24 = uiState.spotlightIcao24,
                    terrainHeightmap = uiState.terrainHeightmap,
                    osmLandscape = uiState.osmLandscape,
                    cloudCoverPercent = uiState.weather?.cloudCoverPercent ?: 55,
                    isOverheadMode = uiState.activeMode == VisualizationMode.OVERHEAD_3D,
                    cameraNudgeTrigger = camera3DNudge,
                    onCameraNudgeConsumed = { camera3DNudge = null }
                )
                VisualizationMode.VIRTUAL_SKY -> VirtualSkyScreen(
                    aircraft = uiState.aircraft,
                    settings = settings,
                    solarState = uiState.solarState,
                    spotlightIcao24 = uiState.spotlightIcao24,
                    terrainHeightmap = uiState.terrainHeightmap,
                    viewAzimuthDeg = virtualSkyAzimuth,
                    viewElevationDeg = virtualSkyElevation,
                    onPanoramicTick = { delta -> virtualSkyAzimuth = (virtualSkyAzimuth + delta) % 360f }
                )
                VisualizationMode.RADAR -> RadarScreen(
                    aircraft = uiState.aircraft,
                    settings = settings,
                    spotlightIcao24 = uiState.spotlightIcao24,
                    radarRangeNm = radarRangeNm
                )
                VisualizationMode.LIVE_MAP -> LiveMapScreen(
                    aircraft = uiState.aircraft,
                    settings = settings,
                    spotlightIcao24 = uiState.spotlightIcao24,
                    cameraCommand = mapCommand,
                    onCameraCommandConsumed = { mapCommand = null }
                )
            }
        }

        // Ambient HUD Overlay
        AmbientHudOverlay(
            aircraftCount = uiState.aircraft.size,
            spotlightAircraft = uiState.spotlightAircraft,
            settings = settings,
            weather = uiState.weather,
            providerStatus = uiState.providerStatus,
            isSimulated = uiState.isSimulated,
            errorBanner = uiState.errorBanner,
            menuVisible = menuVisible,
            onToggleMenu = {
                menuVisible = !menuVisible
                lastMenuActivityMs = System.currentTimeMillis()
            }
        )

        // Auto-hiding Top TV Navigation Bar
        TopModeBar(
            visible = menuVisible && !showSettings && !showAircraftList,
            activeMode = uiState.activeMode,
            minimalist = settings.ambientMinimalist,
            onSelectMode = { mode ->
                viewModel.selectVisualizationMode(mode)
                lastMenuActivityMs = System.currentTimeMillis()
            },
            onOpenAircraftList = {
                menuVisible = false
                showAircraftList = true
            },
            onToggleMinimalist = {
                viewModel.updateSettings { it.copy(ambientMinimalist = !it.ambientMinimalist) }
                lastMenuActivityMs = System.currentTimeMillis()
            },
            onOpenSettings = {
                menuVisible = false
                showSettings = true
            },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        // Aircraft Inspector Drawer
        if (showAircraftList) {
            AircraftInspectorDrawer(
                aircraft = uiState.aircraft,
                spotlightIcao24 = uiState.spotlightIcao24,
                settings = settings,
                onSelectAircraft = { viewModel.selectSpotlightAircraft(it) },
                onClose = { showAircraftList = false }
            )
        }

        // Settings Control Center
        if (showSettings) {
            SettingsOverlay(
                settings = settings,
                geocodingResults = uiState.geocodingResults,
                geocodingLoading = uiState.geocodingLoading,
                detectingLocation = uiState.detectingLocation,
                onAutoDetectLocation = { viewModel.autoDetectHomeLocation() },
                onSearchLocation = { viewModel.searchLocation(it) },
                onUpdateSettings = { viewModel.updateSettings(it) },
                onClose = { showSettings = false }
            )
        }

        // Adjustable Ambient Brightness Dimmer (pure black alpha overlay)
        val dimAlpha = (1f - settings.screenBrightness).coerceIn(0f, 0.65f)
        if (dimAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = dimAlpha))
            )
        }
    }
}
