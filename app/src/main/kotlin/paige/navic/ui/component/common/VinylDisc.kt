/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.common

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.exp

private const val RECORD_DEGREES_PER_SECOND = 60f // 10 rpm; real 33⅓ rpm looks frantic on a phone
private const val SPIN_UP_SECONDS = .45f
private const val SPIN_DOWN_SECONDS = 1.1f
private const val LABEL_FRACTION = .19f

/** Moves the platter speed toward [target], quicker to start than to coast to a stop. */
internal fun vinylVelocity(current: Float, target: Float, seconds: Float): Float {
	val tau = if (target > current) SPIN_UP_SECONDS else SPIN_DOWN_SECONDS
	val next = current + (target - current) * (1f - exp(-seconds / tau))
	return if (target == 0f && next < 1f) 0f else next
}

/** A record drawn in code, with the cover art as its centre label. */
@Composable
fun VinylDisc(
	coverArtId: String?,
	spinning: Boolean,
	modifier: Modifier = Modifier,
	onClick: (() -> Unit)? = null
) {
	val context = LocalContext.current
	val animationsOff = remember {
		Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
	}
	var angle by remember { mutableFloatStateOf(0f) }
	var velocity by remember { mutableFloatStateOf(0f) }

	LaunchedEffect(spinning, animationsOff) {
		if (animationsOff) return@LaunchedEffect
		val target = if (spinning) RECORD_DEGREES_PER_SECOND else 0f
		var last = -1L
		while (spinning || velocity > 0f) {
			withFrameNanos { now ->
				val seconds = if (last < 0) 0f else (now - last) / 1_000_000_000f
				last = now
				velocity = vinylVelocity(velocity, target, seconds)
				angle = (angle + velocity * seconds) % 360f
			}
		}
	}

	Box(
		modifier = modifier
			.aspectRatio(1f)
			.shadow(12.dp, CircleShape)
			.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
		contentAlignment = Alignment.Center
	) {
		Box(
			modifier = Modifier
				.fillMaxSize()
				.graphicsLayer { rotationZ = angle },
			contentAlignment = Alignment.Center
		) {
			Canvas(Modifier.fillMaxSize()) {
				val radius = size.minDimension / 2
				drawCircle(Color(0xFF111111), radius)
				val labelRadius = radius * LABEL_FRACTION
				var r = labelRadius * 1.12f
				var groove = 0
				while (r < radius * .97f) {
					val alpha = if (groove % 23 == 0) .0f else .035f + (groove * 37 % 11) / 220f
					drawCircle(Color.White.copy(alpha = alpha), r, style = Stroke(.6.dp.toPx()))
					r += 1.5.dp.toPx()
					groove++
				}
				// Uneven arcs give the spin something visible to carry round.
				for (i in 0 until 6) {
					val arcRadius = radius * (.5f + i * .08f)
					drawArc(
						color = Color.White.copy(alpha = .05f),
						startAngle = i * 67f,
						sweepAngle = 40f + i * 9f,
						useCenter = false,
						topLeft = center.copy(x = center.x - arcRadius, y = center.y - arcRadius),
						size = Size(arcRadius * 2, arcRadius * 2),
						style = Stroke(2.dp.toPx())
					)
				}
				drawCircle(Color(0xFF050505), labelRadius * 1.06f)
			}
			CoverArt(
				coverArtId = coverArtId,
				modifier = Modifier.fillMaxWidth(LABEL_FRACTION * 2),
				shape = CircleShape,
				crossfadeMs = 0
			)
		}
		// The light stays still while the record turns under it.
		Canvas(Modifier.fillMaxSize()) {
			val radius = size.minDimension / 2
			drawCircle(
				brush = Brush.sweepGradient(
					0f to Color.Transparent,
					.1f to Color.White.copy(alpha = .13f),
					.2f to Color.Transparent,
					.6f to Color.Transparent,
					.7f to Color.White.copy(alpha = .1f),
					.8f to Color.Transparent,
					1f to Color.Transparent
				),
				radius = radius
			)
			drawCircle(Color.White.copy(alpha = .12f), radius - .5.dp.toPx(), style = Stroke(1.dp.toPx()))
			drawCircle(Color(0xFFE8E8E8), radius * .025f)
		}
	}
}
