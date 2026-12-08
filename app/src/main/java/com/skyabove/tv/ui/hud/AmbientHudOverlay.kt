package com.skyabove.tv.ui.hud

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.skyabove.tv.domain.math.AviationMath
import com.skyabove.tv.domain.model.Aircraft
import com.skyabove.tv.domain.model.AircraftCategory
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.domain.model.DataQuality
import com.skyabove.tv.domain.model.DistanceUnit
import com.skyabove.tv.domain.model.WeatherInfo
import com.skyabove.tv.ui.theme.SkyColors
import kotlinx.coroutines.delay
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.cos
import kotlin.math.sin

/**
 * Translucent, overscan-safe ambient display HUD overlay with OLED burn-in protection,
 * live status, clock/date, optional Open-Meteo weather, and closest/spotlighted aircraft telemetry.
 */
@Composable
fun AmbientHudOverlay(
    aircraftCount: Int,
    spotlightAircraft: Aircraft?,
    settings: AppSettings,
    weather: WeatherInfo?,
    providerStatus: String,
    isSimulated: Boolean,
    errorBanner: String?,
    menuVisible: Boolean,
    onToggleMenu: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var tickEpochSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L)
            tickEpochSec = System.currentTimeMillis() / 1000L
        }
    }

    // Subtle OLED burn-in protection: slow 5-minute sinusoidal pixel shift (±6dp)
    val shiftX = if (settings.ambientOledShift) (sin(tickEpochSec * 0.0209) * 6.0).dp else 0.dp
    val shiftY = if (settings.ambientOledShift) (cos(tickEpochSec * 0.0157) * 5.0).dp else 0.dp

    val now = remember(tickEpochSec) { ZonedDateTime.now() }
    val timeStr = remember(tickEpochSec) { now.format(DateTimeFormatter.ofPattern("HH:mm")) }
    val dateStr = remember(tickEpochSec) { now.format(DateTimeFormatter.ofPattern("EEE, MMM d")) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 42.dp, vertical = 28.dp) // TV overscan safe margins
            .offset(x = shiftX, y = shiftY)
    ) {
        // TOP-LEFT: Brand + Live Count + Data Source Pill
        if (!menuVisible) {
            Column(modifier = Modifier.align(Alignment.TopStart)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(SkyColors.GlassPanel, RoundedCornerShape(14.dp))
                        .border(1.dp, SkyColors.GlassBorder, RoundedCornerShape(14.dp))
                        .clickable { onToggleMenu() }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    val dotColor = when {
                        errorBanner != null -> SkyColors.CoralMilitary
                        isSimulated -> SkyColors.AmberAccent
                        else -> SkyColors.EmeraldLive
                    }
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .background(dotColor, CircleShape)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "SKYABOVE",
                        color = SkyColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.5.sp
                    )
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = "$aircraftCount AIRCRAFT",
                        color = SkyColors.CyanGlow,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!settings.ambientMinimalist) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "· $providerStatus",
                            color = SkyColors.TextSecondary,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                if (errorBanner != null && !settings.ambientMinimalist) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = errorBanner,
                        color = SkyColors.AmberGlow,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .background(Color(0xCC241208), RoundedCornerShape(8.dp))
                            .border(1.dp, SkyColors.AmberAccent.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // TOP-RIGHT: Clock, Date & Optional Weather
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.align(Alignment.TopEnd)
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .background(SkyColors.GlassPanel, RoundedCornerShape(14.dp))
                    .border(1.dp, SkyColors.GlassBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = timeStr,
                    color = SkyColors.TextPrimary,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Light,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = dateStr.uppercase(),
                    color = SkyColors.TextSecondary,
                    fontSize = 12.sp,
                    letterSpacing = 1.4.sp
                )
                if (settings.ambientWeatherEnabled && weather != null && !settings.ambientMinimalist) {
                    Spacer(Modifier.height(4.dp))
                    val imperial = settings.distanceUnit == DistanceUnit.MILES
                    Text(
                        text = "${weather.temperatureDisplay(imperial)} · ${weather.conditionText} · Wind ${weather.windDisplay(settings.speedUnit)}",
                        color = SkyColors.CyanGlow,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // BOTTOM-LEFT: Closest / Spotlighted Aircraft Telemetry Panel
        if (spotlightAircraft != null) {
            if (settings.ambientMinimalist) {
                MinimalSpotlightTicker(
                    ac = spotlightAircraft,
                    settings = settings,
                    modifier = Modifier.align(Alignment.BottomStart)
                )
            } else {
                SpotlightAircraftCard(
                    ac = spotlightAircraft,
                    settings = settings,
                    modifier = Modifier.align(Alignment.BottomStart)
                )
            }
        }

        // BOTTOM-RIGHT: Subtle remote hint
        if (!settings.ambientMinimalist && !menuVisible) {
            Text(
                text = "MENU / BACK: Controls · D-PAD: Pan & Zoom",
                color = SkyColors.TextMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 4.dp)
            )
        }
    }
}

@Composable
private fun MinimalSpotlightTicker(
    ac: Aircraft,
    settings: AppSettings,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .background(SkyColors.GlassPanel, RoundedCornerShape(12.dp))
            .border(1.dp, SkyColors.GlassBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = ac.displayIdentifier,
            color = SkyColors.AmberGlow,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
        ac.routeSummary?.let {
            Spacer(Modifier.width(10.dp))
            Text(text = it, color = SkyColors.CyanGlow, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = "${AviationMath.formatAltitude(ac.effectiveAltitudeFt, settings.altitudeUnit)} · ${AviationMath.formatDistance(ac.distanceNm, settings.distanceUnit)}",
            color = SkyColors.TextSecondary,
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun SpotlightAircraftCard(
    ac: Aircraft,
    settings: AppSettings,
    modifier: Modifier = Modifier
) {
    val categoryColor = when (ac.category) {
        AircraftCategory.MILITARY -> SkyColors.CoralMilitary
        AircraftCategory.CARGO -> SkyColors.AmberAccent
        AircraftCategory.HELICOPTER -> SkyColors.EmeraldLive
        AircraftCategory.PRIVATE -> SkyColors.VioletHighAlt
        else -> SkyColors.CyanAccent
    }
    val qualityColor = when (ac.dataQuality) {
        DataQuality.LIVE -> SkyColors.EmeraldLive
        DataQuality.ESTIMATED -> SkyColors.AmberAccent
        DataQuality.STALE -> SkyColors.CoralMilitary
    }

    Column(
        modifier = modifier
            .width(420.dp)
            .background(SkyColors.GlassPanel, RoundedCornerShape(16.dp))
            .border(1.dp, SkyColors.GlassBorderStrong, RoundedCornerShape(16.dp))
            .padding(18.dp)
    ) {
        // Header: Flight / Callsign + Category + Quality Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = ac.displayIdentifier,
                    color = SkyColors.AmberGlow,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = ac.category.displayName.uppercase(),
                    color = categoryColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .background(categoryColor.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            Text(
                text = ac.dataQuality.label,
                color = qualityColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .background(qualityColor.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }

        // Airline & Aircraft Model / Registration
        val subtitle = listOfNotNull(
            ac.airlineName,
            ac.aircraftModel ?: ac.aircraftTypeCode,
            ac.registration
        ).joinToString(" · ").ifBlank { "Aircraft details unavailable" }

        Text(
            text = subtitle,
            color = SkyColors.TextSecondary,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 4.dp)
        )

        // Route (Origin -> Destination) — never fabricated
        if (ac.originAirport != null || ac.destinationAirport != null) {
            Spacer(Modifier.height(8.dp))
            val origLabel = ac.originAirport?.let {
                "${it.displayCode}${it.city?.let { c -> " ($c)" } ?: ""}"
            } ?: "Unknown"
            val destLabel = ac.destinationAirport?.let {
                "${it.displayCode}${it.city?.let { c -> " ($c)" } ?: ""}"
            } ?: "Unknown"
            Text(
                text = "$origLabel  →  $destLabel",
                color = SkyColors.CyanGlow,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace
            )
        }

        Spacer(Modifier.height(12.dp))

        // Telemetry Grid Row 1: Altitude, Ground Speed, Vertical Speed
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TelemetryCell(
                label = "ALTITUDE",
                value = AviationMath.formatAltitude(ac.effectiveAltitudeFt, settings.altitudeUnit)
            )
            TelemetryCell(
                label = "SPEED",
                value = AviationMath.formatSpeed(ac.groundSpeedKt, settings.speedUnit)
            )
            TelemetryCell(
                label = "VERTICAL",
                value = "${ac.climbStatus.symbol} ${AviationMath.formatVerticalSpeed(ac.verticalSpeedFpm, settings.altitudeUnit)}"
            )
        }

        Spacer(Modifier.height(10.dp))

        // Telemetry Grid Row 2: Distance, Bearing / Heading, Closest Approach ETA
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TelemetryCell(
                label = "DISTANCE",
                value = "${AviationMath.formatDistance(ac.distanceNm, settings.distanceUnit)} ${AviationMath.cardinalDirection(ac.bearingDeg)}"
            )
            TelemetryCell(
                label = "HDG / BRG",
                value = "${ac.headingDeg?.let { "%03d°".format(it.toInt()) } ?: "—"} / %03d°".format(ac.bearingDeg.toInt())
            )
            TelemetryCell(
                label = "CLOSEST ETA",
                value = AviationMath.formatEta(ac.estimatedClosestApproachSec)
            )
        }
    }
}

@Composable
private fun TelemetryCell(label: String, value: String) {
    Column {
        Text(
            text = label,
            color = SkyColors.TextMuted,
            fontSize = 10.sp,
            letterSpacing = 1.sp,
            fontFamily = FontFamily.Monospace
        )
        Text(
            text = value,
            color = SkyColors.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace
        )
    }
}
