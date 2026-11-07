/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.util

import android.graphics.Bitmap
import coil3.size.Size
import coil3.transform.Transformation

private const val DARK_LUMA = 16
private const val DARK_SHARE = .99f
private const val MIN_BAR = .03f
private const val MAX_BAR = .3f

private fun isDark(pixel: Int): Boolean {
	val r = pixel shr 16 and 0xFF
	val g = pixel shr 8 and 0xFF
	val b = pixel and 0xFF
	return (r * 299 + g * 587 + b * 114) / 1000 <= DARK_LUMA
}

/**
 * Finds flat black letterbox bars baked into an image, as [left, top, right, bottom] pixel counts.
 * Only matching pairs are trimmed, so dark artwork with a black edge on one side is left alone.
 */
internal fun letterboxInsets(pixels: IntArray, width: Int, height: Int): IntArray {
	fun rowDark(y: Int): Boolean {
		var dark = 0
		for (x in 0 until width) if (isDark(pixels[y * width + x])) dark++
		return dark >= width * DARK_SHARE
	}

	fun columnDark(x: Int): Boolean {
		var dark = 0
		for (y in 0 until height) if (isDark(pixels[y * width + x])) dark++
		return dark >= height * DARK_SHARE
	}

	fun count(limit: Int, dark: (Int) -> Boolean): Int {
		var n = 0
		while (n < limit && dark(n)) n++
		return n
	}

	fun pair(a: Int, b: Int, length: Int): Boolean {
		val min = length * MIN_BAR
		return a >= min && b >= min && kotlin.math.abs(a - b) <= length * .05f + 2
	}

	val top = count((height * MAX_BAR).toInt()) { rowDark(it) }
	val bottom = count((height * MAX_BAR).toInt()) { rowDark(height - 1 - it) }
	val left = count((width * MAX_BAR).toInt()) { columnDark(it) }
	val right = count((width * MAX_BAR).toInt()) { columnDark(width - 1 - it) }
	val vertical = pair(top, bottom, height)
	val horizontal = pair(left, right, width)
	return intArrayOf(
		if (horizontal) left else 0,
		if (vertical) top else 0,
		if (horizontal) right else 0,
		if (vertical) bottom else 0
	)
}

/** Removes black bars baked into covers, such as music video thumbnails. */
object TrimDarkBorders : Transformation() {
	override val cacheKey = "trimDarkBorders"

	override suspend fun transform(input: Bitmap, size: Size): Bitmap {
		val width = input.width
		val height = input.height
		val pixels = IntArray(width * height)
		input.getPixels(pixels, 0, width, 0, 0, width, height)
		val (left, top, right, bottom) = letterboxInsets(pixels, width, height).toList()
		if (left + top + right + bottom == 0) return input
		return Bitmap.createBitmap(input, left, top, width - left - right, height - top - bottom)
	}
}
