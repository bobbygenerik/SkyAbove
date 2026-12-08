package com.skyabove.tv.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.skyabove.tv.domain.model.AircraftCategory
import com.skyabove.tv.domain.model.AirportDirectory
import com.skyabove.tv.domain.model.AltitudeUnit
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.domain.model.DataProviderMode
import com.skyabove.tv.domain.model.DistanceUnit
import com.skyabove.tv.domain.model.GeocodingResult
import com.skyabove.tv.domain.model.GraphicsQuality
import com.skyabove.tv.domain.model.HomeLocation
import com.skyabove.tv.domain.model.LabelDensity
import com.skyabove.tv.domain.model.MapStyleOption
import com.skyabove.tv.domain.model.RadarColorScheme
import com.skyabove.tv.domain.model.SpeedUnit
import com.skyabove.tv.domain.model.ThemeMode
import com.skyabove.tv.domain.model.VisualizationMode
import com.skyabove.tv.ui.theme.SkyColors
import kotlin.math.roundToInt

private enum class SettingsTab(val label: String) {
    LOCATION("Home Location"),
    TRACKING("Units & Filters"),
    VISUALS("Visualization"),
    AMBIENT("Ambient Mode"),
    DATA("Data & Performance"),
    ABOUT("Attribution")
}

@Composable
fun SettingsOverlay(
    settings: AppSettings,
    geocodingResults: List<GeocodingResult>,
    geocodingLoading: Boolean,
    detectingLocation: Boolean,
    onAutoDetectLocation: () -> Unit,
    onSearchLocation: (String) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onClose: () -> Unit
) {
    var activeTab by remember { mutableStateOf(SettingsTab.LOCATION) }
    val firstTabFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { firstTabFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD9030710))
            .padding(horizontal = 48.dp, vertical = 32.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF2081326), RoundedCornerShape(20.dp))
                .border(1.dp, SkyColors.GlassBorderStrong, RoundedCornerShape(20.dp))
        ) {
            // Left Category Rail
            Column(
                modifier = Modifier
                    .width(240.dp)
                    .fillMaxHeight()
                    .background(Color(0xFF060E1D), RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "SKYABOVE",
                    color = SkyColors.CyanGlow,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.5.sp
                )
                Text(
                    text = "CONTROL CENTER",
                    color = SkyColors.TextMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.4.sp
                )
                Spacer(Modifier.height(14.dp))

                SettingsTab.entries.forEachIndexed { idx, tab ->
                    val selected = tab == activeTab
                    Surface(
                        onClick = { activeTab = tab },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (selected) SkyColors.CyanAccent.copy(alpha = 0.22f) else Color.Transparent,
                            focusedContainerColor = SkyColors.CyanAccent,
                            contentColor = if (selected) SkyColors.CyanGlow else SkyColors.TextSecondary,
                            focusedContentColor = SkyColors.DeepSpace
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == 0) Modifier.focusRequester(firstTabFocus) else Modifier)
                    ) {
                        Text(
                            text = tab.label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                Surface(
                    onClick = onClose,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = Color(0xFF172740),
                        focusedContainerColor = SkyColors.AmberAccent,
                        contentColor = SkyColors.TextPrimary,
                        focusedContentColor = SkyColors.DeepSpace
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Return to Sky",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
                    )
                }
            }

            // Right Detail Pane
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (activeTab) {
                    SettingsTab.LOCATION -> {
                        item { SectionHeader("Home Location") }
                        item {
                            Text(
                                text = "Current: ${settings.homeLocation.label} (${String.format("%.4f, %.4f", settings.homeLocation.latitude, settings.homeLocation.longitude)})",
                                color = SkyColors.CyanGlow,
                                fontSize = 14.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Auto-Detect My Location",
                                value = if (detectingLocation) "Detecting..." else "Detect Now",
                                subtitle = "Automatically sets home coordinates from your network location",
                                onClick = onAutoDetectLocation
                            )
                        }
                        item {
                            LocationSearchRow(
                                loading = geocodingLoading,
                                onSearch = onSearchLocation
                            )
                        }
                        if (geocodingResults.isNotEmpty()) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Search Results", color = SkyColors.TextSecondary, fontSize = 12.sp)
                                    geocodingResults.forEach { res ->
                                        SettingActionRow(
                                            title = res.displayLabel,
                                            value = String.format("%.3f, %.3f", res.latitude, res.longitude),
                                            onClick = {
                                                onUpdateSettings {
                                                    it.copy(
                                                        homeLocation = HomeLocation(
                                                            res.latitude,
                                                            res.longitude,
                                                            res.displayLabel,
                                                            isConfigured = true
                                                        )
                                                    )
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            SettingStepperRow(
                                title = "Fine-Tune Latitude",
                                value = String.format("%.3f°", settings.homeLocation.latitude),
                                onDecrement = {
                                    onUpdateSettings {
                                        it.copy(homeLocation = it.homeLocation.copy(latitude = (it.homeLocation.latitude - 0.05).coerceIn(-85.0, 85.0), label = "Custom Coordinates"))
                                    }
                                },
                                onIncrement = {
                                    onUpdateSettings {
                                        it.copy(homeLocation = it.homeLocation.copy(latitude = (it.homeLocation.latitude + 0.05).coerceIn(-85.0, 85.0), label = "Custom Coordinates"))
                                    }
                                }
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Fine-Tune Longitude",
                                value = String.format("%.3f°", settings.homeLocation.longitude),
                                onDecrement = {
                                    onUpdateSettings {
                                        it.copy(homeLocation = it.homeLocation.copy(longitude = (it.homeLocation.longitude - 0.05).coerceIn(-180.0, 180.0), label = "Custom Coordinates"))
                                    }
                                },
                                onIncrement = {
                                    onUpdateSettings {
                                        it.copy(homeLocation = it.homeLocation.copy(longitude = (it.homeLocation.longitude + 0.05).coerceIn(-180.0, 180.0), label = "Custom Coordinates"))
                                    }
                                }
                            )
                        }
                        item { SectionHeader("Quick Aviation Hub Presets") }
                        AirportDirectory.presetHomeLocations.forEach { preset ->
                            item {
                                SettingActionRow(
                                    title = preset.label,
                                    value = if (settings.homeLocation.label == preset.label) "ACTIVE" else "Select",
                                    onClick = { onUpdateSettings { it.copy(homeLocation = preset) } }
                                )
                            }
                        }
                    }

                    SettingsTab.TRACKING -> {
                        item { SectionHeader("Units & Airspace Filters") }
                        item {
                            SettingStepperRow(
                                title = "Tracking Radius",
                                value = "${settings.trackingRadiusMiles} miles",
                                onDecrement = {
                                    onUpdateSettings { it.copy(trackingRadiusMiles = (it.trackingRadiusMiles - 10).coerceAtLeast(5)) }
                                },
                                onIncrement = {
                                    onUpdateSettings { it.copy(trackingRadiusMiles = (it.trackingRadiusMiles + 10).coerceAtMost(200)) }
                                }
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Distance Unit",
                                value = settings.distanceUnit.label,
                                onClick = {
                                    onUpdateSettings { it.copy(distanceUnit = nextEnum(it.distanceUnit)) }
                                }
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Altitude Unit",
                                value = settings.altitudeUnit.label,
                                onClick = {
                                    onUpdateSettings { it.copy(altitudeUnit = nextEnum(it.altitudeUnit)) }
                                }
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Speed Unit",
                                value = settings.speedUnit.label,
                                onClick = {
                                    onUpdateSettings { it.copy(speedUnit = nextEnum(it.speedUnit)) }
                                }
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Minimum Altitude",
                                value = "${settings.minAltitudeFt} ft",
                                onDecrement = {
                                    onUpdateSettings { it.copy(minAltitudeFt = (it.minAltitudeFt - 1000).coerceAtLeast(0)) }
                                },
                                onIncrement = {
                                    onUpdateSettings { it.copy(minAltitudeFt = (it.minAltitudeFt + 1000).coerceAtMost(it.maxAltitudeFt - 1000)) }
                                }
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Maximum Altitude",
                                value = "${settings.maxAltitudeFt} ft",
                                onDecrement = {
                                    onUpdateSettings { it.copy(maxAltitudeFt = (it.maxAltitudeFt - 2500).coerceAtLeast(it.minAltitudeFt + 1000)) }
                                },
                                onIncrement = {
                                    onUpdateSettings { it.copy(maxAltitudeFt = (it.maxAltitudeFt + 2500).coerceAtMost(60000)) }
                                }
                            )
                        }
                        item { SectionHeader("Aircraft Category Filters") }
                        AircraftCategory.entries.forEach { cat ->
                            item {
                                val enabled = cat in settings.enabledCategories
                                SettingToggleRow(
                                    title = cat.displayName,
                                    enabled = enabled,
                                    onToggle = {
                                        onUpdateSettings { cur ->
                                            val next = cur.enabledCategories.toMutableSet()
                                            if (enabled && next.size > 1) next.remove(cat) else next.add(cat)
                                            cur.copy(enabledCategories = next)
                                        }
                                    }
                                )
                            }
                        }
                    }

                    SettingsTab.VISUALS -> {
                        item { SectionHeader("Visualization Options") }
                        item {
                            SettingActionRow(
                                title = "Preferred Visualization Mode",
                                value = settings.visualizationMode.title,
                                onClick = { onUpdateSettings { it.copy(visualizationMode = nextEnum(it.visualizationMode)) } }
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "3D Camera Speed",
                                value = String.format("%.2fx", settings.cameraSpeed),
                                onDecrement = { onUpdateSettings { it.copy(cameraSpeed = (it.cameraSpeed - 0.25f).coerceAtLeast(0.25f)) } },
                                onIncrement = { onUpdateSettings { it.copy(cameraSpeed = (it.cameraSpeed + 0.25f).coerceAtMost(2.5f)) } }
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "3D Altitude Exaggeration",
                                value = String.format("%.1fx", settings.altitudeExaggeration),
                                onDecrement = { onUpdateSettings { it.copy(altitudeExaggeration = (it.altitudeExaggeration - 0.5f).coerceAtLeast(1.0f)) } },
                                onIncrement = { onUpdateSettings { it.copy(altitudeExaggeration = (it.altitudeExaggeration + 0.5f).coerceAtMost(6.0f)) } }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "3D Ground Drop-Lines",
                                enabled = settings.showGroundDropLines,
                                onToggle = { onUpdateSettings { it.copy(showGroundDropLines = !it.showGroundDropLines) } }
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Aircraft Trail Length",
                                value = "${settings.trailLengthMinutes} min",
                                onDecrement = { onUpdateSettings { it.copy(trailLengthMinutes = (it.trailLengthMinutes - 1).coerceAtLeast(1)) } },
                                onIncrement = { onUpdateSettings { it.copy(trailLengthMinutes = (it.trailLengthMinutes + 1).coerceAtMost(15)) } }
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Aircraft Label Density",
                                value = settings.labelDensity.label,
                                onClick = { onUpdateSettings { it.copy(labelDensity = nextEnum(it.labelDensity)) } }
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Radar Color Scheme",
                                value = settings.radarColorScheme.label,
                                onClick = { onUpdateSettings { it.copy(radarColorScheme = nextEnum(it.radarColorScheme)) } }
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Live Map Style",
                                value = settings.mapStyle.label,
                                onClick = { onUpdateSettings { it.copy(mapStyle = nextEnum(it.mapStyle)) } }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Virtual Sky Auto Panoramic Sweep",
                                enabled = settings.virtualSkyPanoramic,
                                onToggle = { onUpdateSettings { it.copy(virtualSkyPanoramic = !it.virtualSkyPanoramic) } }
                            )
                        }
                    }

                    SettingsTab.AMBIENT -> {
                        item { SectionHeader("Always-On Ambient Display") }
                        item {
                            SettingToggleRow(
                                title = "Auto-Cycle Visualization Modes",
                                enabled = settings.ambientAutoCycle,
                                onToggle = { onUpdateSettings { it.copy(ambientAutoCycle = !it.ambientAutoCycle) } }
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Mode Cycle Interval",
                                value = "${settings.ambientCycleIntervalSec}s",
                                onDecrement = { onUpdateSettings { it.copy(ambientCycleIntervalSec = (it.ambientCycleIntervalSec - 15).coerceAtLeast(30)) } },
                                onIncrement = { onUpdateSettings { it.copy(ambientCycleIntervalSec = (it.ambientCycleIntervalSec + 15).coerceAtMost(300)) } }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Automatic Aircraft Spotlighting",
                                enabled = settings.ambientSpotlight,
                                onToggle = { onUpdateSettings { it.copy(ambientSpotlight = !it.ambientSpotlight) } }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Minimalist HUD Mode",
                                enabled = settings.ambientMinimalist,
                                onToggle = { onUpdateSettings { it.copy(ambientMinimalist = !it.ambientMinimalist) } }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "OLED Burn-In Protection (Pixel Shift)",
                                enabled = settings.ambientOledShift,
                                onToggle = { onUpdateSettings { it.copy(ambientOledShift = !it.ambientOledShift) } }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Local Weather Display (Open-Meteo)",
                                enabled = settings.ambientWeatherEnabled,
                                onToggle = { onUpdateSettings { it.copy(ambientWeatherEnabled = !it.ambientWeatherEnabled) } }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Overhead Aircraft Audio Chime",
                                enabled = settings.ambientAudioAlert,
                                onToggle = { onUpdateSettings { it.copy(ambientAudioAlert = !it.ambientAudioAlert) } }
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Ambient Screen Brightness",
                                value = "${(settings.screenBrightness * 100).roundToInt()}%",
                                onDecrement = { onUpdateSettings { it.copy(screenBrightness = (it.screenBrightness - 0.1f).coerceAtLeast(0.35f)) } },
                                onIncrement = { onUpdateSettings { it.copy(screenBrightness = (it.screenBrightness + 0.1f).coerceAtMost(1.0f)) } }
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Animation Intensity",
                                value = String.format("%.2fx", settings.animationIntensity),
                                onDecrement = { onUpdateSettings { it.copy(animationIntensity = (it.animationIntensity - 0.25f).coerceAtLeast(0.25f)) } },
                                onIncrement = { onUpdateSettings { it.copy(animationIntensity = (it.animationIntensity + 0.25f).coerceAtMost(1.5f)) } }
                            )
                        }
                    }

                    SettingsTab.DATA -> {
                        item { SectionHeader("ADS-B Data & Hardware Performance") }
                        item {
                            SettingActionRow(
                                title = "ADS-B Data Provider",
                                value = settings.dataProvider.label,
                                subtitle = settings.dataProvider.description,
                                onClick = { onUpdateSettings { it.copy(dataProvider = nextEnum(it.dataProvider)) } }
                            )
                        }
                        if (settings.dataProvider == DataProviderMode.LOCAL_RECEIVER) {
                            item {
                                TextInputSettingRow(
                                    label = "Local readsb / dump1090 JSON URL",
                                    value = settings.localReceiverUrl,
                                    onSave = { url -> onUpdateSettings { it.copy(localReceiverUrl = url) } }
                                )
                            }
                        }
                        if (settings.dataProvider == DataProviderMode.AIRPLANES_LIVE) {
                            item {
                                TextInputSettingRow(
                                    label = "airplanes.live Optional API Key",
                                    value = settings.airplanesLiveApiKey,
                                    onSave = { key -> onUpdateSettings { it.copy(airplanesLiveApiKey = key) } }
                                )
                            }
                        }
                        item {
                            SettingStepperRow(
                                title = "Data Refresh Interval",
                                value = "${settings.refreshIntervalSeconds}s",
                                onDecrement = { onUpdateSettings { it.copy(refreshIntervalSeconds = (it.refreshIntervalSeconds - 2).coerceAtLeast(5)) } },
                                onIncrement = { onUpdateSettings { it.copy(refreshIntervalSeconds = (it.refreshIntervalSeconds + 2).coerceAtMost(60)) } }
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Lighting Theme",
                                value = settings.themeMode.label,
                                onClick = { onUpdateSettings { it.copy(themeMode = nextEnum(it.themeMode)) } }
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Graphics Quality",
                                value = settings.graphicsQuality.label,
                                onClick = { onUpdateSettings { it.copy(graphicsQuality = nextEnum(it.graphicsQuality)) } }
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Target Frame Rate",
                                value = "${settings.targetFps} FPS",
                                onClick = { onUpdateSettings { it.copy(targetFps = if (it.targetFps == 60) 30 else 60) } }
                            )
                        }
                    }

                    SettingsTab.ABOUT -> {
                        item { SectionHeader("Open Data & Library Attribution") }
                        item {
                            Text(
                                text = """
                                    SkyAbove is 100% free, ad-free, and runs all 3D rendering and flight interpolation locally on your Android TV.

                                    • Live ADS-B Data: adsb.fi Open Data (v3), adsb.lol (v2), The OpenSky Network (CC BY-SA / academic & personal use), and optional local readsb/dump1090 receivers.
                                    • Flight Route Enrichment: ADSBDB (api.adsbdb.com) public open database.
                                    • Weather & Geocoding: Open-Meteo (open-meteo.com, CC BY 4.0).
                                    • Map Rendering: MapLibre Native Android SDK (BSD-2-Clause).
                                    • Map Tiles: OpenFreeMap & OpenStreetMap contributors (ODbL); Satellite tiles © Esri, Maxar, Earthstar Geographics.
                                    • 3D Terrain Elevation: USGS 3DEP & Global DEM via AWS Open Data Terrain Tiles (Terrarium, public domain / open data).
                                    • 3D Aircraft Models: Procedurally generated on-device via OpenGL ES 3.0.
                                """.trimIndent(),
                                color = SkyColors.TextSecondary,
                                fontSize = 14.sp,
                                lineHeight = 22.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        color = SkyColors.AmberGlow,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.6.sp,
        fontFamily = FontFamily.Monospace,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
    )
}

@Composable
private fun SettingActionRow(
    title: String,
    value: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x990F1E36),
            focusedContainerColor = Color(0xFF1A3558),
            contentColor = SkyColors.TextPrimary,
            focusedContentColor = SkyColors.TextPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(border = BorderStroke(1.dp, SkyColors.GlassBorder), shape = RoundedCornerShape(12.dp)),
            focusedBorder = Border(border = BorderStroke(2.dp, SkyColors.CyanAccent), shape = RoundedCornerShape(12.dp))
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = SkyColors.TextPrimary)
                if (subtitle != null) {
                    Text(text = subtitle, fontSize = 12.sp, color = SkyColors.TextSecondary)
                }
            }
            Text(
                text = value,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = SkyColors.CyanGlow
            )
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    SettingActionRow(
        title = title,
        value = if (enabled) "ON" else "OFF",
        onClick = onToggle
    )
}

@Composable
private fun SettingStepperRow(
    title: String,
    value: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x990F1E36), RoundedCornerShape(12.dp))
            .border(1.dp, SkyColors.GlassBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = SkyColors.TextPrimary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SmallStepButton("−", onDecrement)
            Text(
                text = value,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = SkyColors.CyanGlow,
                modifier = Modifier.width(105.dp)
            )
            SmallStepButton("+", onIncrement)
        }
    }
}

