package com.soundflow.remote.ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Clean borderless tonal surface used across SoundFlow Visual Identity 3.0.
 */
@Composable
fun FluidSurface(
    modifier: Modifier = Modifier,
    radius: Dp = 18.dp,
    containerColor: Color = StudioColors.Glass,
    rimColor: Color = Color.Transparent,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(containerColor, shape)
            .then(
                if (rimColor.alpha > 0f) Modifier.border(0.5.dp, rimColor, shape)
                else Modifier,
            ),
        content = content,
    )
}

/**
 * Simplified low-noise tonal surface retained for compatibility across screens.
 */
@Composable
fun MachinedSurface(
    modifier: Modifier = Modifier,
    outerRadius: Dp = 16.dp,
    containerColor: Color = StudioColors.Strip,
    borderColor: Color = StudioColors.SubtleRim,
    topHighlight: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(outerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(containerColor, shape)
            .then(
                if (borderColor.alpha > 0f && topHighlight) {
                    Modifier.border(0.5.dp, borderColor, shape)
                } else {
                    Modifier
                },
            ),
        content = content,
    )
}

/**
 * Unified tactile press container using GPU scale transform + optional subtle haptic detent.
 */
@Composable
fun TactilePressContainer(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    pressScale: Float = 0.965f,
    haptic: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressScale else 1f,
        animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
        label = "tactileScale",
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
            ) {
                if (haptic) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            },
        content = content,
    )
}

/**
 * Clean hardware-style status LED dot with restrained radial glow.
 */
@Composable
fun StudioStatusDot(
    color: Color,
    modifier: Modifier = Modifier,
    glowing: Boolean = true,
    size: Dp = 7.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .drawBehind {
                if (glowing) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(color.copy(alpha = 0.45f), Color.Transparent),
                            center = center,
                            radius = this.size.maxDimension * 1.45f,
                        ),
                        radius = this.size.maxDimension * 1.45f,
                    )
                }
            }
            .background(color, CircleShape),
    )
}
