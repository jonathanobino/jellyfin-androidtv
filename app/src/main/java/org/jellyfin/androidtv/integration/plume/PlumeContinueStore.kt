package org.jellyfin.androidtv.integration.plume

import android.net.Uri
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Fixed contract shared with the Plume launcher (see `JellyfinSource.kt` in Plume).
 * The authority is a literal string (not `${applicationId}`) because Plume resolves
 * `dev.plume.jellyfin`. Consequence: release and debug (`.debug` suffix) builds cannot
 * be installed side by side, the authority would clash.
 */
object PlumeContract {
	const val AUTHORITY = "dev.plume.jellyfin"
	const val SCHEME = "plume-jellyfin"

	const val PATH_CONTINUE_WATCHING = "v1/continue_watching"
	const val PATH_WATCHLIST = "v1/watchlist"
	const val PATH_ARTWORK = "artwork"

	// Lazy so the pure contract constants stay usable from local unit tests,
	// where android.net.Uri is a stub.
	val CONTINUE_WATCHING_URI: Uri by lazy { Uri.parse("content://$AUTHORITY/$PATH_CONTINUE_WATCHING") }
	val WATCHLIST_URI: Uri by lazy { Uri.parse("content://$AUTHORITY/$PATH_WATCHLIST") }
	val ARTWORK_URI: Uri by lazy { Uri.parse("content://$AUTHORITY/$PATH_ARTWORK") }

	/** Both list endpoints; sync notifies a change on each of them. */
	val ENDPOINT_URIS: List<Uri> by lazy { listOf(CONTINUE_WATCHING_URI, WATCHLIST_URI) }

	const val MAX_ITEMS = 20

	const val COL_ID = "id"
	const val COL_TITLE = "title"
	const val COL_SUBTITLE = "subtitle"
	const val COL_PROGRESS = "progress"
	const val COL_ARTWORK_URI = "artwork_uri"
	const val COL_PLAY_URI = "play_uri"

	val COLUMNS = listOf(COL_ID, COL_TITLE, COL_SUBTITLE, COL_PROGRESS, COL_ARTWORK_URI, COL_PLAY_URI)

	/** Must match the validation Plume applies to item ids, tokens and artwork URIs. */
	val ID_REGEX = Regex("[A-Za-z0-9_-]{1,128}")
	val TOKEN_REGEX = Regex("[A-Za-z0-9_-]+")
	val ARTWORK_REGEX = Regex("content://dev[.]plume[.]jellyfin/artwork/[A-Za-z0-9_-]+")

	fun playUri(id: String) = "$SCHEME://play/$id"
	fun artworkUri(token: String) = "content://$AUTHORITY/$PATH_ARTWORK/$token"

	fun isValidId(id: String) = ID_REGEX.matches(id)
	fun isValidToken(token: String) = TOKEN_REGEX.matches(token)
}

/**
 * One continue-watching entry for the Plume provider. [artworkSourceUrl] is private
 * (server URL, may embed the access token via the SDK): it is only used while syncing
 * to download the poster and is never exposed through the provider cursor or URIs.
 */
@Serializable
data class PlumeCacheEntry(
	val id: String,
	val title: String,
	val subtitle: String = "",
	val progress: Float = 0f,
	val artworkToken: String? = null,
	val artworkSourceUrl: String? = null,
)

@Serializable
data class PlumeCacheFile(
	/**
	 * Key of the session this cache belongs to, in the form `<serverId>:<userId>`
	 * taken from `SessionRepository.currentSession`. Never exposed to Plume.
	 */
	val sessionKey: String? = null,
	/** Continue-watching list (the original field; kept for on-disk compatibility). */
	val entries: List<PlumeCacheEntry> = emptyList(),
	/** Watchlist (server favorites) list, under the same session key. */
	val watchlist: List<PlumeCacheEntry> = emptyList(),
) {
	/** Every artwork token referenced by either list. */
	val artworkTokens: Set<String>
		get() = (entries + watchlist).mapNotNull { it.artworkToken }.toSet()

	/** Whether [token] is referenced by either list. */
	fun hasArtworkToken(token: String) = token in artworkTokens
}

/**
 * Opaque artwork token derived from the item id and the private source URL.
 * Hex output always matches `[A-Za-z0-9_-]+` and reveals neither the server
 * nor the image tag/token inside the source URL.
 */
