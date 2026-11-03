/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.common

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/** One translucent hill layer. Lengths are in dp, speed in dp per second. */
internal data class WaveLayer(
	val wavelength: Float,
	val speed: Float,
	val phase: Float,
	val height: Float
)

// Tuned against a One UI 9 screen recording: hills about 100dp wide, drifting right at about 80dp/s.
internal val WaveLayers = listOf(
	WaveLayer(wavelength = 210f, speed = 42f, phase = 2.1f, height = .8f),
	WaveLayer(wavelength = 150f, speed = 62f, phase = .4f, height = 1f),
	WaveLayer(wavelength = 120f, speed = 80f, phase = 4.2f, height = .85f),
	WaveLayer(wavelength = 95f, speed = 70f, phase = 5.5f, height = .6f)
)

private const val MaxWaveHeightDp = 16f
private const val FullWaveWidthDp = 120f

/**
 * Height of a layer as a 0..1 fraction of the tallest wave. It reaches zero at both ends of
 * the played section, and shrinks as that section gets short.
 */
internal fun waveFraction(layer: WaveLayer, x: Float, playedWidth: Float, seconds: Float): Float {
	if (playedWidth <= 0f || x <= 0f || x >= playedWidth) return 0f
	val angle = 2f * PI.toFloat() * (x - layer.speed * seconds) / layer.wavelength + layer.phase
	val hills = ((sin(angle) + .5f * sin(1.7f * angle + 1.3f) + 1.5f) / 3f).pow(1.2f)
	val taper = sin(PI.toFloat() * x / playedWidth).pow(.9f)
	return hills * taper * layer.height * (playedWidth / FullWaveWidthDp).coerceAtMost(1f)
}

/** A thick bar with flowing translucent waves over the played section and a glowing ring thumb. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaveSlider(
	state: SliderState,
	onValueChange: (Float) -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	playing: Boolean = true,
	color: Color = MaterialTheme.colorScheme.primary,
	accentColor: Color = MaterialTheme.colorScheme.tertiary,
	trackColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = .3f)
) {
	val barColor by animateColorAsState(color, tween(600))
	val accent by animateColorAsState(accentColor, tween(600))
	val interactionSource = remember { MutableInteractionSource() }

	Slider(
		state = state,
		onValueChange = onValueChange,
		modifier = modifier,
		enabled = enabled,
		interactionSource = interactionSource,
		thumb = { WaveThumb(barColor) },
		track = { sliderState ->
			WaveTrack(sliderState, playing, barColor, accent, trackColor)
		}
	)
}

@Composable
private fun WaveThumb(color: Color) {
	Canvas(Modifier.size(16.dp)) {
		val glowRadius = 17.dp.toPx()
		drawCircle(
			brush = Brush.radialGradient(
				0f to color.copy(alpha = .7f),
				.45f to color.copy(alpha = .45f),
				1f to Color.Transparent,
				center = center,
				radius = glowRadius
			),
			radius = glowRadius
		)
		drawCircle(Color.White, radius = 8.dp.toPx())
		drawCircle(color, radius = 6.dp.toPx())
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WaveTrack(
	sliderState: SliderState,
	playing: Boolean,
	color: Color,
	accent: Color,
	trackColor: Color
) {
	val context = LocalContext.current
	val animationsOff = remember {
		Settings.Global.getFloat(
			context.contentResolver,
			Settings.Global.ANIMATOR_DURATION_SCALE,
			1f
		) == 0f
	}
	var seconds by remember { mutableFloatStateOf(0f) }
	val amplitude by animateFloatAsState(if (playing) 1f else 0f, tween(500))

	LaunchedEffect(playing, animationsOff) {
		if (!playing || animationsOff) return@LaunchedEffect
		var last = -1L
		while (true) {
			withInfiniteAnimationFrameNanos { now ->
				if (last >= 0) seconds += (now - last) / 1_000_000_000f
				last = now
			}
		}
	}

	val path = remember { Path() }
	val layerColors = remember(color, accent) {
		listOf(
			lerp(color, Color.White, .6f).copy(alpha = .8f),
			color.copy(alpha = .85f),
			accent.copy(alpha = .7f),
			lerp(color, Color.White, .35f).copy(alpha = .75f)
		)
	}

	Canvas(
		Modifier
			.fillMaxWidth()
			.height(44.dp)
	) {
		val barHeight = 5.5.dp.toPx()
		val centerY = size.height / 2f
		val played = sliderState.coercedValueAsFraction * size.width
		val inactiveStart = played + 12.dp.toPx()
		val playedDp = played / density
		val step = 2.dp.toPx()

		if (amplitude > 0f) {
			WaveLayers.forEachIndexed { index, layer ->
				path.reset()
				path.moveTo(0f, centerY)
				var x = 0f
				while (x < played) {
					val height = waveFraction(layer, x / density, playedDp, seconds)
					path.lineTo(x, centerY - height * amplitude * MaxWaveHeightDp.dp.toPx())
					x += step
				}
				path.lineTo(played, centerY)
				path.close()
				drawPath(path, layerColors[index])
			}
		}

		if (inactiveStart < size.width) {
			drawLine(
				color = trackColor,
				start = Offset(inactiveStart, centerY),
				end = Offset(size.width, centerY),
				strokeWidth = barHeight,
				cap = StrokeCap.Round
			)
		}
		if (played > 0f) {
			drawLine(
				color = color,
				start = Offset(0f, centerY),
				end = Offset(played, centerY),
				strokeWidth = barHeight,
				cap = StrokeCap.Round
			)
		}
	}
}
