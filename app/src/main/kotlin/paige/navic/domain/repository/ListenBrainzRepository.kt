/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import java.net.URLEncoder
import paige.navic.domain.manager.session.SessionManager
import dev.zt64.subsonic.api.model.AlbumListType as ApiAlbumListType
import com.russhwolf.settings.Settings
import com.russhwolf.settings.set
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import paige.navic.database.dao.SongDao
import paige.navic.domain.manager.runtime.PreferenceManager
import paige.navic.domain.manager.session.NavidromeSession
import paige.navic.domain.model.DomainSong
import paige.navic.util.getEncryptedString
import paige.navic.util.insertEncryptedString
import paige.navic.util.network.NavicDnsResolver
import paige.navic.util.network.createHttpClient
import paige.navic.util.network.getProxyUrlOrNull
import java.text.Normalizer
import kotlin.time.Duration.Companion.seconds

data class RecommendedTrack(
	val title: String,
	val artist: String,
	val album: String?,
	val recordingMbid: String?,
	val coverUrl: String? = null
) {
	val musicBrainzUrl: String?
		get() = recordingMbid?.let { "https://musicbrainz.org/recording/$it" }
}

/** [fromRadio] is true while ListenBrainz has no personal playlists yet and artist radio stands in. */
data class Recommendations(
	val library: List<DomainSong>,
	val discover: List<RecommendedTrack>,
	val fromRadio: Boolean = false
)

/** ListenBrainz answered with a non-success HTTP [status]. */
class ListenBrainzException(val status: Int) : Exception("ListenBrainz returned $status")

/** [scrobbling] is false when the music server could not be linked for this account. */
data class ListenBrainzLink(val user: String, val scrobbling: Boolean)

private const val API_URL = "https://api.listenbrainz.org/1"
private const val MAX_TRACKS = 60
private const val SEARCH_BATCH_SIZE = 6
private const val CACHE_MILLIS = 3 * 60 * 60 * 1000L
private val RECOMMENDATION_SOURCES = listOf("weekly-exploration", "daily-jams", "weekly-jams")
private const val RADIO_SEED_ARTISTS = 3
private val MBID_REGEX = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
private val BRACKET_REGEX = Regex("""[(\[][^)\]]*[)\]]""")
private val FEAT_REGEX = Regex("""\s(feat|ft|featuring)\b\.?.*$""", RegexOption.IGNORE_CASE)
private val DASH_SUFFIX_REGEX = Regex(
	"""\s+[-–]\s+[^-–]*\b(remaster\w*|version|edit|mix|live|mono|stereo|acoustic|demo|instrumental|single)\b.*$""",
	RegexOption.IGNORE_CASE
)
private val VERSION_WORD_REGEX = Regex("""\b(live|remix|acoustic|instrumental|demo|karaoke|unplugged)\b""", RegexOption.IGNORE_CASE)
private val ARTIST_SPLIT_REGEX = Regex("""\s*(,|&|/|;|\+|\s(with|x|and|vs\.?)\s)\s*""", RegexOption.IGNORE_CASE)
private val WHITESPACE_REGEX = Regex("""\s+""")

private fun JsonElement?.string(key: String): String? =
	(this as? JsonObject)?.get(key)?.jsonPrimitive?.contentOrNull

/** Picks the newest playlist of each recommendation source from a `createdfor` response. */
internal fun parseRecommendationPlaylistIds(body: String): List<String> {
	val playlists = Json.parseToJsonElement(body).jsonObject["playlists"]?.jsonArray.orEmpty()
		.mapNotNull { it.jsonObject["playlist"] }
	return RECOMMENDATION_SOURCES.mapNotNull { source ->
		playlists
			.filter { playlist ->
				val algorithm = playlist.jsonObject["extension"]?.jsonObject
					?.get("https://musicbrainz.org/doc/jspf#playlist")?.jsonObject
					?.get("additional_metadata")?.jsonObject
					?.get("algorithm_metadata")
				algorithm.string("source_patch") == source
			}
			.maxByOrNull { it.string("date").orEmpty() }
			?.string("identifier")
			?.let { MBID_REGEX.find(it)?.value }
	}
}

