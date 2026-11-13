/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.common

import kotlin.math.exp
import paige.navic.playback.exoplayer.impl.playback.AudioLevelMeter
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.State
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import coil3.ImageLoader
import coil3.compose.rememberAsyncImagePainter
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import org.koin.compose.koinInject
import org.koin.core.qualifier.named
import paige.navic.domain.manager.session.SessionManager
import paige.navic.util.PlatformLayerComposable
import paige.navic.util.backwardsCompatibleBlur
import paige.navic.util.disableHardwareIfCucked
import kotlin.math.roundToInt
import coil3.compose.LocalPlatformContext as LocalCoilPlatformContext

private const val FRAME_PERIOD_NS = 24_000_000_000L
private const val TOP_LEFT_PERIOD_NS = 12_000_000_000L
private const val BOT_RIGHT_PERIOD_NS = 20_000_000_000L
private const val LOOP_NS = 120_000_000_000L

private const val ART_SIZE_PX = 256
private const val RENDER_SCALE = 0.25f
private val BLUR_RADIUS = 80.dp

@Composable
fun BlendBackground(
	coverArtId: String?,
	modifier: Modifier = Modifier,
	isPaused: Boolean = false,
	reactiveLevel: (() -> Float)? = null
) {
	var elapsedNanos by remember { mutableLongStateOf(0L) }

	val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
	val isActive = !isPaused && lifecycleState.isAtLeast(Lifecycle.State.STARTED)

	LaunchedEffect(isActive) {
		if (!isActive) return@LaunchedEffect
		var last = androidx.compose.runtime.withFrameNanos { it }
		while (true) {
			androidx.compose.runtime.withFrameNanos { now ->
				elapsedNanos = (elapsedNanos + (now - last)) % LOOP_NS
				last = now
			}
		}
	}

	val saturation = remember {
		ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.5f) })
	}

	PlatformLayerComposable(
		// blur has to wrap the AndroidView, not the content inside it
		modifier = modifier
			.fillMaxSize()
			.graphicsLayer {
				val pulse = reactiveLevel?.invoke() ?: 0f
				scaleX = 1f + .06f * pulse
				scaleY = 1f + .06f * pulse
			}
			.background(MaterialTheme.colorScheme.background)
			.renderAtScale(RENDER_SCALE)
			.backwardsCompatibleBlur(BLUR_RADIUS * RENDER_SCALE)
	) {
		// The next song's colours fade in over the old ones.
		Crossfade(targetState = coverArtId, animationSpec = tween(700), label = "blendCover") { cover ->
		val painter = rememberBlendPainter(cover)
		Box(
			modifier = Modifier
				.fillMaxSize()
				.graphicsLayer {
					compositingStrategy = CompositingStrategy.Offscreen
					colorFilter = saturation
				}
		) {
			Image(
				painter = painter,
				contentDescription = null,
				contentScale = ContentScale.Crop,
				modifier = Modifier.fillMaxSize()
			)
			Box(
				modifier = Modifier
					.fillMaxSize()
					.graphicsLayer {
						rotationZ = -angle(elapsedNanos, FRAME_PERIOD_NS)
					}
			) {
				Box(
					modifier = Modifier
						.fillMaxSize(0.5f)
						.align(Alignment.TopStart)
				) {
					Image(
						painter = painter,
						contentDescription = null,
						contentScale = ContentScale.Crop,
						alignment = Alignment.TopStart,
						modifier = Modifier
							.fillMaxSize()
							.graphicsLayer {
								rotationZ = angle(elapsedNanos, TOP_LEFT_PERIOD_NS)
							}
					)
				}
				Box(
					modifier = Modifier
						.fillMaxSize(0.5f)
						.align(Alignment.BottomEnd)
				) {
					Image(
						painter = painter,
						contentDescription = null,
						contentScale = ContentScale.Crop,
						alignment = Alignment.BottomEnd,
						modifier = Modifier
							.fillMaxSize()
							.graphicsLayer {
								rotationZ = angle(elapsedNanos, BOT_RIGHT_PERIOD_NS)
							}
					)
				}
			}
		}
		}
		Box(
			modifier = Modifier
				.fillMaxSize()
				.graphicsLayer { alpha = 1f - .25f * (reactiveLevel?.invoke() ?: 0f) }
				.background(Color.Black.copy(alpha = 0.4f))
		)
	}
}

