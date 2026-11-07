/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.common

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import paige.navic.ui.util.rememberAlbumAccentForCurrentSong
import kotlin.math.PI
import kotlin.math.sin

private val WAVE_LENGTHS = floatArrayOf(1.3f, .95f, .7f) // in screen widths
private val WAVE_SPEEDS = floatArrayOf(.6f, -.8f, 1.1f) // radians per second
private val WAVE_BASES = floatArrayOf(.74f, .8f, .86f) // fraction of height
private val WAVE_ALPHAS = floatArrayOf(.4f, .5f, .6f)

/**
 * Spectrum value at [x] (0..1 of the width), mirrored with bass in the middle and treble at the
 * edges. [spread] averages neighbouring bands for the softer back layers.
 */
internal fun spectrumAt(bands: FloatArray, x: Float, spread: Int = 0): Float {
	val position = kotlin.math.abs(x - .5f) * 2f * (bands.size - 1)
	val low = position.toInt().coerceIn(0, bands.size - 1)
	val high = (low + 1).coerceAtMost(bands.size - 1)
	fun band(i: Int): Float {
		var sum = 0f
		for (d in -spread..spread) sum += bands[(i + d).coerceIn(0, bands.size - 1)]
		return sum / (2 * spread + 1)
	}
	val t = position - low
	return band(low) * (1f - t) + band(high) * t
}

/** Vertical offset of a layer at [x] (0..1 of the width), from -1 to 1. */
internal fun waveShape(layer: Int, x: Float, seconds: Float): Float {
	val angle = 2f * PI.toFloat() * x / WAVE_LENGTHS[layer] + seconds * WAVE_SPEEDS[layer] + layer * 1.7f
	return .65f * sin(angle) + .35f * sin(1.8f * angle - seconds * .4f)
}

/** Soft blurred waves in the album colours along the bottom, rising and falling with [level]. */
@Composable
fun BackgroundWaves(
	level: () -> Float,
	intensity: () -> Float,
	bands: () -> FloatArray,
	active: Boolean,
	modifier: Modifier = Modifier
) {
	val context = LocalContext.current
	val animationsOff = remember {
		Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
	}
	val accent = rememberAlbumAccentForCurrentSong()
	val main by animateColorAsState(accent?.color ?: MaterialTheme.colorScheme.primary, tween(800))
	val light by animateColorAsState(accent?.accent ?: MaterialTheme.colorScheme.tertiary, tween(800))
	var seconds by remember { mutableFloatStateOf(0f) }

	LaunchedEffect(active, animationsOff) {
		if (!active || animationsOff) return@LaunchedEffect
		var last = -1L
		while (true) {
			withFrameNanos { now ->
				// Energetic songs make the water run faster.
				if (last >= 0) seconds += (now - last) / 1_000_000_000f * (.6f + 1.8f * intensity())
				last = now
			}
		}
	}

	val path = remember { Path() }
	Canvas(
		modifier
			.fillMaxSize()
			.blur(20.dp, BlurredEdgeTreatment.Unbounded)
	) {
		val pulse = level()
		val energy = .55f + .9f * intensity()
		val spectrum = bands()
		val spectrumHeight = 70.dp.toPx() * energy
		val colors = listOf(light, main, lerp(main, Color.Black, .25f))
		val step = 6.dp.toPx()
		for (layer in 0..2) {
			val amplitude = (14.dp.toPx() + 48.dp.toPx() * pulse * energy) * (1f - layer * .18f)
			val base = size.height * WAVE_BASES[layer] - size.height * .1f * pulse * energy
			path.reset()
			path.moveTo(0f, size.height)
			var x = 0f
			while (x <= size.width + step) {
				val fraction = x / size.width
				// Front wave shows every band; back waves carry a softened copy for depth.
				val detail = spectrumAt(spectrum, fraction, spread = (2 - layer) * 2) * (.45f + layer * .3f)
				path.lineTo(x, base + amplitude * waveShape(layer, fraction, seconds) - spectrumHeight * detail)
				x += step
			}
			path.lineTo(size.width, size.height)
			path.close()
			drawPath(
				path,
				Brush.verticalGradient(
					0f to colors[layer].copy(alpha = WAVE_ALPHAS[layer]),
					1f to colors[layer].copy(alpha = WAVE_ALPHAS[layer] * .35f),
					startY = base - amplitude,
					endY = size.height
				)
			)
		}
	}
}
