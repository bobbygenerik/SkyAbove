package com.skyabove.tv.ui.aircraft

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.skyabove.tv.domain.math.AviationMath
import com.skyabove.tv.domain.model.Aircraft
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.ui.theme.SkyColors

/**
 * D-pad navigable airspace traffic list allowing the user to spotlight and track any
 * nearby aircraft in 3D Airspace, Virtual Sky, Radar, or Live Map.
 */
@Composable
fun AircraftInspectorDrawer(
    aircraft: List<Aircraft>,
    spotlightIcao24: String?,
    settings: AppSettings,
    onSelectAircraft: (String) -> Unit,
    onClose: () -> Unit
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99030710))
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(500.dp)
                .fillMaxHeight()
                .background(Color(0xF0081224))
                .border(1.dp, SkyColors.GlassBorderStrong)
                .padding(horizontal = 28.dp, vertical = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "AIRSPACE TRAFFIC",
                        color = SkyColors.CyanGlow,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp
                    )
                    Text(
                        text = "${aircraft.size} tracked within ${settings.trackingRadiusMiles} mi · Select to spotlight",
                        color = SkyColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Surface(
                    onClick = onClose,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = Color(0xFF162742),
                        focusedContainerColor = SkyColors.CyanAccent,
                        contentColor = SkyColors.TextPrimary,
                        focusedContentColor = SkyColors.DeepSpace
                    ),
                    modifier = if (aircraft.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier
                ) {
                    Text(
                        text = "Close",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            if (aircraft.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No aircraft matching current filters.",
                        color = SkyColors.TextSecondary,
                        fontSize = 15.sp
                    )
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(aircraft, key = { _, ac -> ac.icao24 }) { idx, ac ->
                        val isSpot = ac.icao24 == spotlightIcao24
                        Surface(
                            onClick = {
                                onSelectAircraft(ac.icao24)
                                onClose()
                            },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = if (isSpot) Color(0xFF1C273A) else Color(0xAA0E1B31),
                                focusedContainerColor = Color(0xFF1A3558),
                                contentColor = SkyColors.TextPrimary,
                                focusedContentColor = SkyColors.TextPrimary
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(
                                    border = BorderStroke(1.dp, if (isSpot) SkyColors.AmberAccent else SkyColors.GlassBorder),
                                    shape = RoundedCornerShape(12.dp)
                                ),
                                focusedBorder = Border(
                                    border = BorderStroke(2.dp, SkyColors.CyanAccent),
                                    shape = RoundedCornerShape(12.dp)
                                )
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${ac.displayIdentifier}  ${ac.routeSummary ?: ""}",
                                        color = if (isSpot) SkyColors.AmberGlow else SkyColors.TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                    Text(
                                        text = "${AviationMath.formatDistance(ac.distanceNm, settings.distanceUnit)} ${AviationMath.cardinalDirection(ac.bearingDeg)}",
                                        color = SkyColors.CyanGlow,
                                        fontSize = 13.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = listOfNotNull(
                                        ac.airlineName,
                                        ac.aircraftModel ?: ac.aircraftTypeCode,
                                        ac.category.displayName
                                    ).joinToString(" · "),
                                    color = SkyColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "ALT ${AviationMath.formatAltitude(ac.effectiveAltitudeFt, settings.altitudeUnit)} · " +
                                        "SPD ${AviationMath.formatSpeed(ac.groundSpeedKt, settings.speedUnit)} · " +
                                        "${ac.climbStatus.symbol} ${AviationMath.formatVerticalSpeed(ac.verticalSpeedFpm, settings.altitudeUnit)} · " +
                                        ac.dataQuality.label,
                                    color = SkyColors.TextMuted,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
