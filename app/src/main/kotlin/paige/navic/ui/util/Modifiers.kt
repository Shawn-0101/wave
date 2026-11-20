/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.util

import kotlin.math.roundToInt
import androidx.compose.animation.core.FastOutSlowInEasing
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import android.os.SystemClock
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

@Composable
fun Modifier.shimmerLoading(
	durationMillis: Int = 1100,
): Modifier {
	val transition = rememberInfiniteTransition(label = "")

	val translateAnimation by transition.animateFloat(
		initialValue = -200f,
		targetValue = 600f,
		animationSpec = infiniteRepeatable(
			animation = tween(
				durationMillis = durationMillis,
				easing = LinearEasing,
			),
			repeatMode = RepeatMode.Restart,
		),
		label = "",
	)

	return drawBehind {
		drawRect(
			brush = Brush.linearGradient(
				colors = listOf(
					Color.LightGray.copy(alpha = 0.1f),
					Color.LightGray.copy(alpha = 0.2f),
					Color.LightGray.copy(alpha = 0.1f),
				),
				start = Offset(x = translateAnimation, y = translateAnimation),
				end = Offset(x = translateAnimation + 200f, y = translateAnimation + 200f),
			)
		)
	}
}

/**
 * Shrinks a little while pressed and settles back with a critically damped spring, so a tap feels
 * physical. Pass the same [interactionSource] the clickable uses. Follows the system animation scale.
 */
@Composable
fun Modifier.pressScale(interactionSource: InteractionSource, pressedScale: Float = .96f): Modifier {
	val pressed by interactionSource.collectIsPressedAsState()
	val scale by animateFloatAsState(
		targetValue = if (pressed) pressedScale else 1f,
		animationSpec = spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium),
		label = "pressScale"
	)
	return graphicsLayer {
		scaleX = scale
		scaleY = scale
	}
}

/** Old icon shrinks out as the new one springs in: for a button whose icon changes state (play/pause, download, star). */
fun iconSwap() = ContentTransform(
	targetContentEnter = fadeIn(tween(120)) + scaleIn(spring(dampingRatio = .7f, stiffness = Spring.StiffnessMedium), initialScale = .5f),
	initialContentExit = fadeOut(tween(90)) + scaleOut(tween(90), targetScale = .5f),
	sizeTransform = SizeTransform(clip = false)
)

/** Remembers when a screen first appeared, so only its opening rows animate in (see [entrance]). */
class Entrance internal constructor(val startedAt: Long)

@Composable
fun rememberEntrance() = remember { Entrance(SystemClock.uptimeMillis()) }

/**
 * Rows on screen when a page opens rise and fade in one after another; rows that arrive later by
 * scrolling just appear, so scrolling stays calm.
 */
@Composable
fun Modifier.entrance(entrance: Entrance, index: Int): Modifier {
	val progress = remember {
		val animate = index < 12 && SystemClock.uptimeMillis() - entrance.startedAt < 500
		Animatable(if (animate) 0f else 1f)
	}
	LaunchedEffect(progress) {
		if (progress.value < 1f) {
			delay(index * 30L)
			progress.animateTo(1f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow))
		}
	}
	return graphicsLayer {
		alpha = progress.value
		translationY = (1f - progress.value) * 12.dp.toPx()
	}
}

/** Counts up from 0 to [target] once (and to each new value), so a total reads as tallied, not dumped. */
@Composable
fun countUp(target: Int): Int {
	val shown = remember { Animatable(0f) }
	LaunchedEffect(target) { shown.animateTo(target.toFloat(), tween(900, easing = FastOutSlowInEasing)) }
	return shown.value.roundToInt()
}
