/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import org.koin.compose.koinInject
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.model.settings.NowPlayingLook

/** The colours of the Arcade player, the same as in Wave Desktop. */
object ArcadeColors {
	val background = Color(0xFF08080F)
	val panel = Color(0xFF11111C)
	val line = Color(0xFF33335A)
	val text = Color(0xFFEEEEFF)
	val quiet = Color(0xFF9A9AC4)
	val cyan = Color(0xFF1EE7FF)
	val pink = Color(0xFFFF3D9A)
	val yellow = Color(0xFFFFE14D)
}

private val raised = Color(0xFF1D1D32)
private val chosen = Color(0xFF14404E)

val ArcadeColorScheme = with(ArcadeColors) {
	darkColorScheme(
		primary = cyan, onPrimary = background, primaryContainer = chosen, onPrimaryContainer = text, inversePrimary = chosen,
		secondary = pink, onSecondary = background, secondaryContainer = chosen, onSecondaryContainer = text,
		tertiary = yellow, onTertiary = background, tertiaryContainer = line, onTertiaryContainer = text,
		background = background, onBackground = text,
		surface = background, onSurface = text, surfaceVariant = line, onSurfaceVariant = quiet, surfaceTint = cyan,
		inverseSurface = text, inverseOnSurface = background,
		outline = quiet, outlineVariant = line,
		surfaceDim = background, surfaceBright = line, surfaceContainerLowest = background, surfaceContainerLow = panel,
		surfaceContainer = raised, surfaceContainerHigh = raised, surfaceContainerHighest = line
	)
}

/** Gives the player and the sheets over it the letters of the chosen look. */
@Composable
fun NowPlayingFont(content: @Composable () -> Unit) {
	val isArcade = koinInject<PreferenceManager>().nowPlayingLook == NowPlayingLook.Arcade
	CompositionLocalProvider(LocalFontOverride provides if (isArcade) FontFamily.Monospace else null, content = content)
}
