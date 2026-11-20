/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.common

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import paige.navic.R
import paige.navic.ui.icons.Icons
import androidx.compose.ui.graphics.vector.ImageVector
import paige.navic.ui.icons.outlined.Question

@Composable
fun ContentUnavailable(
	modifier: Modifier = Modifier.fillMaxSize(),
	label: String = stringResource(R.string.info_content_unavailable),
	color: Color = MaterialTheme.colorScheme.onSurface,
	hint: String? = null,
	icon: ImageVector = Icons.Outlined.Question
) {
	// Fades and rises into place once, so an empty page reads as a result rather than a glitch.
	val appear = remember { Animatable(0f) }
	LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessLow)) }
	Column(
		modifier = modifier
			.fillMaxWidth()
			.graphicsLayer {
				alpha = .6f * appear.value
				translationY = (1f - appear.value) * 16.dp.toPx()
			},
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
	) {
		Icon(
			imageVector = icon,
			contentDescription = null,
			modifier = Modifier.width(110.dp).height(30.dp),
			tint = color
		)
		Text(
			label,
			style = MaterialTheme.typography.headlineMedium,
			color = color,
			textAlign = TextAlign.Center,
			modifier = Modifier.widthIn(max = 400.dp)
		)
		hint?.let {
			Text(
				it,
				style = MaterialTheme.typography.bodyLarge,
				color = color,
				textAlign = TextAlign.Center,
				modifier = Modifier.widthIn(max = 320.dp)
			)
		}
	}
}
