package org.jellyfin.androidtv.integration.plume

import android.content.Context
import android.graphics.Bitmap
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.toBitmap as coilToBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import org.jellyfin.androidtv.data.repository.ContinueWatchingRepository
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.util.sdk.isUsable
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import timber.log.Timber
import java.io.File

/**
 * Refreshes both private Plume feeds and downloads posters into the store:
 * continue-watching from `ContinueWatchingRepository.load()` (which owns
 * merge/resume-next-up ordering and dedup) and the watchlist from the server
 * favorites query in [loadFavorites]. Runs off the binder thread; the provider
 * itself only ever reads the local cache.
 *
 * Session identity comes from `SessionRepository.currentSession`
 * (`<serverId>:<userId>`), the same session `SessionRepositoryImpl` applies to the
 * shared [ApiClient]. A cache written for another server/user is cleared before
 * new data is written, and with no usable session the cache is emptied.
 */
class PlumeContinueSyncer(
	private val context: Context,
	private val api: ApiClient,
	private val sessionRepository: SessionRepository,
	private val store: PlumeContinueStore,
	private val imageLoader: ImageLoader,
) {
	// Serializes syncs: the UI session-start trigger and the provider's
	// session-ready collector can race when this process was spawned by Plume.
	private val syncMutex = Mutex()

	suspend fun sync() = syncMutex.withLock { syncInternal() }

	private suspend fun syncInternal() = withContext(Dispatchers.IO) {
		runCatching {
			// A session restore may still be in flight at process start: skip
			// without touching the cache instead of mistaking it for a logout.
			if (sessionRepository.state.value != SessionRepositoryState.READY) return@runCatching

			val sessionKey = currentSessionKey()
			if (sessionKey == null) {
				store.clear()
				notifyChanged()
				return@runCatching
			}

			val existing = store.load()
			if (existing.sessionKey != null && existing.sessionKey != sessionKey) {
				Timber.i("Plume cache belongs to another session, clearing it before sync")
				store.clear()
			}

			val continueItems = ContinueWatchingRepository(api).load().take(PlumeContract.MAX_ITEMS)
			// Fetch generously (50) so mapping drops can still fill the published
			// 20; dedup by id here, publish at most MAX_ITEMS per list.
			val watchlistItems = PlumeContinueMapper.dedupById(loadFavorites())
				.take(PlumeContract.MAX_ITEMS)

			// The session may have changed while loading: never persist the old
			// user's feed under the new session (or vice versa).
			if (currentSessionKey() != sessionKey) {
				Timber.w("Session changed during Plume sync, discarding result")
				store.clear()
				notifyChanged()
				return@runCatching
			}

			// Publish the rows first (artwork files may still be missing; the
			// provider hides artwork_uri until the file exists), then download
			// the missing artwork and publish again. Continue-watching runs
			// first, so a favorite sharing the same deterministic token reuses
			// the file instead of downloading its poster twice.
			val entries = buildEntries(continueItems)
			val watchlist = buildEntries(watchlistItems)

			store.save(sessionKey, entries, watchlist)
			notifyChanged()

			val entriesWithArtwork = downloadArtwork(entries)
			val watchlistWithArtwork = downloadArtwork(watchlist)
			if (entriesWithArtwork != entries || watchlistWithArtwork != watchlist) {
				store.save(sessionKey, entriesWithArtwork, watchlistWithArtwork)
				notifyChanged()
			}

			Timber.d(
				"Plume sync complete: ${entries.size} continue-watching, ${watchlist.size} watchlist entries"
			)
		}.onFailure { error ->
			if (error is CancellationException) throw error
			Timber.w(error, "Plume sync failed")
		}
	}

	/**
	 * Server favorites for the watchlist, following the existing favorites query
	 * pattern in `BrowsingUtils.createFavoriteItemsRequest` (recursive,
	 * `ItemFilter.IS_FAVORITE`, `ItemSortBy.SORT_NAME`, `imageTypeLimit = 1`),
	 * adapted to a global (all-libraries) query like the continue-watching one:
	 * light `ItemRepository.browseFields`, no parent library.
	 *
	 * Item types are restricted to MOVIE/SERIES/EPISODE instead of the
	 * `mediaTypes = VIDEO` filter used by `ContinueWatchingRepository`: on the
	 * server a Series has no `MediaType.Video`, so that filter would drop
	 * favorited series — the most common watchlist entries. AUDIO_BOOK is
	 * excluded explicitly, mirroring the continue-watching query.
	 */
	private suspend fun loadFavorites(): List<BaseItemDto> =
		api.itemsApi.getItems(
			limit = FAVORITES_FETCH_LIMIT,
			fields = ItemRepository.browseFields,
			imageTypeLimit = 1,
			recursive = true,
			filters = setOf(ItemFilter.IS_FAVORITE),
			includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE),
			excludeItemTypes = setOf(BaseItemKind.AUDIO_BOOK),
			sortBy = setOf(ItemSortBy.SORT_NAME),
			sortOrder = setOf(SortOrder.ASCENDING),
		).content.items

	/** Maps items to publishable entries. Artwork is downloaded separately, in phase 2. */
	private fun buildEntries(items: List<BaseItemDto>): List<PlumeCacheEntry> =
		items.mapNotNull { item ->
			val sourceUrl = runCatching { PlumeContinueMapper.imageUrl(item, api) }
				.getOrNull()
			PlumeContinueMapper.toEntry(item, sourceUrl)
		}

	/**
	 * Downloads each entry's poster (unless already cached on disk) and drops the
	 * artwork token for entries whose poster could not be fetched.
	 */
	private suspend fun downloadArtwork(entries: List<PlumeCacheEntry>): List<PlumeCacheEntry> =
		entries.map { entry ->
			val token = entry.artworkToken ?: return@map entry
			if (ensureArtwork(entry, token)) {
				entry
			} else {
				// Poster unavailable: keep the entry, expose no artwork.
				entry.copy(artworkToken = null, artworkSourceUrl = null)
			}
		}

	/** `<serverId>:<userId>` of the current session, or null when there is none usable. */
	private fun currentSessionKey(): String? {
		val session = sessionRepository.currentSession.value ?: return null
		if (!api.isUsable) return null
		return "${session.serverId}:${session.userId}"
	}

	/**
	 * Downloads the poster for [entry] into the private store unless the cached
	 * file for its (deterministic) token already exists. Uses the app-wide Coil
	 * [ImageLoader], i.e. the same authenticated OkHttp stack (`OkHttpFactory`
	 * via `HttpClientOptions`) the rest of the app uses for server images
	 * (see `integration/provider/ImageProvider`), so authentication is preserved
	 * without exposing the raw URL anywhere near Plume.
	 */
	private suspend fun ensureArtwork(entry: PlumeCacheEntry, token: String): Boolean {
		val sourceUrl = entry.artworkSourceUrl ?: return false
		store.artworkFile(token)?.let { existing ->
			if (existing.length() > 0L) return true
		}

		val target = store.artworkFileForWrite(token)
		val tmp = File(store.artworkDir, "$token.img.tmp")
		return try {
			val result = imageLoader.execute(
				ImageRequest.Builder(context)
					.data(sourceUrl)
					.size(PlumeContinueMapper.ARTWORK_MAX_WIDTH, PlumeContinueMapper.ARTWORK_MAX_WIDTH)
					// The files in the plume store are the cache: keep the decoded
					// bitmaps out of the app-wide Coil caches entirely.
					.memoryCachePolicy(CachePolicy.DISABLED)
					.diskCachePolicy(CachePolicy.DISABLED)
					.build()
			)
			val bitmap: Bitmap = result.image?.coilToBitmap() ?: return false
			tmp.outputStream().use { output ->
				bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
			}
			bitmap.recycle()
			if (tmp.length() <= 0L) return false
			if (target.exists()) target.delete()
			tmp.renameTo(target) && target.length() > 0L
		} catch (error: CancellationException) {
			throw error
		} catch (error: Exception) {
			Timber.w(error, "Failed to download Plume artwork for ${entry.id}")
			false
		} finally {
			// On success the temp file was already renamed away; on failure drop it.
			if (tmp.exists()) tmp.delete()
		}
	}

	/** Notifies both endpoints so Plume refreshes its two rows after every sync. */
	private fun notifyChanged() {
		PlumeContract.ENDPOINT_URIS.forEach { uri ->
			runCatching {
				context.contentResolver.notifyChange(uri, null)
			}.onFailure { Timber.w(it, "Failed to notify Plume of change on $uri") }
		}
	}

	private companion object {
		const val JPEG_QUALITY = 85

		/** Favorites fetched per sync before dedup/capping to the published 20. */
		const val FAVORITES_FETCH_LIMIT = 50
	}
}
