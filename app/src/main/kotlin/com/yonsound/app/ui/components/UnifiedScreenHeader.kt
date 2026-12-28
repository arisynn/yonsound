package com.yonsound.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yonsound.app.ui.theme.DualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette

/**
 * Unified Blue Mist top header shared across Beranda, Pustaka, Search, and Pengaturan.
 *
 * Visual motif:
 * - Echoes `playingscreen.jpg`'s left-edge curved tab: when [onBack] is provided, renders a
 *   flush left-edge rounded Blue Mist back capsule; otherwise renders a subtle left-edge Blue Mist
 *   accent bar + generous `20.dp` title alignment.
 * - Identical height (`min 46.dp`), baseline rhythm, optional muted [subtitle], and uniform
 *   `38.dp` circular action orbs via [UnifiedHeaderActionOrb].
 */
@Composable
internal fun UnifiedBlueMistHeader(
    title: String? = null,
    subtitle: String? = null,
    compactHeight: Boolean = false,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    titleContent: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val strings = LocalYonsoundStrings.current
    val palette = rememberGlassPalette()
    val primary = MaterialTheme.colorScheme.primary

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                end = 18.dp,
                top = if (compactHeight) 3.dp else 6.dp,
                bottom = if (compactHeight) 3.dp else 6.dp
            )
            .heightIn(min = if (compactHeight) 38.dp else 46.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (onBack != null) {
                val backInteraction = remember { MutableInteractionSource() }
                val tabShape = RoundedCornerShape(topEnd = 26.dp, bottomEnd = 26.dp)
                Box(
                    modifier = Modifier
                        .pressBounceScale(backInteraction, pressedScale = 0.91f)
                        .clip(tabShape)
                        .background(primary.copy(alpha = if (palette.isDark) 0.16f else 0.11f))
                        .clickable(
                            interactionSource = backInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = onBack
                        )
                        .padding(start = 12.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .shadow(
                                elevation = 4.dp,
                                shape = CircleShape,
                                ambientColor = primary.copy(alpha = 0.28f),
                                spotColor = primary.copy(alpha = 0.28f)
                            )
                            .clip(CircleShape)
                            .background(primary),
                        contentAlignment = Alignment.Center
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.ArrowBack,
                            active = true,
                            interactionSource = backInteraction,
                            contentDescription = strings.back,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            } else {
                // Subtle flush left-edge Blue Mist curved accent pill + aligned content start
                Box(
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .width(5.dp)
                        .height(if (compactHeight) 22.dp else 26.dp)
                        .clip(RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp))
                        .background(primary.copy(alpha = if (palette.isDark) 0.72f else 0.80f))
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                if (titleContent != null) {
                    titleContent()
                } else if (title != null) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = (-0.2).sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = actions
        )
    }
}

/**
 * Uniform `38.dp` Blue Mist circular header action orb used across all top-level screens.
 */
@Composable
internal fun UnifiedHeaderActionOrb(
    icon: DualStateIcon,
    contentDescription: String,
    onClick: () -> Unit,
    active: Boolean = false,
    emphasized: Boolean = false,
    loading: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val palette = rememberGlassPalette()
    val interaction = remember { MutableInteractionSource() }
    val bgColor = when {
        emphasized -> MaterialTheme.colorScheme.primary
        active -> MaterialTheme.colorScheme.primaryContainer
        else -> palette.fillBase
    }
    val fgColor = when {
        emphasized -> MaterialTheme.colorScheme.onPrimary
        active -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val borderColor = when {
        emphasized -> MaterialTheme.colorScheme.primary
        active -> MaterialTheme.colorScheme.primary.copy(alpha = 0.36f)
        else -> palette.borderColor.copy(alpha = 0.65f)
    }

    PastelClickableSurface(
        onClick = onClick,
        interactionSource = interaction,
        enabled = enabled && !loading,
        shape = CircleShape,
        color = bgColor,
        contentColor = fgColor,
        border = BorderStroke(0.85.dp, borderColor),
        pressedScale = 0.89f,
        hapticOnTap = true,
        modifier = modifier.size(38.dp)
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = if (emphasized) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
            )
        } else {
            PressableDualStateIcon(
                icon = icon,
                active = active || emphasized,
                interactionSource = interaction,
                contentDescription = contentDescription,
                tint = fgColor,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
