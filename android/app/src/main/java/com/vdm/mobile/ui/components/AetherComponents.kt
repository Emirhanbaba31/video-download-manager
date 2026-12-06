package com.vdm.mobile.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vdm.mobile.EngineInitState
import com.vdm.mobile.R
import com.vdm.mobile.data.VdmTab
import com.vdm.mobile.ui.theme.LocalAetherColors

@Composable
fun AetherGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    strong: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = LocalAetherColors.current
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier,
        shape = shape,
        color = if (strong) c.glassStrong else c.glassFill,
        border = BorderStroke(1.dp, c.glassBorder),
        shadowElevation = if (c.isDark) 0.dp else 4.dp
    ) {
        Column(content = content)
    }
}

@Composable
fun AetherWhisperHeader(
    engineState: EngineInitState,
    activeCount: Int,
    modifier: Modifier = Modifier
) {
    val c = LocalAetherColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = painterResource(id = R.drawable.vdm_logo),
                contentDescription = "VDM Logo",
                modifier = Modifier.size(30.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    text = "VDM",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp
                    ),
                    color = c.textPrimary
                )
                Text(
                    text = "Aether Mobile",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted
                )
            }
        }

        val (dotColor, statusText) = when (engineState) {
            is EngineInitState.Initializing -> c.warning to "Motor hazırlanıyor"
            is EngineInitState.Ready -> {
                if (activeCount > 0) c.accent to "$activeCount aktif"
                else c.success to "Hazır"
            }
            is EngineInitState.Failed -> c.danger to "Motor hatası"
        }

        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(c.glassFill)
                .border(1.dp, c.glassBorder, CircleShape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = c.textSecondary
            )
        }
    }
}

@Composable
fun FloatingSpatialDock(
    selectedTab: VdmTab,
    activeQueueCount: Int,
    detectedMediaCount: Int = 0,
    hasAppUpdate: Boolean = false,
    onSelect: (VdmTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalAetherColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = c.dockFill,
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        c.glassBorder.copy(alpha = if (c.isDark) 0.30f else 0.18f),
                        c.glassBorder.copy(alpha = if (c.isDark) 0.10f else 0.08f)
                    )
                )
            ),
            shadowElevation = if (c.isDark) 12.dp else 10.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VdmTab.entries.forEach { tab ->
                    val selected = tab == selectedTab
                    val icon: ImageVector = when (tab) {
                        VdmTab.DOWNLOAD -> Icons.Rounded.Download
                        VdmTab.BROWSER -> Icons.Rounded.Language
                        VdmTab.QUEUE -> Icons.Rounded.Queue
                        VdmTab.LIBRARY -> Icons.Rounded.VideoLibrary
                        VdmTab.SETTINGS -> Icons.Rounded.Tune
                    }
                    val pillBg by animateColorAsState(
                        targetValue = if (selected) c.accent.copy(alpha = if (c.isDark) 0.22f else 0.14f) else Color.Transparent,
                        animationSpec = tween(200),
                        label = "dock_bg"
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) c.accent else c.textSecondary,
                        animationSpec = tween(200),
                        label = "dock_fg"
                    )

                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(pillBg)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onSelect(tab) }
                            .padding(horizontal = if (selected) 12.dp else 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Box {
                            Icon(
                                imageVector = icon,
                                contentDescription = tab.label,
                                tint = contentColor,
                                modifier = Modifier.size(20.dp)
                            )
                            val showDot = (tab == VdmTab.QUEUE && activeQueueCount > 0) ||
                                (tab == VdmTab.BROWSER && detectedMediaCount > 0) ||
                                (tab == VdmTab.SETTINGS && hasAppUpdate)
                            if (showDot) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when (tab) {
                                                VdmTab.BROWSER -> c.success
                                                VdmTab.SETTINGS -> c.warning
                                                else -> c.accent
                                            }
                                        )
                                )
                            }
                        }
                        if (selected) {
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = contentColor,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AetherPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalAetherColors.current
    val bg by animateColorAsState(
        targetValue = if (selected) c.accent else c.glassFill,
        animationSpec = tween(160),
        label = "chip_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) c.onAccent else c.textSecondary,
        animationSpec = tween(160),
        label = "chip_fg"
    )
    val borderColor = if (selected) Color.Transparent else c.glassBorder

    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, borderColor, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = fg,
            maxLines = 1
        )
    }
}

@Composable
fun AetherPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = Icons.Rounded.ArrowDownward
) {
    val c = LocalAetherColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp),
        shape = RoundedCornerShape(18.dp),
        color = if (enabled) c.accent else c.glassFill,
        onClick = onClick,
        enabled = enabled
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 20.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) c.onAccent else c.textMuted,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabled) c.onAccent else c.textMuted
            )
        }
    }
}
