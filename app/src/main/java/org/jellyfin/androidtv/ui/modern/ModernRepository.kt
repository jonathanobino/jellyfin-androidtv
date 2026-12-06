package org.jellyfin.androidtv.ui.modern

import kotlinx.coroutines.flow.first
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

internal data class ModernRow(val title: String, val items: List<BaseItemDto>, val libraries: Boolean = false)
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
	private val label: (Int) -> String,
) {
	suspend fun home(): ModernData {
		val libraries = views.views.first().filter { it.collectionType in setOf(CollectionType.MOVIES, CollectionType.TVSHOWS) }
		val rows = mutableListOf<ModernRow>()
		for (section in preferences.activeHomesections.distinct()) when (section) {
			HomeSectionType.CONTINUE_UNIFIED -> rows.add(ModernRow(label(org.jellyfin.androidtv.R.string.home_section_continue_unified), ContinueWatchingRepository(api).load()))
			HomeSectionType.RESUME -> rows.add(ModernRow(label(org.jellyfin.androidtv.R.string.lbl_continue_watching), api.itemsApi.getResumeItems(
				mediaTypes = listOf(MediaType.VIDEO), limit = 50, imageTypeLimit = 1, fields = ItemRepository.browseFields,
			).content.items))
			HomeSectionType.NEXT_UP -> rows.add(ModernRow(label(org.jellyfin.androidtv.R.string.lbl_next_up), api.tvShowsApi.getNextUp(
				limit = 50, imageTypeLimit = 1, fields = ItemRepository.browseFields, enableResumable = false,
			).content.items))
			HomeSectionType.LIBRARY_BUTTONS, HomeSectionType.LIBRARY_TILES_SMALL -> rows.add(ModernRow(label(org.jellyfin.androidtv.R.string.lbl_my_media), libraries, true))
			HomeSectionType.LATEST_MEDIA -> for (library in libraries.filterNot { it.id in users.currentUser.value?.configuration?.latestItemsExcludes.orEmpty() }) {
				rows.add(ModernRow(library.name.orEmpty(), api.userLibraryApi.getLatestMedia(
					parentId = library.id, limit = 20, imageTypeLimit = 1, fields = ItemRepository.browseFields,
				).content))
			}
			else -> Unit // Audio, books and Live TV remain available in the classic interface.
		}
		return ModernData(rows = rows.filter { it.items.isNotEmpty() })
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

	suspend fun detail(id: UUID, season: UUID?): ModernData {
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
			return ModernData(detail = item, items = episodes, seasons = seasons, playItem = next ?: episodes.firstOrNull(), selectedSeason = selectedSeason)
		}
		val similar = try {
			api.libraryApi.getSimilarItems(itemId = item.id, limit = 12, fields = ItemRepository.browseFields).content.items
		} catch (_: ApiClientException) { emptyList() }
		return ModernData(detail = item, items = similar, playItem = item)
	}
}
