package com.skyabove.tv.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.skyabove.tv.domain.model.VisualizationMode
import com.skyabove.tv.ui.theme.SkyColors

/**
 * Auto-hiding translucent TV navigation bar for switching visualization modes,
 * opening the live aircraft inspector, toggling minimalist ambient mode, and opening Settings.
 */
@Composable
fun TopModeBar(
    visible: Boolean,
    activeMode: VisualizationMode,
    minimalist: Boolean,
    onSelectMode: (VisualizationMode) -> Unit,
    onOpenAircraftList: () -> Unit,
    onToggleMinimalist: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(visible) {
        if (visible) {
            runCatching { firstFocus.requestFocus() }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .padding(top = 24.dp)
                .background(Color(0xE6081224), RoundedCornerShape(18.dp))
                .border(1.dp, SkyColors.GlassBorderStrong, RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            VisualizationMode.entries.forEachIndexed { idx, mode ->
                NavPill(
                    label = mode.shortLabel,
                    selected = mode == activeMode,
                    onClick = { onSelectMode(mode) },
                    modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier
                )
            }

            Spacer(Modifier.width(8.dp))

            NavPill(
                label = "Flights",
                selected = false,
                onClick = onOpenAircraftList
            )
            NavPill(
                label = if (minimalist) "Full HUD" else "Minimal",
                selected = minimalist,
                onClick = onToggleMinimalist
            )
            NavPill(
                label = "Settings",
                selected = false,
                onClick = onOpenSettings
            )
        }
    }
}

@Composable
private fun NavPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) SkyColors.CyanAccent.copy(alpha = 0.24f) else Color(0x66132238),
            focusedContainerColor = SkyColors.CyanAccent,
            contentColor = if (selected) SkyColors.CyanGlow else SkyColors.TextPrimary,
            focusedContentColor = SkyColors.DeepSpace
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selected) SkyColors.CyanAccent else SkyColors.GlassBorder
                ),
                shape = RoundedCornerShape(12.dp)
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, SkyColors.AmberGlow),
                shape = RoundedCornerShape(12.dp)
            )
        ),
        modifier = modifier
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
        )
    }
}
