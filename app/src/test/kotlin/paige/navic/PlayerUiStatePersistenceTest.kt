package paige.navic

import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Test
import paige.navic.ui.core.PlayerUiState

class PlayerUiStatePersistenceTest {
	private val json = Json { ignoreUnknownKeys = true }

	@Test
	fun scrubbingIsNeverSavedOrRestored() {
		val saved = json.encodeToString(PlayerUiState.serializer(), PlayerUiState(isScrubbing = true))
		assertFalse(saved.contains("isScrubbing"))
		// state saved by older builds still carries the flag; it must come back false
		val old = """{"isScrubbing":true}"""
		assertFalse(json.decodeFromString(PlayerUiState.serializer(), old).isScrubbing)
	}
}
