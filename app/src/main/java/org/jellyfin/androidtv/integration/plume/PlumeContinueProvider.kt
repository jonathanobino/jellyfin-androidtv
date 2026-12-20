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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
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
 * it never touches the network. When the current session belongs
 * to another server/user, the cache is cleared and an empty cursor returned;
 * while a session restore is in flight the cached feed is served as-is, and
 * while a session switch is in progress nothing is served but the cache is
 * left untouched.
 * `openFile()` only serves artwork files indexed by opaque token in that cache.
 */
class PlumeContinueProvider : ContentProvider(), KoinComponent {
	private val sessionRepository by inject<SessionRepository>()
	private val api by inject<ApiClient>()
	private val syncer by inject<PlumeContinueSyncer>()

	private val providerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	private lateinit var store: PlumeContinueStore

	private enum class SessionState {
		/** Current session matches the cache (or the cache is untagged). */
		VALID,

		/** Session is definitely absent, unusable, or belongs to another server/user. */
		INVALID,

		/** Session restore is in flight: serve the on-disk cache as-is. */
		RESTORING,

		/** Session state cannot be determined yet (switching session, or Koin unavailable). */
		UNKNOWN,
	}

	override fun onCreate(): Boolean {
		store = PlumeContinueStore(context ?: return false)
		watchSessionReady()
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

			SessionState.VALID, SessionState.RESTORING -> when (uriMatcher.match(uri)) {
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

	/**
	 * When this process was spawned by Plume's query (no UI launch), the session
	 * restore finishes asynchronously after early queries have already answered
	 * empty. As soon as a session is READY: if the cache already belongs to it,
	 * just notify so Plume re-reads it; otherwise sync (which clears a foreign
	 * cache, loads fresh data and notifies). Serialized with the UI triggers.
	 */
	private fun watchSessionReady() {
		providerScope.launch {
			runCatching {
				combine(sessionRepository.state, sessionRepository.currentSession) { state, session ->
					if (state == SessionRepositoryState.READY) session else null
				}.filterNotNull().distinctUntilChangedBy { "${it.serverId}:${it.userId}" }
					.collect { session ->
						val key = "${session.serverId}:${session.userId}"
						if (store.load().sessionKey == key) notifyChanged() else syncer.sync()
					}
			}
		}

		// If the one-shot restore at process start failed (e.g. the provider process
		// was spawned by a launcher query before the network/server was reachable),
		// the session stays null forever and the collector above never emits. Retry
		// the restore periodically while a cached feed expects a session, so the
		// feed recovers on its own once the network/server is back.
		providerScope.launch {
			// Start the interval now so we don't duplicate the one-shot restore
			// that SessionInitializer runs at process start.
			var lastRestoreAttempt = System.currentTimeMillis()
			while (true) {
				val now = System.currentTimeMillis()
				if (now - lastRestoreAttempt >= RESTORE_RETRY_INTERVAL_MS) {
					lastRestoreAttempt = now
					runCatching {
						if (sessionRepository.state.value == SessionRepositoryState.READY &&
							sessionRepository.currentSession.value == null &&
							store.load().sessionKey != null
						) {
							sessionRepository.restoreSession(destroyOnly = false)
						}
					}
				}
				delay(RESTORE_POLL_MS)
			}
		}
	}

	private fun notifyChanged() {
		PlumeContract.ENDPOINT_URIS.forEach { uri ->
			runCatching { context?.contentResolver?.notifyChange(uri, null) }
		}
	}

	private fun sessionState(cache: PlumeCacheFile): SessionState = runCatching {
		val session = sessionRepository.currentSession.value
		when {
			sessionRepository.state.value == SessionRepositoryState.RESTORING_SESSION -> SessionState.RESTORING
			sessionRepository.state.value != SessionRepositoryState.READY -> SessionState.UNKNOWN
			// No usable session yet: if a cache exists it may belong to a session that
			// failed to restore (or is about to be retried) — serve nothing, but never
			// wipe it as if logged out.
			session == null || !api.isUsable ->
				if (cache.sessionKey != null) SessionState.UNKNOWN else SessionState.INVALID
			cache.sessionKey != null && cache.sessionKey != "${session.serverId}:${session.userId}" ->
				SessionState.INVALID

			else -> SessionState.VALID
		}
	}.getOrDefault(SessionState.UNKNOWN)

	companion object {
		private const val MATCH_CONTINUE_WATCHING = 1
		private const val MATCH_ARTWORK = 2
		private const val MATCH_WATCHLIST = 3

		private const val RESTORE_POLL_MS = 2_000L
		private const val RESTORE_RETRY_INTERVAL_MS = 15_000L

		private val uriMatcher = UriMatcher(UriMatcher.NO_MATCH).apply {
			addURI(PlumeContract.AUTHORITY, PlumeContract.PATH_CONTINUE_WATCHING, MATCH_CONTINUE_WATCHING)
			addURI(PlumeContract.AUTHORITY, PlumeContract.PATH_WATCHLIST, MATCH_WATCHLIST)
			addURI(PlumeContract.AUTHORITY, "${PlumeContract.PATH_ARTWORK}/*", MATCH_ARTWORK)
		}
	}
}