internal fun parsePlaylistTracks(body: String): List<RecommendedTrack> =
	Json.parseToJsonElement(body).jsonObject["playlist"]?.jsonObject?.get("track")?.jsonArray.orEmpty()
		.mapNotNull { track ->
			val title = track.string("title") ?: return@mapNotNull null
			val artist = track.string("creator") ?: return@mapNotNull null
			val identifier = track.jsonObject["identifier"]?.let { element ->
				runCatching { element.jsonArray.firstOrNull()?.jsonPrimitive?.contentOrNull }
					.getOrNull() ?: runCatching { element.jsonPrimitive.contentOrNull }.getOrNull()
			}
			RecommendedTrack(
				title = title,
				artist = artist,
				album = track.string("album"),
				recordingMbid = identifier?.let { MBID_REGEX.find(it)?.value }
			)
		}

/** Cover image URL per recording MBID from a `metadata/recording?inc=release` response. */
internal fun parseCoverUrls(body: String): Map<String, String> =
	Json.parseToJsonElement(body).jsonObject.mapNotNull { (mbid, data) ->
		val release = (data as? JsonObject)?.get("release")
		val caaId = release.string("caa_id") ?: return@mapNotNull null
		val releaseMbid = release.string("caa_release_mbid") ?: return@mapNotNull null
		mbid to "https://coverartarchive.org/release/$releaseMbid/$caaId-250.jpg"
	}.toMap()

/** Tracks from an LB Radio response, which wraps a JSPF playlist in its payload. */
internal fun parseRadioTracks(body: String): List<RecommendedTrack> {
	val jspf = Json.parseToJsonElement(body).jsonObject["payload"]?.jsonObject?.get("jspf")
		?: return emptyList()
	return parsePlaylistTracks(jspf.toString())
}

/** An LB Radio prompt for one artist; brackets would end the term early, so they are dropped. */
internal fun radioPrompt(artist: String): String =
	"artist:(" + artist.replace("(", " ").replace(")", " ").trim() + ")"

/** Takes one item from each list in turn, so every seed artist is represented near the top. */
internal fun <T> interleave(lists: List<List<T>>): List<T> {
	val result = mutableListOf<T>()
	val longest = lists.maxOfOrNull { it.size } ?: 0
	for (i in 0 until longest) lists.forEach { list -> list.getOrNull(i)?.let(result::add) }
	return result
}

/** Like runCatching, but lets coroutine cancellation through. */
internal suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
	Result.success(block())
} catch (e: CancellationException) {
	throw e
} catch (e: Exception) {
	Result.failure(e)
}

/** The successful results, or the first error if every one failed (so auth or rate limits surface). */
internal fun <T> successesOrThrow(results: List<Result<T>>): List<T> {
	if (results.isNotEmpty() && results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
	return results.mapNotNull { it.getOrNull() }
}

/** [title] without brackets, featured artists or " - Remastered" style suffixes. */
internal fun cleanTitle(title: String): String =
	title.replace(BRACKET_REGEX, " ").replace(DASH_SUFFIX_REGEX, "").replace(FEAT_REGEX, "")
		.replace(WHITESPACE_REGEX, " ").trim()

/** The first credited artist of "A feat. B", "A & B", "A, B" and similar credits. */
internal fun primaryArtist(artist: String): String =
	cleanTitle(artist).split(ARTIST_SPLIT_REGEX).first().trim()

private fun normalized(text: String): String =
	Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).filter { it.isLetterOrDigit() }

/** Clean title plus the version words cleaning dropped, so "Song (Live)" differs from "Song". */
private fun titleKey(title: String): String {
	val clean = cleanTitle(title)
	val words = { text: String -> VERSION_WORD_REGEX.findAll(text).map { it.value.lowercase() }.toSet() }
	return normalized(clean) + (words(title) - words(clean)).sorted().joinToString("")
}

private fun artistKey(artist: String): String = normalized(cleanTitle(artist))

/** Tags differ between sources, so titles must match and one artist must contain the other. */
internal fun isSameTrack(
	songTitle: String,
	songArtist: String?,
	track: RecommendedTrack
): Boolean {
	val artist = artistKey(songArtist.orEmpty())
	val recommendedArtist = artistKey(track.artist)
	val title = titleKey(songTitle)
	return title.isNotEmpty() && title == titleKey(track.title) &&
		artist.isNotEmpty() && recommendedArtist.isNotEmpty() &&
		(artist in recommendedArtist || recommendedArtist in artist)
}

