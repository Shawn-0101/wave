/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.common

import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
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
import kotlin.math.abs
import kotlin.math.exp

internal const val RECORD_DEGREES_PER_SECOND = 60f // 10 rpm; real 33⅓ rpm looks frantic on a phone
private const val SPIN_UP_SECONDS = .45f
private const val SPIN_DOWN_SECONDS = 1.1f
private const val LABEL_FRACTION = .19f

/** Moves the platter speed toward [target], quicker to start than to coast to a stop. */
internal fun vinylVelocity(current: Float, target: Float, seconds: Float): Float {
	// Spinning up toward the motor speed is quick; anything faster or backwards coasts down.
	val tau = if (target > current && current >= 0f) SPIN_UP_SECONDS else SPIN_DOWN_SECONDS
	val next = current + (target - current) * (1f - exp(-seconds / tau))
	return if (target == 0f && abs(next) < 1f) 0f else next
}

/** The platter's angle and speed, shared with the deck gestures that can grab it. */
@Stable
class VinylState {
	var angle by mutableFloatStateOf(0f)
	var velocity by mutableFloatStateOf(0f)
	/** True while a finger is on the record; the motor stops driving it. */
	var held by mutableStateOf(false)
}

/** A record drawn in code, with the cover art as its centre label. */
@Composable
fun VinylDisc(
	coverArtId: String?,
	spinning: Boolean,
	modifier: Modifier = Modifier,
	state: VinylState = remember { VinylState() },
	armDown: Boolean = false,
	progress: Float = 0f,
	recordModifier: Modifier = Modifier,
	isPixelated: Boolean = false,
	onClick: (() -> Unit)? = null
) {
	val context = LocalContext.current
	val animationsOff = remember {
		Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
	}
	LaunchedEffect(spinning, animationsOff, state.held) {
		if (animationsOff || state.held) return@LaunchedEffect
		val target = if (spinning) RECORD_DEGREES_PER_SECOND else 0f
		var last = -1L
		while (spinning || state.velocity != 0f) {
			withFrameNanos { now ->
				val seconds = if (last < 0) 0f else (now - last) / 1_000_000_000f
				last = now
				state.velocity = vinylVelocity(state.velocity, target, seconds)
				state.angle = (state.angle + state.velocity * seconds) % 360f
			}
		}
	}

	if (isPixelated) {
		PixelRecord(coverArtId, modifier.aspectRatio(1f).then(recordModifier)) { state.angle }
		return
	}

	Box(modifier = modifier.aspectRatio(1f)) {
	Box(
		// The record can be moved on its own (lifted off and swapped) while the arm stays put.
		modifier = recordModifier
			.fillMaxSize()
			.shadow(12.dp, CircleShape)
			.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
		contentAlignment = Alignment.Center
	) {
		Box(
			modifier = Modifier
				.fillMaxSize()
				.graphicsLayer { rotationZ = state.angle },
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
	Tonearm(down = armDown, progress = progress)
	}
}

/** Where the arm sits, in degrees from pointing straight down: off the record, or on the groove for [progress]. */
internal fun tonearmAngle(down: Boolean, progress: Float): Float =
	if (down) ARM_OUTER_GROOVE + (ARM_INNER_GROOVE - ARM_OUTER_GROOVE) * progress.coerceIn(0f, 1f) else ARM_REST

private const val ARM_REST = -12f
private const val ARM_OUTER_GROOVE = 5f
private const val ARM_INNER_GROOVE = 29f

/**
 * A tonearm pivoting off the top-right corner. Playing swings it over the record and drops the
 * needle on the outer groove; it creeps inward as the song plays, and lifts away on pause.
 */
@Composable
private fun Tonearm(down: Boolean, progress: Float) {
	val angle by animateFloatAsState(
		targetValue = tonearmAngle(down, progress),
		animationSpec = spring(dampingRatio = .8f, stiffness = Spring.StiffnessVeryLow),
		label = "tonearm"
	)
	// Swing first, then set the needle down; lift straight away when stopping.
	val lift by animateFloatAsState(
		targetValue = if (down) 0f else 1f,
		animationSpec = tween(durationMillis = 350, delayMillis = if (down) 450 else 0),
		label = "tonearmLift"
	)
	Canvas(Modifier.fillMaxSize()) {
		val s = size.minDimension
		val pivot = Offset(s * .93f, s * .17f)
		rotate(angle, pivot) {
			translate(pivot.x, pivot.y) {
				// Shadow on the record: further away while the arm is lifted.
				val lifted = Offset(s * .012f, s * .02f) * (.3f + lift)
				translate(lifted.x, lifted.y) { drawTonearm(s, shadow = true) }
				drawTonearm(s, shadow = false)
			}
		}
	}
}

private val chrome = listOf(Color(0xFF6E6E6E), Color(0xFFF4F4F4), Color(0xFFBDBDBD), Color(0xFF5C5C5C))
private val matte = Color(0xFF161616)

/**
 * A chrome tonearm drawn pointing straight down from its pivot at the origin, with the needle at
 * about (0, 0.55) of the record size [s]: counterweight, gimbal, S-shaped tube and headshell.
 */
private fun DrawScope.drawTonearm(s: Float, shadow: Boolean) {
	val shade = Color.Black.copy(alpha = .3f)
	fun chromeAcross(x: Float, width: Float) =
		if (shadow) SolidColor(shade) else Brush.horizontalGradient(chrome, startX = s * (x - width / 2), endX = s * (x + width / 2))
	fun box(x: Float, top: Float, width: Float, bottom: Float, brush: Brush, corner: Float = .006f) =
		drawRoundRect(brush, Offset(s * (x - width / 2), s * top), Size(s * width, s * (bottom - top)), CornerRadius(s * corner))

	// Counterweight: a stub, the chrome weight and its ridged dial.
	box(0f, -.17f, .022f, -.14f, chromeAcross(0f, .022f))
	box(0f, -.145f, .07f, -.07f, chromeAcross(0f, .07f), .01f)
	box(0f, -.078f, .074f, -.058f, if (shadow) SolidColor(shade) else SolidColor(Color(0xFFDADADA)), .004f)
	if (!shadow) for (i in -4..4) {
		val x = s * i * .0075f
		drawLine(Color(0xFF4A4A4A), Offset(x, s * -.076f), Offset(x, s * -.066f), s * .0018f)
	}

	// Gimbal: black housing, side lugs and a chrome cap.
	val lug = if (shadow) SolidColor(shade) else SolidColor(Color(0xFFB59A62))
	box(-.052f, -.012f, .016f, .012f, lug, .003f)
	box(.052f, -.012f, .016f, .012f, lug, .003f)
	drawCircle(if (shadow) shade else matte, s * .047f, Offset.Zero)
	if (!shadow) {
		drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFF9E9E9E), Color(0xFF5A5A5A)), Offset(s * -.008f, s * -.008f), s * .03f), s * .024f, Offset.Zero)
	}
	box(0f, .035f, .03f, .08f, if (shadow) SolidColor(shade) else SolidColor(matte), .008f)

	// The S-shaped tube, shaded to look like polished metal.
	val tube = Path().apply {
		moveTo(0f, s * .075f)
		cubicTo(0f, s * .16f, s * .035f, s * .2f, s * .03f, s * .27f)
		cubicTo(s * .025f, s * .35f, s * -.012f, s * .38f, s * -.012f, s * .44f)
	}
	if (shadow) {
		drawPath(tube, shade, style = Stroke(s * .02f, cap = StrokeCap.Round))
	} else {
		drawPath(tube, Color(0xFF7A7A7A), style = Stroke(s * .02f, cap = StrokeCap.Round))
		drawPath(tube, Color(0xFFD9D9D9), style = Stroke(s * .012f, cap = StrokeCap.Round))
		translate(-s * .003f, 0f) {
			drawPath(tube, Color.White.copy(alpha = .9f), style = Stroke(s * .004f, cap = StrokeCap.Round))
		}
	}

	// Headshell: connector, perforated chrome plate, finger lift and the needle.
	box(-.012f, .435f, .026f, .47f, if (shadow) SolidColor(shade) else SolidColor(matte), .005f)
	rotate(-8f, Offset(s * -.012f, s * .47f)) {
		val left = -.012f - .0275f
		box(-.012f, .468f, .055f, .55f, if (shadow) SolidColor(shade) else SolidColor(matte), .006f)
		box(-.012f, .472f, .047f, .546f, chromeAcross(-.012f, .047f), .004f)
		if (!shadow) for (row in 0 until 6) for (column in 0 until 4) {
			drawCircle(matte, s * .0032f, Offset(s * (left + .012f + column * .0105f), s * (.483f + row * .0105f)))
		}
		drawLine(if (shadow) shade else Color(0xFFBDBDBD), Offset(s * (left + .055f), s * .53f), Offset(s * (left + .075f), s * .545f), s * .005f, StrokeCap.Round)
		drawLine(if (shadow) shade else Color(0xFF2A2A2A), Offset(s * -.012f, s * .546f), Offset(s * -.012f, s * .556f), s * .003f)
	}
}
