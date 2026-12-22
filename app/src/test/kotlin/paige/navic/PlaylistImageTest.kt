package paige.navic

import paige.navic.ui.screen.playlist.dialog.uprightTransform
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaylistImageTest {
	/** Where the stored top-left and top-right corners are shown, per EXIF orientation 1 to 8. */
	private val shownCorners = listOf(
		"TL" to "TR", "TR" to "TL", "BR" to "BL", "BL" to "BR",
		"TL" to "BL", "TR" to "BR", "BR" to "TR", "BL" to "TL"
	)

	@Test
	fun everyExifOrientationIsTurnedUpright() {
		val clockwise = listOf("TL", "TR", "BR", "BL")
		fun mirror(corner: String) = corner.dropLast(1) + if (corner.last() == 'L') 'R' else 'L'
		shownCorners.forEachIndexed { index, expected ->
			val (degrees, mirrored) = uprightTransform(index + 1)
			fun shown(corner: String): String {
				val start = if (mirrored) mirror(corner) else corner
				return clockwise[(clockwise.indexOf(start) + degrees / 90) % 4]
			}
			assertEquals(expected, shown("TL") to shown("TR"), "orientation ${index + 1}")
		}
	}
}