fun plumeArtworkToken(itemId: String, sourceUrl: String): String {
	val digest = MessageDigest.getInstance("SHA-256")
		.digest("$itemId\n$sourceUrl".toByteArray(Charsets.UTF_8))
	return digest.joinToString("") { "%02x".format(it) }.take(32)
}

/**
 * Private on-disk store for the Plume continue-watching feed.
 *
 * Chosen over SharedPreferences because the feed is a small structured list plus
 * artwork files that must be created/pruned together with the entries, and over
 * `org.json` because kotlinx.serialization is already a dependency and its pure-JVM
 * codec is unit-testable (the `org.json` Android stub is not). The file lives in
 * `filesDir/plume` (app-private) and is re-read on every access, so separate
 * instances (provider vs syncer) never serve stale in-memory snapshots.
 */
class PlumeContinueStore(
	private val baseDir: File,
) {
	constructor(context: android.content.Context) : this(File(context.filesDir, STORE_DIR))

	val artworkDir: File = File(baseDir, ARTWORK_DIR)
	private val cacheFile: File = File(baseDir, CACHE_FILE_NAME)
	private val lock = Any()

	private val json = Json {
		ignoreUnknownKeys = true
		encodeDefaults = true
	}

	/** Loads the cached feed from disk. Missing/corrupt cache loads as empty. */
	fun load(): PlumeCacheFile = synchronized(lock) {
		runCatching {
			if (!cacheFile.isFile) PlumeCacheFile() else json.decodeFromString(cacheFile.readText())
		}.getOrDefault(PlumeCacheFile())
	}

	/**
	 * Atomically replaces the cache (write temp file, then rename) and prunes
	 * artwork files that are no longer referenced by any entry.
	 */
	fun save(
		sessionKey: String?,
		entries: List<PlumeCacheEntry>,
		watchlist: List<PlumeCacheEntry> = emptyList(),
	) {
		synchronized(lock) {
			baseDir.mkdirs()
			val cache = PlumeCacheFile(sessionKey = sessionKey, entries = entries, watchlist = watchlist)
			val tmpFile = File(baseDir, "$CACHE_FILE_NAME.tmp")
			tmpFile.writeText(json.encodeToString(cache))
			if (!tmpFile.renameTo(cacheFile)) {
				cacheFile.writeText(json.encodeToString(cache))
				tmpFile.delete()
			}
			// Prune against the union of both lists: an artwork shared by the
			// continue-watching and watchlist entries must survive the save.
			pruneArtworkLocked(cache.artworkTokens)
		}
	}

	/** Deletes the cache file and every cached artwork. */
	fun clear() {
		synchronized(lock) {
			cacheFile.delete()
			File(baseDir, "$CACHE_FILE_NAME.tmp").delete()
			artworkDir.listFiles()?.forEach { it.delete() }
		}
	}

	/**
	 * Resolves an artwork token to its cached file. The token must fully match
	 * [PlumeContract.TOKEN_REGEX] and the resolved canonical path must stay inside
	 * the artwork directory, so a crafted token can never traverse outside it.
	 * Returns null when the token is invalid or no file exists for it.
	 */
	fun artworkFile(token: String): File? {
		if (!PlumeContract.isValidToken(token)) return null
		artworkDir.mkdirs()
		val file = File(artworkDir, "$token$ARTWORK_EXTENSION")
		val canonicalDir = artworkDir.canonicalPath
		if (!file.canonicalPath.startsWith("$canonicalDir${File.separator}")) return null
		return file.takeIf { it.isFile }
	}

	/** Returns the (not yet created) cache file a download for [token] should write to. */
	fun artworkFileForWrite(token: String): File {
		require(PlumeContract.isValidToken(token)) { "Invalid artwork token" }
		artworkDir.mkdirs()
		return File(artworkDir, "$token$ARTWORK_EXTENSION")
	}

	private fun pruneArtworkLocked(usedTokens: Set<String>) {
		artworkDir.listFiles()?.forEach { file ->
			val token = file.name.removeSuffix(ARTWORK_EXTENSION)
			val isStaleTemp = file.extension == "tmp"
			if (isStaleTemp || token !in usedTokens || !PlumeContract.isValidToken(token)) file.delete()
		}
	}

	companion object {
		const val STORE_DIR = "plume"
		private const val ARTWORK_DIR = "artwork"
		private const val CACHE_FILE_NAME = "continue_watching.json"
		const val ARTWORK_EXTENSION = ".img"
	}
}