class ListenBrainzRepository(
	private val settings: Settings,
	private val navidrome: NavidromeSession,
	private val sessionManager: SessionManager,
	private val preferenceManager: PreferenceManager,
	private val dnsResolver: NavicDnsResolver,
	private val searchRepository: SearchRepository,
	private val songDao: SongDao
) {
	// No custom headers here: those are meant for the music server, not a third party.
	// Rebuilt when the proxy setting changes. The old client is left open: a request may still use it.
	private var client: Pair<String, HttpClient>? = null
	private val listenBrainz: HttpClient
		@Synchronized get() {
			val proxy = preferenceManager.proxyUrl
			client?.let { (clientProxy, existing) -> if (clientProxy == proxy) return existing }
			return createHttpClient(proxyUrl = proxy.getProxyUrlOrNull(), dnsResolver = dnsResolver)
				.also { client = proxy to it }
		}

	var user: String
		get() = settings.getString("listenBrainzUser", "")
		private set(value) {
			settings["listenBrainzUser"] = value
		}

	private var token: String
		get() = settings.getEncryptedString("listenBrainzToken", "")
		set(value) {
			settings.insertEncryptedString("listenBrainzToken", value)
		}

	/** Returns null if ListenBrainz rejects [newToken]. */
	suspend fun link(newToken: String): ListenBrainzLink? {
		val response = listenBrainz.get("$API_URL/validate-token") {
			header(HttpHeaders.Authorization, "Token $newToken")
		}
		val body = Json.parseToJsonElement(response.bodyAsText()).jsonObject
		val validUser = body.string("user_name")
			.takeIf { body["valid"]?.jsonPrimitive?.booleanOrNull == true }
			?: return null

		token = newToken
		user = validUser
		return ListenBrainzLink(validUser, linkServer(newToken))
	}

	/**
	 * Returns false, keeping the link, if the server could not be told to stop forwarding
	 * scrobbles. [serverToo] false only forgets the account in the app.
	 */
	suspend fun unlink(serverToo: Boolean = true): Boolean {
		if (serverToo) {
			val unlinked = attempt {
				navidrome.use { client, base, auth ->
					val status = client.delete("$base/api/listenbrainz/link") {
						header(NavidromeSession.AUTH_HEADER, auth)
					}.status
					// 404: the server has no ListenBrainz support, so there is nothing to stop.
					status.isSuccess() || status == HttpStatusCode.NotFound
				}
			}.getOrDefault(false)
			if (!unlinked) return false
		}
		token = ""
		user = ""
		cached = null
		return true
	}

	/** Whether the music server is forwarding scrobbles, or null if it could not be asked. */
	suspend fun isServerLinked(): Boolean? = runCatching {
		navidrome.use { client, base, auth ->
			val response = client.get("$base/api/listenbrainz/link") {
				header(NavidromeSession.AUTH_HEADER, auth)
			}
			Json.parseToJsonElement(response.bodyAsText()).jsonObject["status"]
				?.jsonPrimitive?.booleanOrNull
		}
	}.getOrNull()

	/** Last result per account and music server login; recommendations change daily at most. */
	private var cached: Pair<Long, Recommendations>? = null
	private var cachedUser = ""

	/**
	 * Serves a result younger than [CACHE_MILLIS] unless [refresh]; [onProgress] receives the
	 * tracks matched so far while the library is searched.
	 */
	suspend fun recommendations(
		refresh: Boolean = false,
		onProgress: (Recommendations) -> Unit = {}
	): Recommendations {
		val account = user
		// library matches hold song ids of one server, so a new login must not reuse them
		val cacheKey = "$account\n${sessionManager.instanceUrl}\n${sessionManager.username}"
		cached?.let { (time, result) ->
			if (!refresh && cachedUser == cacheKey && System.currentTimeMillis() - time < CACHE_MILLIS) return result
		}
		val playlists = listenBrainzGet("$API_URL/user/${account.encodeURLPathPart()}/playlists/createdfor?count=25")
		// A deleted or slow playlist is skipped; only all of them failing is an error.
		val personal = successesOrThrow(parseRecommendationPlaylistIds(playlists).map {
			attempt { parsePlaylistTracks(listenBrainzGet("$API_URL/playlist/$it")) }
		}).flatten()
		val fromRadio = personal.isEmpty()
		val tracks = (if (fromRadio) radioTracks() else personal)
			.distinctBy { titleKey(it.title) + artistKey(it.artist) }
			.take(MAX_TRACKS)
			.withCovers()

		val matches = mutableListOf<Pair<RecommendedTrack, DomainSong?>>()
		fun result() = Recommendations(
			library = matches.mapNotNull { it.second }.distinctBy { it.id },
			discover = matches.filter { it.second == null }.map { it.first },
			fromRadio = fromRadio
		)
		tracks.chunked(SEARCH_BATCH_SIZE).forEach { batch ->
			matches += coroutineScope {
				batch.map { track -> async { track to findInLibrary(track) } }.awaitAll()
			}
			onProgress(result())
		}
		return result().also {
			cached = System.currentTimeMillis() to it
			cachedUser = cacheKey
		}
	}

	/** One batched lookup; covers are decoration, so a failure just leaves the badges. */
	private suspend fun List<RecommendedTrack>.withCovers(): List<RecommendedTrack> {
		val mbids = mapNotNull { it.recordingMbid }.distinct().ifEmpty { return this }
		val covers = attempt {
			parseCoverUrls(listenBrainzGet("$API_URL/metadata/recording/?recording_mbids=${mbids.joinToString(",")}&inc=release"))
		}.getOrElse { return this }
		return map { it.copy(coverUrl = it.recordingMbid?.let(covers::get)) }
	}

	/** LB Radio for the artists played most on the server, or random ones if nothing is played yet. */
	private suspend fun radioTracks(): List<RecommendedTrack> {
		// With the server unreachable, seed from songs cached locally; matching then uses the local DB.
		val artists = attempt {
			sessionManager.api.getAlbumsID3(ApiAlbumListType.Frequent, 30)
				.ifEmpty { sessionManager.api.getAlbumsID3(ApiAlbumListType.Random, 30) }
				.map { it.artistName }
		}.getOrElse { songDao.getRandomSongsList(30).map { it.artistName } }
		// Compilations credit "Various Artists", which wastes a seed.
		val seeds = artists.mapNotNull { name ->
			name?.takeIf { it.isNotBlank() && !it.trim().equals("Various Artists", ignoreCase = true) }
		}
			.distinct()
			.take(RADIO_SEED_ARTISTS)
		return interleave(successesOrThrow(seeds.map { artist ->
			attempt {
				val prompt = URLEncoder.encode(radioPrompt(artist), "UTF-8")
				try {
					parseRadioTracks(listenBrainzGet("$API_URL/explore/lb-radio?prompt=$prompt&mode=easy"))
				} catch (e: ListenBrainzException) {
					// An artist ListenBrainz doesn't know just contributes nothing.
					if (e.status == 400 || e.status == 404) emptyList() else throw e
				}
			}
		}))
	}

	/**
	 * The server needs every search word to match, so extra credits or version tags would hide
	 * the song: search the clean title with the first artist, then the clean title alone (which
	 * also works against the local database when the server is unreachable).
	 */
	private suspend fun findInLibrary(track: RecommendedTrack): DomainSong? {
		val title = cleanTitle(track.title).ifEmpty { track.title }
		for (query in listOf("$title ${primaryArtist(track.artist)}".trim(), title).distinct()) {
			searchRepository.search(query)
				.filterIsInstance<DomainSong>()
				.firstOrNull { isSameTrack(it.title, it.artistName, track) }
				?.let { return it }
		}
		return null
	}

	private suspend fun listenBrainzGet(url: String): String {
		suspend fun fetch() = listenBrainz.get(url) {
			if (token.isNotEmpty()) header(HttpHeaders.Authorization, "Token $token")
		}
		var response = fetch()
		if (response.status == HttpStatusCode.TooManyRequests) {
			// One retry after the wait LB asks for, capped so the page doesn't hang.
			val wait = response.headers["X-RateLimit-Reset-In"]?.toLongOrNull() ?: 1
			delay(wait.coerceIn(1, 10).seconds)
			response = fetch()
		}
		if (!response.status.isSuccess()) throw ListenBrainzException(response.status.value)
		// LB answers 204 when it has nothing yet; parsers read "{}" as empty.
		return response.bodyAsText().ifBlank { "{}" }
	}

	private suspend fun linkServer(newToken: String): Boolean = attempt {
		navidrome.use { client, base, auth ->
			client.put("$base/api/listenbrainz/link") {
				header(NavidromeSession.AUTH_HEADER, auth)
				contentType(ContentType.Application.Json)
				setBody(buildJsonObject { put("token", newToken) }.toString())
			}.status.isSuccess()
		}
	}.getOrDefault(false)
}
