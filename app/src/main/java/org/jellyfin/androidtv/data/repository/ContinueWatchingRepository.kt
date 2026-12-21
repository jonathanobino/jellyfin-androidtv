package org.jellyfin.androidtv.data.repository

import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType

/** Shared source for the home row and future launcher integration. No cross-user cache. */
class ContinueWatchingRepository(private val api: ApiClient) {
	suspend fun load(): List<BaseItemDto> = load(LIMIT)

	suspend fun load(limit: Int): List<BaseItemDto> {
		val sessionToken = api.accessToken
		val resume = api.itemsApi.getResumeItems(
			limit = limit,
			fields = ItemRepository.browseFields,
			imageTypeLimit = 1,
			enableTotalRecordCount = false,
			mediaTypes = listOf(MediaType.VIDEO),
			excludeItemTypes = setOf(BaseItemKind.AUDIO_BOOK),
		).content.items
		check(api.accessToken == sessionToken) { "Session changed while loading Continue" }
		val next = api.tvShowsApi.getNextUp(
			limit = limit,
			fields = ItemRepository.browseFields,
			imageTypeLimit = 1,
			enableResumable = false,
		).content.items
		check(api.accessToken == sessionToken) { "Session changed while loading Continue" }
		return merge(resume, next, limit)
	}

	companion object {
		const val LIMIT = 50

		/** TV first, then movies; preserve source order per group and prefer resumed episodes. */
		fun merge(resume: List<BaseItemDto>, next: List<BaseItemDto>, limit: Int = LIMIT): List<BaseItemDto> {
			val ids = mutableSetOf<java.util.UUID>()
			val series = mutableSetOf<java.util.UUID>()
			return (resume + next).filter { item ->
				val completed = item.userData?.played == true && (item.userData?.playbackPositionTicks ?: 0L) == 0L
				if (completed || !ids.add(item.id)) return@filter false
				val seriesId = item.seriesId.takeIf { item.type == BaseItemKind.EPISODE }
				seriesId == null || series.add(seriesId)
			}.sortedBy { item ->
				when (item.type) {
					BaseItemKind.EPISODE, BaseItemKind.SERIES -> 0
					BaseItemKind.MOVIE -> 1
					else -> 2
				}
			}.take(limit)
		}
	}
}
