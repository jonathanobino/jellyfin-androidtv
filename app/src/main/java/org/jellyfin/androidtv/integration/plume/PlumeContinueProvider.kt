package org.jellyfin.androidtv.integration.plume

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import org.jellyfin.androidtv.util.sdk.isUsable
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.FileNotFoundException

/**
 * Read-only provider serving two feeds to the Plume launcher on API 22, where
 * `TvContract.WatchNextPrograms` does not exist: continue-watching at
 * `content://dev.plume.jellyfin/v1/continue_watching` and the watchlist
 * (server favorites) at `content://dev.plume.jellyfin/v1/watchlist`, with
 * identical columns. This is intentionally separate from the Leanback
 * `WatchNextPrograms` path (API 26+), which is left untouched.
 *
 * `query()` only reads the private local cache written by [PlumeContinueSyncer]:
 * it never touches the network. When the current session is missing or belongs
 * to another server/user, the cache is cleared and an empty cursor returned.
 * `openFile()` only serves artwork files indexed by opaque token in that cache.
 */
class PlumeContinueProvider : ContentProvider(), KoinComponent {
	private val sessionRepository by inject<SessionRepository>()
	private val api by inject<ApiClient>()

	private lateinit var store: PlumeContinueStore

	private enum class SessionState {
		/** Current session matches the cache (or the cache is untagged). */
		VALID,

		/** Session is definitely absent, unusable, or belongs to another server/user. */
		INVALID,

		/** Session state cannot be determined yet (still restoring, or Koin unavailable). */
		UNKNOWN,
	}

	override fun onCreate(): Boolean {
		store = PlumeContinueStore(context ?: return false)
		return true
	}

	override fun getType(uri: Uri): String? = when (uriMatcher.match(uri)) {
		MATCH_CONTINUE_WATCHING -> "vnd.android.cursor.dir/dev.plume.jellyfin.continue_watching"
		MATCH_WATCHLIST -> "vnd.android.cursor.dir/dev.plume.jellyfin.watchlist"
		MATCH_ARTWORK -> "image/jpeg"
		else -> null
	}

	override fun query(
		uri: Uri,
		projection: Array<out String>?,
		selection: String?,
		selectionArgs: Array<out String>?,
		sortOrder: String?,
	): Cursor {
		val columns = projection?.filter { it in PlumeContract.COLUMNS }
			?.takeIf { it.isNotEmpty() }
			?: PlumeContract.COLUMNS

		val cache = store.load()
		val entries = when (sessionState(cache)) {
			SessionState.INVALID -> {
				// No usable session, or the cache belongs to another
				// server/user: never leak the previous session's feed.
				store.clear()
				emptyList()
			}

			SessionState.VALID -> when (uriMatcher.match(uri)) {
				MATCH_WATCHLIST -> cache.watchlist
				MATCH_CONTINUE_WATCHING -> cache.entries
				else -> emptyList()
			}

			// Session restore in flight / Koin not ready: serve nothing yet,
			// but do not wipe a cache that may belong to the restoring session.
			SessionState.UNKNOWN -> emptyList()
		}

		val rows = PlumeContinueMapper.buildRows(entries.take(PlumeContract.MAX_ITEMS)) { token ->
			store.artworkFile(token) != null
		}
		val cursor = MatrixCursor(columns.toTypedArray())
		rows.forEach { row ->
			cursor.addRow(columns.map { row[it] }.toTypedArray<Any?>())
		}
		cursor.setNotificationUri(context?.contentResolver, uri)
		return cursor
	}

	override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
		if (mode != "r") return null
		if (uriMatcher.match(uri) != MATCH_ARTWORK) return null

		// Only tokens present in the private cache are servable. The raw token
		// is never used as a path without this lookup and regex validation
		// inside the store (no path traversal, no server URL/token exposure).
		val token = uri.lastPathSegment ?: return null
		if (!PlumeContract.isValidToken(token)) return null
		val known = store.load().hasArtworkToken(token)
		if (!known) return null

		val file = store.artworkFile(token) ?: throw FileNotFoundException("No cached artwork for token")
		return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
	}

	// Read-only provider: Plume never writes to the source apps.
	override fun insert(uri: Uri, values: ContentValues?): Uri? = null
	override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
	override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

	private fun sessionState(cache: PlumeCacheFile): SessionState = runCatching {
		val session = sessionRepository.currentSession.value
		when {
			sessionRepository.state.value != SessionRepositoryState.READY -> SessionState.UNKNOWN
			session == null || !api.isUsable -> SessionState.INVALID
			cache.sessionKey != null && cache.sessionKey != "${session.serverId}:${session.userId}" ->
				SessionState.INVALID

			else -> SessionState.VALID
		}
	}.getOrDefault(SessionState.UNKNOWN)

	companion object {
		private const val MATCH_CONTINUE_WATCHING = 1
		private const val MATCH_ARTWORK = 2
		private const val MATCH_WATCHLIST = 3

		private val uriMatcher = UriMatcher(UriMatcher.NO_MATCH).apply {
			addURI(PlumeContract.AUTHORITY, PlumeContract.PATH_CONTINUE_WATCHING, MATCH_CONTINUE_WATCHING)
			addURI(PlumeContract.AUTHORITY, PlumeContract.PATH_WATCHLIST, MATCH_WATCHLIST)
			addURI(PlumeContract.AUTHORITY, "${PlumeContract.PATH_ARTWORK}/*", MATCH_ARTWORK)
		}
	}
}
