/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.component.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.koin.compose.koinInject
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.model.settings.MarqueeSpeed
import java.text.Normalizer

/** Letters of 5 by 7 dots. Two hex digits for each column, from the left, with the top dot in the lowest bit. */
private val letters = mapOf(
	' ' to "0000000000", '!' to "00005F0000", '"' to "0007000700", '#' to "147F147F14", '$' to "242A7F2A12", '%' to "2313086462",
	'&' to "3649562050", '\'' to "0005030000", '(' to "001C224100", ')' to "0041221C00", '*' to "2A1C7F1C2A", '+' to "08083E0808",
	',' to "0050300000", '-' to "0808080808", '.' to "0000606000", '/' to "2010080402", ':' to "0036360000", ';' to "0056360000",
	'<' to "0008142241", '=' to "1414141414", '>' to "4122140800", '?' to "0201590906", '@' to "3E415D594E", '[' to "007F414100",
	']' to "0041417F00", '_' to "4040404040",
	'0' to "3E5149453E", '1' to "00427F4000", '2' to "7249494946", '3' to "2141494D33", '4' to "1814127F10",
	'5' to "2745454539", '6' to "3C4A494931", '7' to "4121110907", '8' to "3649494936", '9' to "464949291E",
	'A' to "7C1211127C", 'B' to "7F49494936", 'C' to "3E41414122", 'D' to "7F4141413E", 'E' to "7F49494941", 'F' to "7F09090901",
	'G' to "3E41415173", 'H' to "7F0808087F", 'I' to "00417F4100", 'J' to "2040413F01", 'K' to "7F08142241", 'L' to "7F40404040",
	'M' to "7F021C027F", 'N' to "7F0408107F", 'O' to "3E4141413E", 'P' to "7F09090906", 'Q' to "3E4151215E", 'R' to "7F09192946",
	'S' to "2649494932", 'T' to "03017F0103", 'U' to "3F4040403F", 'V' to "1F2040201F", 'W' to "3F4038403F", 'X' to "6314081463",
	'Y' to "0304780403", 'Z' to "6159494D43"
).mapValues { (_, columns) -> IntArray(5) { columns.substring(it * 2, it * 2 + 2).toInt(16) } }

internal const val DOTS_WIDE = 6
internal const val DOTS_HIGH = 7

internal fun isLit(letter: Char, x: Int, y: Int) = letters.getValue(letter)[x] shr y and 1 == 1

/** The text in letters that exist here, or null when it has others, for example Japanese ones. */
internal fun dotLetters(text: String): String? = Normalizer.normalize(text, Normalizer.Form.NFD)
	.replace(Regex("\\p{Mn}"), "")
	.replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"').replace('–', '-').replace('—', '-').replace("…", "...")
	.uppercase()
	.takeIf { it.isNotEmpty() && it.all(letters::containsKey) }

/** The same for all titles, so that the player does not move when the song changes. */
private val LINE_HEIGHT = 28.dp

/** A line of dot letters. A long one gets smaller first, and then moves. Text with other letters comes in a normal bold font. */
@Composable
fun DotText(text: String, color: Color, modifier: Modifier = Modifier) {
	val known = remember(text) { dotLetters(text) }
	if (known == null) {
		MarqueeText(AnnotatedString(text), modifier = modifier.heightIn(min = LINE_HEIGHT), style = MaterialTheme.typography.titleLarge.copy(color = color, fontWeight = FontWeight.Bold))
		return
	}
	BoxWithConstraints(modifier.heightIn(min = LINE_HEIGHT).semantics { contentDescription = text }, Alignment.CenterStart) {
		val density = LocalDensity.current
		// whole pixels, so that all dots are the same and sharp
		val dot = with(density) {
			(constraints.maxWidth / (known.length * DOTS_WIDE)).coerceIn(2.dp.roundToPx(), 3.5.dp.roundToPx())
		}
		val place = with(density) { Modifier.size((known.length * DOTS_WIDE * dot).toDp(), (DOTS_HIGH * dot).toDp()) }
		val line = @Composable {
			Canvas(place) {
				known.forEachIndexed { index, letter ->
					for (x in 0 until 5) for (y in 0 until DOTS_HIGH) {
						if (isLit(letter, x, y)) drawRect(color, Offset(((index * DOTS_WIDE + x) * dot).toFloat(), (y * dot).toFloat()), Size(dot.toFloat(), dot.toFloat()))
					}
				}
			}
		}
		if (koinInject<PreferenceManager>().marqueeSpeed != MarqueeSpeed.Disabled) Marquee(content = line)
		else Row(Modifier.horizontalScroll(rememberScrollState(), enabled = false)) { line() }
	}
}