@Composable
private fun rememberBlendPainter(coverArtId: String?): Painter {
	val coilPlatformContext = LocalCoilPlatformContext.current
	val staticImageLoader = koinInject<ImageLoader>(named("static"))

	val sessionManager = koinInject<SessionManager>()

	val model = remember(coverArtId, coilPlatformContext) {
		ImageRequest.Builder(coilPlatformContext)
			.disableHardwareIfCucked()
			.data(coverArtId?.let { sessionManager.getCoverArtUrl(it) })
			.size(ART_SIZE_PX, ART_SIZE_PX)
			.memoryCacheKey(coverArtId?.let { "${it}_static_$ART_SIZE_PX" })
			.diskCacheKey(coverArtId)
			.diskCachePolicy(CachePolicy.ENABLED)
			.memoryCachePolicy(CachePolicy.ENABLED)
			.build()
	}

	return rememberAsyncImagePainter(
		model = model,
		imageLoader = staticImageLoader,
		contentScale = ContentScale.Crop
	)

}

/** The music level and intensity, eased frame by frame so motion breathes instead of flickering. */
class AudioMotion {
	val level = mutableFloatStateOf(0f)
	val intensity = mutableFloatStateOf(0f)

	/** Eased frequency bands, bass first. Read during drawing; [level] changes each frame too. */
	val bands = FloatArray(AudioLevelMeter.BANDS)
}

/** Per frame easing for spectrum bands, like the 0.25 smoothing at 30 fps, but frame-rate independent. */
internal fun bandEase(seconds: Float, rising: Boolean): Float =
	1f - exp(-seconds / if (rising) .045f else .12f)

/** How long the level takes to settle after a hit: calm songs drift down, energetic ones snap. */
internal fun followSeconds(intensity: Float): Float = .3f - .25f * intensity.coerceIn(0f, 1f)

/** Hits always land quickly so motion stays on the beat. */
internal fun riseSeconds(intensity: Float): Float = .07f - .04f * intensity.coerceIn(0f, 1f)

@Composable
fun rememberAudioMotion(active: Boolean): AudioMotion {
	val motion = remember { AudioMotion() }
	val heard = remember { FloatArray(2) }
	val heardBands = remember { FloatArray(AudioLevelMeter.BANDS) }
	LaunchedEffect(active) {
		var last = -1L
		while (active || motion.level.floatValue > .001f) {
			withFrameNanos { now ->
				val seconds = if (last < 0) 0f else (now - last) / 1_000_000_000f
				last = now
				AudioLevelMeter.heardAt(System.nanoTime(), heard, heardBands)
				for (i in motion.bands.indices) {
					val target = if (active) heardBands[i] else 0f
					motion.bands[i] += (target - motion.bands[i]) * bandEase(seconds, target > motion.bands[i])
				}
				val intensityTarget = if (active) heard[1] else 0f
				motion.intensity.floatValue +=
					(intensityTarget - motion.intensity.floatValue) * (1f - exp(-seconds / 1.5f))
				val target = if (active) heard[0] else 0f
				val follow = if (target > motion.level.floatValue) {
					riseSeconds(motion.intensity.floatValue)
				} else {
					followSeconds(motion.intensity.floatValue)
				}
				motion.level.floatValue += (target - motion.level.floatValue) * (1f - exp(-seconds / follow))
			}
		}
		motion.level.floatValue = 0f
		motion.bands.fill(0f)
	}
	return motion
}

private fun angle(elapsedNanos: Long, periodNanos: Long): Float =
	(elapsedNanos % periodNanos).toFloat() / periodNanos * 360f

private fun Modifier.renderAtScale(scale: Float): Modifier = layout { measurable, constraints ->
	if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
		val placeable = measurable.measure(constraints)
		return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
	}
	val width = constraints.maxWidth
	val height = constraints.maxHeight
	val placeable = measurable.measure(
		Constraints.fixed(
			(width * scale).roundToInt().coerceAtLeast(1),
			(height * scale).roundToInt().coerceAtLeast(1)
		)
	)
	layout(width, height) {
		placeable.placeWithLayer(0, 0) {
			scaleX = 1f / scale
			scaleY = 1f / scale
			transformOrigin = TransformOrigin(0f, 0f)
		}
	}
}
