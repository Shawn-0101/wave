package paige.navic.domain.repository

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ListenBrainzParsingTest {
	private val first = "55f2a01f-3974-46ca-8461-a8a84886eba4"
	private val newer = "d3eeb472-8e95-4da6-86c9-636128c621db"
	private val recording = "d1d936eb-fef3-4d19-8b73-419b978ede6a"

	private fun playlist(id: String, date: String, source: String) = """
		{"playlist":{"identifier":"https://listenbrainz.org/playlist/$id","date":"$date",
		"extension":{"https://musicbrainz.org/doc/jspf#playlist":{"additional_metadata":
		{"algorithm_metadata":{"source_patch":"$source"}}}}}}
	"""

	@Test
	fun picksNewestPlaylistPerSourceAndIgnoresOthers() {
		val body = """{"playlists":[
			${playlist(first, "2026-08-01", "weekly-exploration")},
			${playlist(newer, "2026-09-01", "weekly-exploration")},
			${playlist(recording, "2026-10-01", "top-discoveries-of-2025")}
		]}"""
		assertEquals(listOf(newer), parseRecommendationPlaylistIds(body))
	}

	@Test
	fun buildsCoverUrlsAndSkipsReleasesWithoutArt() {
		val body = """{
			"$recording":{"release":{"caa_id":2154780838,"caa_release_mbid":"$first"}},
			"$newer":{"release":{"caa_id":null,"caa_release_mbid":null}}
		}"""
		assertEquals(
			mapOf(recording to "https://coverartarchive.org/release/$first/2154780838-250.jpg"),
			parseCoverUrls(body)
		)
	}

	@Test
	fun emptyResponseHasNoPlaylists() {
		assertEquals(emptyList(), parseRecommendationPlaylistIds("""{"playlists":[]}"""))
	}

	@Test
	fun readsTracksAndSkipsIncompleteOnes() {
		val body = """{"playlist":{"track":[
			{"title":"Oh, Lover","creator":"Röyksopp feat. Susanne Sundfør","album":"Profound Mysteries II",
			"identifier":["https://musicbrainz.org/recording/$recording"]},
			{"title":"No artist"}
		]}}"""
		val tracks = parsePlaylistTracks(body)
		assertEquals(1, tracks.size)
		assertEquals(recording, tracks.single().recordingMbid)
		assertEquals("https://musicbrainz.org/recording/$recording", tracks.single().musicBrainzUrl)
	}

	@Test
	fun readsRadioTracksFromThePayload() {
		val body = """{"payload":{"feedback":[],"jspf":{"playlist":{"track":[
			{"title":"Aruarian Dance","creator":"Nujabes","identifier":"https://musicbrainz.org/recording/$recording"}
		]}}}}"""
		val tracks = parseRadioTracks(body)
		assertEquals(1, tracks.size)
		assertEquals("Nujabes", tracks.single().artist)
		assertEquals(recording, tracks.single().recordingMbid)
		assertEquals(emptyList(), parseRadioTracks("""{"code":401,"error":"auth"}"""))
	}

	@Test
	fun radioPromptsKeepArtistNamesIntact() {
		assertEquals("artist:(Nujabes)", radioPrompt("Nujabes"))
		assertEquals("artist:(Sigur Ros  Live)", radioPrompt("Sigur Ros (Live)"))
	}

	@Test
	fun interleavingMixesEverySeed() {
		assertEquals(listOf(1, 10, 2, 20, 3), interleave(listOf(listOf(1, 2, 3), listOf(10, 20))))
	}

	@Test
	fun matchingToleratesTagDifferences() {
		val track = RecommendedTrack("Battlecry (feat. Shing02)", "Nujabes feat. Shing02", null, null)
		assertTrue(isSameTrack("battlecry", "Nujabes", track))
		assertTrue(isSameTrack("Battlecry", "Nujabes, Shing02", RecommendedTrack("Battlecry", "Nujabes", null, null)))
		assertTrue(isSameTrack("Café del Mar", "Energy 52", RecommendedTrack("Cafe Del Mar", "Energy 52", null, null)))
	}

	@Test
	fun matchingRejectsDifferentSongs() {
		val track = RecommendedTrack("Battlecry", "Nujabes", null, null)
		assertFalse(isSameTrack("Aruarian Dance", "Nujabes", track))
		assertFalse(isSameTrack("Battlecry", "Someone Else", track))
		assertFalse(isSameTrack("Battlecry", null, track))
	}

	@Test
	fun oneFailedSourceKeepsTheRest() {
		val ok = Result.success(listOf(1))
		val bad = Result.failure<List<Int>>(ListenBrainzException(404))
		assertEquals(listOf(listOf(1)), successesOrThrow(listOf(bad, ok)))
		assertEquals(emptyList(), successesOrThrow(emptyList<Result<Int>>()))
	}

	@Test
	fun allSourcesFailingReportsTheFirstError() {
		val error = assertFailsWith<ListenBrainzException> {
			successesOrThrow(listOf(Result.failure<Int>(ListenBrainzException(401)), Result.failure(ListenBrainzException(429))))
		}
		assertEquals(401, error.status)
	}

	@Test
	fun matchingKeepsLiveAndRemixVersionsApart() {
		val studio = RecommendedTrack("Song", "Band", null, null)
		assertFalse(isSameTrack("Song (Live)", "Band", studio))
		assertFalse(isSameTrack("Song - Remix", "Band", studio))
		assertTrue(isSameTrack("Song - Remastered 2011", "Band", studio))
		assertTrue(isSameTrack("Song [Live]", "Band", RecommendedTrack("Song (Live at Wembley)", "Band", null, null)))
	}

	@Test
	fun bracketOnlyTitlesNeverMatch() {
		assertFalse(isSameTrack("(Intro)", "Band", RecommendedTrack("[untitled]", "Band", null, null)))
	}

	@Test
	fun cleansTitlesForSearching() {
		assertEquals("Under Pressure", cleanTitle("Under Pressure (feat. David Bowie) [Remastered 2011]"))
		assertEquals("Song", cleanTitle("Song ft. Someone"))
		assertEquals("Song", cleanTitle("Song - 2011 Remaster"))
		assertEquals("Part 1 - The Beginning", cleanTitle("Part 1 - The Beginning"))
	}

	@Test
	fun picksTheFirstCreditedArtist() {
		assertEquals("Queen", primaryArtist("Queen & David Bowie"))
		assertEquals("Röyksopp", primaryArtist("Röyksopp feat. Susanne Sundfør"))
		assertEquals("A", primaryArtist("A, B"))
		assertEquals("A", primaryArtist("A x B"))
		assertEquals("Nujabes", primaryArtist("Nujabes"))
	}

	@Test
	fun multiArtistCreditsMatchTheLibraryArtist() {
		assertTrue(isSameTrack("Under Pressure", "Queen", RecommendedTrack("Under Pressure", "Queen & David Bowie", null, null)))
	}
}