@Composable
private fun SmallStepButton(symbol: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF172A46),
            focusedContainerColor = SkyColors.CyanAccent,
            contentColor = SkyColors.TextPrimary,
            focusedContentColor = SkyColors.DeepSpace
        )
    ) {
        Text(
            text = symbol,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun LocationSearchRow(
    loading: Boolean,
    onSearch: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .background(Color(0xFF0C182C), RoundedCornerShape(10.dp))
                .border(1.dp, SkyColors.GlassBorder, RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            if (query.isEmpty()) {
                Text("Enter city or postal code (e.g. Seattle, London, 90210)", color = SkyColors.TextMuted, fontSize = 13.sp)
            }
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(color = SkyColors.TextPrimary, fontSize = 14.sp),
                cursorBrush = SolidColor(SkyColors.CyanAccent),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Surface(
            onClick = { if (query.isNotBlank()) onSearch(query) },
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = SkyColors.CyanAccent.copy(alpha = 0.25f),
                focusedContainerColor = SkyColors.CyanAccent,
                contentColor = SkyColors.CyanGlow,
                focusedContentColor = SkyColors.DeepSpace
            )
        ) {
            Text(
                text = if (loading) "Searching..." else "Search",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun TextInputSettingRow(
    label: String,
    value: String,
    onSave: (String) -> Unit
) {
    var draft by remember(value) { mutableStateOf(value) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = SkyColors.TextSecondary, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(Color(0xFF0C182C), RoundedCornerShape(10.dp))
                    .border(1.dp, SkyColors.GlassBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    textStyle = TextStyle(color = SkyColors.TextPrimary, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(SkyColors.CyanAccent),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Surface(
                onClick = { onSave(draft) },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = SkyColors.CyanAccent.copy(alpha = 0.25f),
                    focusedContainerColor = SkyColors.CyanAccent,
                    contentColor = SkyColors.CyanGlow,
                    focusedContentColor = SkyColors.DeepSpace
                )
            ) {
                Text(
                    text = "Save",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                )
            }
        }
    }
}

private inline fun <reified T : Enum<T>> nextEnum(current: T): T {
    val vals = enumValues<T>()
    return vals[(current.ordinal + 1) % vals.size]
}
