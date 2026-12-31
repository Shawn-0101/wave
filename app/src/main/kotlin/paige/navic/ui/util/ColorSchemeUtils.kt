/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.util

import paige.navic.ui.theme.ArcadeColorScheme
import paige.navic.domain.model.settings.NowPlayingLook
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.kmpalette.rememberDominantColorState
import com.kmpalette.rememberPaletteState
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.rememberDynamicColorScheme
import org.koin.compose.koinInject
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.model.settings.ThemeMode
import paige.navic.playback.MediaPlayer
import coil3.compose.LocalPlatformContext as LocalCoilPlatformContext

@Composable
fun rememberColorSchemeFromCoverArt(
	coverArtId: String?,
	forceDark: Boolean = false,
	style: PaletteStyle = PaletteStyle.Content,
	specVersion: ColorSpec.SpecVersion = ColorSpec.SpecVersion.SPEC_2021
): ColorScheme {
	val sessionManager = koinInject<SessionManager>()
	val coverArtUri = remember(coverArtId) {
		coverArtId?.let { sessionManager.getCoverArtUrl(it) }
	}

	val coilPlatformContext = LocalCoilPlatformContext.current
	val loader = koinInject<ImageLoader>()
	val model = remember(coverArtUri) {
		ImageRequest.Builder(coilPlatformContext)
			.data(coverArtUri)
			.memoryCacheKey(coverArtId)
			.diskCacheKey(coverArtId)
			.diskCachePolicy(CachePolicy.ENABLED)
			.memoryCachePolicy(CachePolicy.ENABLED)
			.build()
	}
	val dominantColorState = rememberDominantColorState(cacheSize = 4)

	LaunchedEffect(model) {
		val result = loader.execute(model)
		result.image?.toImageBitmap()?.let { imageBitmap ->
			dominantColorState.updateFrom(imageBitmap)
		}
	}

	val preferenceManager = koinInject<PreferenceManager>()
	val inDarkTheme = isSystemInDarkTheme()
	val isDark = remember(forceDark, preferenceManager.themeMode) {
		forceDark || when (preferenceManager.themeMode) {
			ThemeMode.System -> inDarkTheme
			ThemeMode.Dark -> true
			ThemeMode.Light -> false
		}
	}
	val scheme = rememberDynamicColorScheme(
		seedColor = dominantColorState.color,
		isDark = isDark,
		style = style,
		specVersion = specVersion,
		isAmoled = preferenceManager.amoled
	)

	return scheme
}

@Composable
fun rememberColorSchemeForCurrentSong(forceDark: Boolean = true): ColorScheme {
	if (koinInject<PreferenceManager>().nowPlayingLook == NowPlayingLook.Arcade) return ArcadeColorScheme
	val player = koinInject<MediaPlayer>()
	val playerState by player.uiState.collectAsStateWithLifecycle()
	val coverArtId = playerState.currentSong?.coverArtId
	return rememberColorSchemeFromCoverArt(
		coverArtId = coverArtId,
		forceDark = forceDark,
		style = if (coverArtId != null) PaletteStyle.Content else PaletteStyle.Monochrome
	)
}

data class AlbumAccent(val color: Color, val accent: Color)

/** Vivid colours from the current cover, or null if it has none. Theme colours are too muted for this. */
@Composable
fun rememberAlbumAccentForCurrentSong(): AlbumAccent? {
	val player = koinInject<MediaPlayer>()
	val playerState by player.uiState.collectAsStateWithLifecycle()
	val coverArtId = playerState.currentSong?.coverArtId
	val sessionManager = koinInject<SessionManager>()
	val coilPlatformContext = LocalCoilPlatformContext.current
	val loader = koinInject<ImageLoader>()
	val paletteState = rememberPaletteState(cacheSize = 4)

	LaunchedEffect(coverArtId) {
		if (coverArtId == null) return@LaunchedEffect
		val request = ImageRequest.Builder(coilPlatformContext)
			.data(sessionManager.getCoverArtUrl(coverArtId))
			.memoryCacheKey(coverArtId)
			.diskCacheKey(coverArtId)
			.build()
		loader.execute(request).image?.toImageBitmap()?.let { paletteState.generate(it) }
	}

	val palette = paletteState.palette ?: return null
	val main = palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.darkVibrantSwatch
		?: return null
	val accent = palette.lightVibrantSwatch ?: palette.lightMutedSwatch ?: main
	return AlbumAccent(vivid(main.rgb), Color(accent.rgb))
}

/** Some swatches are dull slate tones, which look grey on a blurred background. */
private fun vivid(rgb: Int): Color {
	val hsv = FloatArray(3)
	android.graphics.Color.colorToHSV(rgb, hsv)
	hsv[1] = hsv[1].coerceAtLeast(.75f)
	hsv[2] = hsv[2].coerceAtLeast(.9f)
	return Color(android.graphics.Color.HSVToColor(hsv))
}

private val IosRed = Color(255, 66, 69)

@Composable
fun lightIosColorScheme(
	accent: Color
): ColorScheme {
	return rememberDynamicColorScheme(
		primary = Color.White,
		isDark = false,
		isAmoled = true,
		specVersion = ColorSpec.SpecVersion.SPEC_2021,
		style = PaletteStyle.Content,
		modifyColorScheme = { scheme ->
			scheme.copy(
				primary = accent,
				onPrimary = Color.White,
				primaryContainer = accent.copy(alpha = .3f),
				onPrimaryContainer = accent,
				secondaryContainer = accent.copy(alpha = .3f),
				onSecondaryContainer = accent,
				secondary = accent,
				tertiaryContainer = accent.copy(alpha = .3f),
				onTertiaryContainer = accent,
				tertiary = accent,
				error = IosRed,
				onError = Color.White,
				errorContainer = IosRed,
				onErrorContainer = Color.White,
				surfaceVariant = Color(224, 221, 220)
			)
		}
	)
}

@Composable
fun darkIosColorScheme(
	accent: Color
): ColorScheme {
	return rememberDynamicColorScheme(
		primary = Color.White,
		isDark = true,
		isAmoled = true,
		specVersion = ColorSpec.SpecVersion.SPEC_2021,
		style = PaletteStyle.Content,
		modifyColorScheme = { scheme ->
			scheme.copy(
				primary = accent,
				onPrimary = Color.White,
				primaryContainer = accent.copy(alpha = .3f),
				onPrimaryContainer = accent,
				secondaryContainer = accent.copy(alpha = .3f),
				onSecondaryContainer = accent,
				secondary = accent,
				tertiaryContainer = accent.copy(alpha = .3f),
				onTertiaryContainer = accent,
				tertiary = accent,
				error = IosRed,
				onError = Color.White,
				errorContainer = IosRed,
				onErrorContainer = Color.White,
				surfaceVariant = Color(44, 44, 46),
				onSurfaceVariant = Color(142, 142, 147)
			)
		}
	)
}
