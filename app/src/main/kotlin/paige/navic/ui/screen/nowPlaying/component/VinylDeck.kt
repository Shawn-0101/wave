/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.component

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import paige.navic.playback.MediaPlayer
import paige.navic.playback.exoplayer.impl.playback.SECONDS_PER_TURN
import paige.navic.playback.exoplayer.impl.playback.ScratchTape
import paige.navic.playback.exoplayer.impl.playback.Scratcher
import paige.navic.playback.exoplayer.impl.playback.degreesToFrames
import paige.navic.ui.component.common.RECORD_DEGREES_PER_SECOND
import paige.navic.ui.component.common.VinylState
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot

/** Platter speed that plays the music at its normal speed. */
internal const val PLAYING_DEGREES_PER_SECOND = 360f / SECONDS_PER_TURN
private const val TAP_MAX_MS = 300L
private const val SEEK_EVERY_MS = 90L
private const val FLING_DEGREES_PER_SECOND = 500f
private const val FLING_SETTLE_SECONDS = .15f
private const val TICK_DEGREES = 12f
private const val UNMUTE_AFTER_SEEK_MS = 120L

/** Smallest turn from [from] to [to] degrees, in -180..180, so crossing 0° doesn't jump. */
internal fun turnBetween(from: Float, to: Float): Float {
	var delta = (to - from) % 360f
	if (delta > 180f) delta -= 360f
	if (delta < -180f) delta += 360f
	return delta
}

/** How far through the music [degrees] of platter movement carries. */
internal fun degreesToMs(degrees: Float): Long = (degrees / 360f * SECONDS_PER_TURN * 1000f).toLong()

/** A flicked record's speed one frame later: it settles back to normal speed quickly. */
internal fun flingSpeed(speed: Float, seconds: Float): Float =
	PLAYING_DEGREES_PER_SECOND + (speed - PLAYING_DEGREES_PER_SECOND) * exp(-seconds / FLING_SETTLE_SECONDS)

/**
 * DJ deck gestures on the record:
 * - tap toggles play and pause,
 * - dragging while playing scratches: the music plays at the speed the record moves, backwards too,
 * - a fast flick spins the record and the music with it, then settles back to normal,
 * - dragging while paused moves the position silently,
 * - every few degrees of dragging gives a light tick.
 * Touches outside the round record are left alone so the artwork pager can still swipe.
 */
fun Modifier.vinylDeck(
	state: VinylState,
	player: MediaPlayer,
	scope: CoroutineScope,
	context: Context
): Modifier {
	val scratcher = Scratcher()
	val vibrator = vibratorOf(context)
	var coastJob: Job? = null
	var scratches = 0

	return pointerInput(player) {
		awaitEachGesture {
			val down = awaitFirstDown(requireUnconsumed = false)
			val center = Offset(size.width / 2f, size.height / 2f)
			val radius = minOf(size.width, size.height) / 2f
			fun angleOf(position: Offset) = Math.toDegrees(
				atan2(position.y - center.y, position.x - center.x).toDouble()
			).toFloat()
			if (hypot(down.position.x - center.x, down.position.y - center.y) > radius) return@awaitEachGesture
			down.consume()
			// A flick settles in a fraction of a second; let it hand the music back first.
			if (coastJob?.isActive == true) return@awaitEachGesture

			val playing = !player.uiState.value.isPaused
			val rate = ScratchTape.sampleRate
			var scratching = false
			var grabFrame = 0L
			var grabMs = 0L

			var dragging = false
			var lastAngle = angleOf(down.position)
			var lastTime = down.uptimeMillis
			var turned = 0f
			var sinceTick = 0f
			var speed = 0f // degrees per second, smoothed
			var lastSeek = 0L
			var upTime = down.uptimeMillis

			while (true) {
				val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
				if (!change.pressed) {
					change.consume()
					upTime = change.uptimeMillis
					break
				}
				if (!dragging && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
					dragging = true
					player.setScrubbing(true)
					state.held = true
					state.velocity = 0f
					grabMs = player.positionMs()
					if (playing && rate > 0) {
						scratching = true
						scratches++
						grabFrame = ScratchTape.heardFrame()
						scratcher.start(grabFrame)
						player.setMuted(true)
					}
				}
				if (change.positionChange() != Offset.Zero) change.consume()
				if (!dragging) continue

				val angle = angleOf(change.position)
				val delta = turnBetween(lastAngle, angle)
				val dt = (change.uptimeMillis - lastTime).coerceAtLeast(1L) / 1000f
				lastAngle = angle
				lastTime = change.uptimeMillis
				state.angle = (state.angle + delta) % 360f
				turned += delta
				speed += (delta / dt - speed) * .5f

				sinceTick += abs(delta)
				if (sinceTick >= TICK_DEGREES) {
					sinceTick = 0f
					vibrator?.tick()
				}
				if (scratching) {
					scratcher.moveTo(grabFrame + degreesToFrames(turned, rate))
				} else if (change.uptimeMillis - lastSeek >= SEEK_EVERY_MS) {
					lastSeek = change.uptimeMillis
					player.seekToMs(grabMs + degreesToMs(turned))
				}
			}

			when {
				!dragging -> if (upTime - down.uptimeMillis <= TAP_MAX_MS) player.togglePlay()
				!scratching -> {
					player.seekToMs(grabMs + degreesToMs(turned))
					state.held = false
					player.setScrubbing(false)
				}
				else -> coastJob = scope.launch {
					val scratch = scratches
					// A flick keeps the record turning, quickly settling back to normal speed.
					if (abs(speed) >= FLING_DEGREES_PER_SECOND) {
						var last = -1L
						var flung = speed
						while (abs(flung - PLAYING_DEGREES_PER_SECOND) > 30f) {
							withFrameNanos { now ->
								val seconds = if (last < 0) 0f else (now - last) / 1_000_000_000f
								last = now
								flung = flingSpeed(flung, seconds)
								turned += flung * seconds
								state.angle = (state.angle + flung * seconds) % 360f
								scratcher.moveTo(grabFrame + degreesToFrames(turned, rate))
							}
						}
					}
					val frame = scratcher.stop()
					player.seekToMs(grabMs + ((frame - grabFrame) / rate * 1000).toLong())
					state.velocity = RECORD_DEGREES_PER_SECOND
					state.held = false
					delay(UNMUTE_AFTER_SEEK_MS)
					// Leave the sound off if a new scratch began meanwhile.
					if (scratch == scratches) {
						player.setMuted(false)
						player.setScrubbing(false)
					}
				}
			}
		}
	}
}

private fun vibratorOf(context: Context): Vibrator? =
	if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
		context.getSystemService(VibratorManager::class.java)?.defaultVibrator
	} else {
		@Suppress("DEPRECATION")
		context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
	}?.takeIf { it.hasVibrator() }

/** A short crisp click, like a groove passing under the finger. */
private fun Vibrator.tick() {
	when {
		Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
			areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK) ->
			vibrate(VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, .8f).compose())
		Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
		else -> @Suppress("DEPRECATION") vibrate(8)
	}
}
