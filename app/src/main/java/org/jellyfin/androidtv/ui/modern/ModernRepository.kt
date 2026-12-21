package org.jellyfin.androidtv.ui.modern

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.androidtv.data.repository.ContinueWatchingRepository
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.genresApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SortOrder
import java.util.UUID

@Serializable
internal data class ModernRow(val title: String, val items: List<BaseItemDto>, val libraries: Boolean = false, val key: String = title)
@Serializable
internal data class ModernHomeUpdate(val section: Int, val index: Int = 0, val row: ModernRow? = null, val failed: Boolean = false)
internal data class ModernData(
	val rows: List<ModernRow> = emptyList(),
	val items: List<BaseItemDto> = emptyList(),
	val detail: BaseItemDto? = null,
	val seasons: List<BaseItemDto> = emptyList(),
	val playItem: BaseItemDto? = null,
	val genres: List<String> = emptyList(),
	val total: Int = 0,
	val selectedSeason: UUID? = null,
	val title: String? = null,
)

internal class ModernRepository(
	private val api: ApiClient,
	private val preferences: UserSettingPreferences,
	private val views: UserViewsRepository,
	private val users: UserRepository,
	private val cache: ModernHomeCache? = null,
	private val label: (Int) -> String,
) {
	private companion object {
		const val HOME_ROW_LIMIT = 20
		val HOME_LIBRARY_TYPES = setOf(CollectionType.MOVIES, CollectionType.TVSHOWS)
	}

	private fun sessionCacheKey(): String? = runCatching {
		val token = api.accessToken ?: return null
		val baseUrl = api.baseUrl ?: ""
		"$baseUrl:$token"
	}.getOrNull()

	fun home() = channelFlow {
		val sections = preferences.activeHomesections.distinct()
		val homeCache = cache
		val cacheKey = homeCache?.let { sessionCacheKey() }
		val cached = if (homeCache != null && cacheKey != null) homeCache.load(cacheKey) else null
		cached?.updates?.forEach { update -> send(update) }

		val completedUpdates = mutableListOf<ModernHomeUpdate>()
		supervisorScope {
			val needsLibraries = sections.any { it in setOf(HomeSectionType.LIBRARY_BUTTONS, HomeSectionType.LIBRARY_TILES_SMALL, HomeSectionType.LATEST_MEDIA) }
			val libraries = if (needsLibraries) async {
				if (cached != null && cached.libraries.isNotEmpty()) {
					launch {
						runCatching {
							val fresh = views.views.first().filter { it.collectionType in HOME_LIBRARY_TYPES }
							if (homeCache != null && cacheKey != null) homeCache.saveLibraries(cacheKey, fresh)
						}
					}
					cached.libraries.filter { it.collectionType in HOME_LIBRARY_TYPES }
				} else {
					views.views.first().filter { it.collectionType in HOME_LIBRARY_TYPES }
				}
			} else null
			val latestRequests = Semaphore(3)
			suspend fun row(section: Int, index: Int = 0, load: suspend () -> ModernRow) {
				try {
					val update = ModernHomeUpdate(section, index, load().copy(key = "$section:$index"))
					completedUpdates += update
					send(update)
				} catch (error: CancellationException) {
					throw error
				} catch (error: Exception) {
					timber.log.Timber.w(error, "Unable to load modern home row %s:%s", section, index)
					send(ModernHomeUpdate(section, index, failed = true))
				}
			}
			// Launch Continue first, but retain the user's configured display order.
			sections.withIndex().sortedBy { if (it.value == HomeSectionType.CONTINUE_UNIFIED) 0 else 1 }.forEach { (position, section) ->
				launch {
					if (section == HomeSectionType.LATEST_MEDIA) {
						try {
							libraries!!.await().filterNot { it.id in users.currentUser.value?.configuration?.latestItemsExcludes.orEmpty() }.forEachIndexed { index, library ->
								launch { row(position, index) { latestRequests.withPermit {
									ModernRow(library.name.orEmpty(), api.userLibraryApi.getLatestMedia(
										parentId = library.id, limit = HOME_ROW_LIMIT, imageTypeLimit = 1, fields = ItemRepository.browseFields,
									).content)
								} } }
							}
						} catch (error: CancellationException) { throw error }
						catch (error: Exception) {
							timber.log.Timber.w(error, "Unable to load modern home libraries")
							send(ModernHomeUpdate(position, failed = true))
						}
					} else row(position) {
						when (section) {
							HomeSectionType.CONTINUE_UNIFIED -> ModernRow(label(org.jellyfin.androidtv.R.string.home_section_continue_unified), ContinueWatchingRepository(api).load(HOME_ROW_LIMIT))
							HomeSectionType.RESUME -> ModernRow(label(org.jellyfin.androidtv.R.string.lbl_continue_watching), api.itemsApi.getResumeItems(
								mediaTypes = listOf(MediaType.VIDEO), limit = HOME_ROW_LIMIT, imageTypeLimit = 1, fields = ItemRepository.browseFields,
							).content.items)
							HomeSectionType.NEXT_UP -> ModernRow(label(org.jellyfin.androidtv.R.string.lbl_next_up), api.tvShowsApi.getNextUp(
								limit = HOME_ROW_LIMIT, imageTypeLimit = 1, fields = ItemRepository.browseFields, enableResumable = false,
							).content.items)
							HomeSectionType.LIBRARY_BUTTONS, HomeSectionType.LIBRARY_TILES_SMALL -> ModernRow(label(org.jellyfin.androidtv.R.string.lbl_my_media), libraries!!.await(), true)
							else -> ModernRow("", emptyList())
						}
					}
				}
			}
		}
		if (homeCache != null && cacheKey != null) homeCache.saveUpdates(cacheKey, completedUpdates)
	}

	suspend fun browse(kind: String, id: UUID?, query: String, genre: String?, newest: Boolean, start: Int, limit: Int): ModernData {
		val types = when (kind) {
			"movies" -> listOf(BaseItemKind.MOVIE)
			"series" -> listOf(BaseItemKind.SERIES)
			"search" -> listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE)
			else -> listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)
		}
		if (kind == "search" && query.isBlank()) return ModernData()
		val response = api.itemsApi.getItems(
			parentId = id,
			searchTerm = query.takeIf { kind == "search" },
			includeItemTypes = types,
			recursive = true,
			genres = genre?.let(::listOf),
			sortBy = if (newest) listOf(ItemSortBy.DATE_CREATED) else listOf(ItemSortBy.SORT_NAME),
			sortOrder = listOf(if (newest) SortOrder.DESCENDING else SortOrder.ASCENDING),
			startIndex = start, limit = limit, imageTypeLimit = 1, fields = ItemRepository.browseFields,
		).content
		val genres = if (kind != "search" && start == 0) api.genresApi.getGenres(
			parentId = id, includeItemTypes = types, sortBy = listOf(ItemSortBy.SORT_NAME),
		).content.items.mapNotNull { it.name } else emptyList()
		val title = if (kind == "library" && id != null && start == 0) api.userLibraryApi.getItem(id).content.name else null
		return ModernData(items = response.items, total = response.totalRecordCount ?: response.items.size, genres = genres, title = title)
	}

	suspend fun detail(id: UUID, season: UUID?, related: List<BaseItemDto>? = null): ModernData {
		val item = api.userLibraryApi.getItem(id).content
		if (item.type == BaseItemKind.SERIES || item.type == BaseItemKind.SEASON) {
			val seriesId = if (item.type == BaseItemKind.SERIES) item.id else item.seriesId ?: item.id
			val seasons = api.tvShowsApi.getSeasons(seriesId = seriesId).content.items
			val next = api.tvShowsApi.getNextUp(seriesId = seriesId, limit = 1, enableResumable = true).content.items.firstOrNull()
			val selectedSeason = season?.takeIf { id -> seasons.any { it.id == id } }
				?: if (item.type == BaseItemKind.SEASON) item.id else seasons.firstOrNull { it.indexNumber == next?.parentIndexNumber }?.id ?: seasons.firstOrNull()?.id
			val episodes = api.tvShowsApi.getEpisodes(
				seriesId = seriesId, seasonId = selectedSeason, isMissing = false,
				fields = ItemRepository.browseFields, imageTypeLimit = 1,
			).content.items
			return ModernData(detail = item, items = episodes, seasons = seasons, playItem = selectSeasonPlayItem(episodes, next), selectedSeason = selectedSeason)
		}
		val similar = related ?: try {
			api.libraryApi.getSimilarItems(itemId = item.id, limit = 12, fields = ItemRepository.browseFields).content.items
		} catch (_: ApiClientException) { emptyList() }
		return ModernData(detail = item, items = similar, playItem = item)
	}
}

/** Playback must always target an episode in the displayed season. */
internal fun selectSeasonPlayItem(episodes: List<BaseItemDto>, next: BaseItemDto?): BaseItemDto? =
	episodes.firstOrNull { it.id == next?.id }
		?: episodes.firstOrNull { (it.userData?.playbackPositionTicks ?: 0L) > 0L }
		?: episodes.firstOrNull { it.userData?.played != true }
		?: episodes.firstOrNull()
