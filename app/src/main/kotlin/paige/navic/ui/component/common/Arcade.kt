/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.common

import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import org.koin.compose.koinInject
import org.koin.core.qualifier.named
import paige.navic.domain.manager.session.SessionManager
import paige.navic.ui.theme.ArcadeColors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/** The heights of the columns of blocks, and of the cap over each one, from 0 to 1. */
@Stable
class ArcadeBlocksState(val columns: Int) {
	val levels = FloatArray(columns)
	val caps = FloatArray(columns)
	private val falling = FloatArray(columns)

	/** Seconds of music so far. Read it while drawing: it changes with the levels. */
	var seconds by mutableFloatStateOf(0f)
		private set

	val isMoving get() = caps.any { it > .001f } || levels.any { it > .001f }

	/**
	 * [bands] go from low to high notes. High notes are quieter in all music, so they count more. The square makes
	 * the loud notes stand out, because in a full song all bands are high.
	 */
	fun follow(bands: FloatArray, passed: Float) {
		for (i in levels.indices) {
			val part = i / (columns - 1f)
			val place = part * (bands.size - 1)
			val low = place.toInt()
			val band = bands[low] + (bands[minOf(low + 1, bands.lastIndex)] - bands[low]) * (place - low)
			levels[i] = tanh(band * band * (.95f + .9f * part))
			if (levels[i] >= caps[i]) {
				caps[i] = levels[i]
				falling[i] = -CAP_HOLD
			} else {
				// stays for a moment, and then falls faster and faster
				falling[i] += passed
				if (falling[i] > 0) caps[i] = maxOf(levels[i], caps[i] - falling[i] * passed * 2.2f)
			}
		}
		seconds = (seconds + passed) % 3_600f
	}

	private companion object {
		const val CAP_HOLD = .3f
	}
}

/** Moves the blocks and the stars with the music while [active]. */
@Composable
fun rememberArcadeBlocks(motion: AudioMotion, active: Boolean): ArcadeBlocksState {
	val columns = (LocalConfiguration.current.screenWidthDp / 18).coerceIn(16, 48)
	val blocks = remember(columns) { ArcadeBlocksState(columns) }
	val context = LocalContext.current
	val animationsOff = remember {
		Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
	}
	LaunchedEffect(blocks, active) {
		if (animationsOff) return@LaunchedEffect
		var last = withFrameNanos { it }
		// after a pause, until all blocks are down
		while (active || blocks.isMoving) {
			withFrameNanos { now ->
				blocks.follow(motion.bands, ((now - last) / 1e9f).coerceAtMost(.1f))
				last = now
			}
		}
	}
	return blocks
}

/** A slow sky of square stars. */
@Composable
fun ArcadeStars(blocks: ArcadeBlocksState) = Canvas(Modifier.fillMaxSize()) {
	drawRect(ArcadeColors.background)
	for (i in 0 until 70) {
		val isLarge = i % 3 == 0
		val x = (i * 197.3f + blocks.seconds * (6 + i % 3 * 7)) % 1280 / 1280 * size.width
		val y = i * 89.7f % 720 / 720 * size.height
		val side = (if (isLarge) 3.dp else 1.5.dp).toPx()
		drawRect(if (isLarge) Color(0xFF4A4A8C) else Color(0xFF2A2A52), Offset(x, y), Size(side, side))
	}
}

/** The equaliser: glowing blocks behind the dark lines of an old monitor. A little out of focus, because it is far behind the controls. */
@Composable
fun ArcadeBlocks(blocks: ArcadeBlocksState, modifier: Modifier) = Box(modifier.alpha(.6f)) {
	Canvas(Modifier.matchParentSize().alpha(.6f).blur(14.dp, BlurredEdgeTreatment.Unbounded)) { drawBlocks(blocks) }
	Canvas(Modifier.matchParentSize().blur(2.dp, BlurredEdgeTreatment.Unbounded)) {
		drawBlocks(blocks)
		val shade = Color.Black.copy(alpha = .22f)
		drawRect(
			Brush.verticalGradient(
				0f to shade, .34f to shade, .34f to Color.Transparent, 1f to Color.Transparent,
				startY = 0f, endY = 3.dp.toPx(), tileMode = TileMode.Repeated
			)
		)
	}
}

private fun DrawScope.drawBlocks(blocks: ArcadeBlocksState) {
	blocks.seconds // redraws when the levels change
	val wide = size.width / blocks.columns
	val rows = (size.height / (wide * .62f)).roundToInt().coerceAtLeast(1)
	val high = size.height / rows
	val gap = 3.dp.toPx()
	for (column in 0 until blocks.columns) {
		val lit = (blocks.levels[column] * rows).roundToInt()
		val cap = (blocks.caps[column] * rows).roundToInt().coerceAtMost(rows - 1)
		for (row in 0 until rows) {
			val part = row / rows.toFloat()
			val color = when {
				row < lit -> if (part < .4f) ArcadeColors.cyan else if (part < .72f) ArcadeColors.pink else ArcadeColors.yellow
				row == cap && cap > 0 -> ArcadeColors.yellow
				else -> continue
			}
			// whole pixels, so that all blocks are sharp
			val place = Offset(floor(column * wide), floor(size.height - (row + 1) * high))
			drawRect(color, place, Size(ceil(wide - gap), ceil(high - gap)))
		}
	}
}

private const val RECORD = 76
private const val LABEL = 28
private const val STEP_DEGREES = 7.5f

/** A record in large pixels, with the cover as its label. It turns in steps, as in an old game. */
@Composable
fun PixelRecord(coverArtId: String?, modifier: Modifier = Modifier, angle: () -> Float) {
	val label = rememberPixelCover(coverArtId)
	val step by remember { derivedStateOf { floor(angle() / STEP_DEGREES).toInt() } }
	val picture = remember(label, step) { recordPicture(label, Math.toRadians((step * STEP_DEGREES).toDouble()).toFloat()) }
	Canvas(modifier.fillMaxSize()) {
		drawImage(picture, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.None)
	}
}

/** The middle square of the cover in [LABEL] by [LABEL] colours. */
@Composable
private fun rememberPixelCover(coverArtId: String?): IntArray? {
	val loader = koinInject<ImageLoader>(named("static"))
	val session = koinInject<SessionManager>()
	val context = LocalPlatformContext.current
	return produceState<IntArray?>(null, coverArtId) {
		value = null
		if (coverArtId == null) return@produceState
		val request = ImageRequest.Builder(context)
			.data(session.getCoverArtUrl(coverArtId))
			.size(256)
			.allowHardware(false) // its pixels are read below
			.memoryCacheKey("${coverArtId}_pixels")
			.diskCacheKey(coverArtId)
			.build()
		val cover = loader.execute(request).image?.toBitmap() ?: return@produceState
		val side = minOf(cover.width, cover.height)
		var small = Bitmap.createBitmap(cover, (cover.width - side) / 2, (cover.height - side) / 2, side, side)
		// in halves, so that every pixel of the cover counts
		while (small.width > LABEL * 2) small = Bitmap.createScaledBitmap(small, small.width / 2, small.height / 2, true)
		small = Bitmap.createScaledBitmap(small, LABEL, LABEL, true)
		value = IntArray(LABEL * LABEL).also { small.getPixels(it, 0, LABEL, 0, 0, LABEL, LABEL) }
	}.value
}

private fun recordPicture(label: IntArray?, angle: Float): ImageBitmap {
	val pixels = IntArray(RECORD * RECORD)
	val middle = (RECORD - 1) / 2f
	for (y in 0 until RECORD) for (x in 0 until RECORD) {
		val dx = x - middle
		val dy = y - middle
		val far = hypot(dx, dy)
		if (far > RECORD / 2) continue
		val turned = atan2(dy, dx) - angle
		pixels[y * RECORD + x] = when {
			far < 2 -> ArcadeColors.background.toArgb()
			far < LABEL / 2 -> {
				val u = (cos(turned) * far + LABEL / 2f).toInt().coerceIn(0, LABEL - 1)
				val v = (sin(turned) * far + LABEL / 2f).toInt().coerceIn(0, LABEL - 1)
				label?.get(v * LABEL + u) ?: ArcadeColors.pink.toArgb()
			}
			far > RECORD / 2 - 2 -> 0xFF2B2B4A.toInt()
			far > 16 && abs(sin(turned)) < .16f -> if (far.toInt() % 3 == 0) 0xFF55558C.toInt() else 0xFF3B3B66.toInt()
			(far / 2).toInt() % 3 == 0 -> 0xFF1C1C30.toInt()
			else -> 0xFF10101C.toInt()
		}
	}
	return Bitmap.createBitmap(pixels, RECORD, RECORD, Bitmap.Config.ARGB_8888).asImageBitmap()
}
