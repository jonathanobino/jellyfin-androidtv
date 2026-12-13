package org.jellyfin.androidtv.integration.plume

import org.jellyfin.androidtv.util.apiclient.JellyfinImage
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.apiclient.parentBackdropImages
import org.jellyfin.androidtv.util.apiclient.parentImages
import org.jellyfin.androidtv.util.apiclient.seriesPrimaryImage
import org.jellyfin.androidtv.util.apiclient.seriesThumbImage
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType

/**
 * Maps Jellyfin items (from `ContinueWatchingRepository.load()`, which already owns
 * ordering and dedup) to Plume feed entries. Pure functions so they are unit-testable
 * without Android or a network.
 */
object PlumeContinueMapper {
	/** Width requested from the server for downloaded posters. */
	const val ARTWORK_MAX_WIDTH = 640

	/** Episode title is the series name when known, otherwise the item name. */
	fun title(item: BaseItemDto): String {
		val candidate = if (item.type == BaseItemKind.EPISODE) {
			item.seriesName?.takeIf { it.isNotBlank() } ?: item.name
		} else {
			item.name
		}
		return candidate.orEmpty().trim()
	}

	/**
	 * Episodes: `S<parentIndexNumber> · E<indexNumber> — <episode name>`, omitting
	 * null parts. Other items: production year (falling back to premiere date year),
	 * or empty when unknown.
	 */
	fun subtitle(item: BaseItemDto): String {
		if (item.type == BaseItemKind.EPISODE) {
			val code = listOfNotNull(
				item.parentIndexNumber?.let { "S$it" },
				item.indexNumber?.let { "E$it" },
			).joinToString(" · ")
			val name = item.name.orEmpty().trim()
			return when {
				code.isNotEmpty() && name.isNotEmpty() -> "$code — $name"
				code.isNotEmpty() -> code
				else -> name
			}
		}
		val year = item.productionYear ?: item.premiereDate?.year
		return year?.toString().orEmpty()
	}

	/**
	 * Resume fraction `playbackPositionTicks / runTimeTicks`, clamped to 0..1.
	 * Next-up entries have no saved position and report 0.
	 */
	fun progress(item: BaseItemDto): Float {
		val position = item.userData?.playbackPositionTicks ?: return 0f
		val runtime = item.runTimeTicks ?: return 0f
		if (position <= 0L || runtime <= 0L) return 0f
		val fraction = position.toDouble() / runtime.toDouble()
		if (!fraction.isFinite()) return 0f
		return fraction.toFloat().coerceIn(0f, 1f)
	}

	/**
	 * Watchlist dedup: first occurrence per item id wins, server order preserved.
	 * (Continue-watching dedup/ordering stays owned by `ContinueWatchingRepository`.)
	 */
	fun dedupById(items: List<BaseItemDto>): List<BaseItemDto> = items.distinctBy { it.id }

	/**
	 * Artwork priority for Plume's wide (20:9) cards. Episodes keep their own
	 * primary first: it is already a 16:9 screenshot. Movies and series have a
	 * portrait primary (poster), whose centre slice in a wide card cuts off
	 * faces and often lands on dark areas, so landscape backdrop/thumb images
	 * win there and the poster is only a fallback.
	 */
	fun pickImage(item: BaseItemDto): JellyfinImage? {
		val landscape = listOfNotNull(
			item.itemBackdropImages.firstOrNull(),
			item.parentBackdropImages.firstOrNull(),
			item.itemImages[ImageType.THUMB],
			item.parentImages[ImageType.THUMB],
			item.seriesThumbImage,
		)
		val poster = listOfNotNull(
			item.itemImages[ImageType.PRIMARY],
			item.parentImages[ImageType.PRIMARY],
			item.seriesPrimaryImage,
		)
		return if (item.type == BaseItemKind.EPISODE) {
			listOfNotNull(
				item.itemImages[ImageType.PRIMARY],
				item.parentImages[ImageType.PRIMARY],
			).firstOrNull() ?: landscape.firstOrNull() ?: poster.firstOrNull()
		} else {
			landscape.firstOrNull() ?: poster.firstOrNull()
		}
	}

	/**
	 * Builds provider rows (column name -> string value) defensively: entries
	 * with an invalid id or blank title are dropped, artwork is only exposed
	 * when its token is valid and a cached file exists, and the private
	 * source URL / server token never appear. Progress is the 0..1 fraction
	 * rendered as a string, per the Plume contract. Pure, for unit tests.
	 */
	fun buildRows(
		entries: List<PlumeCacheEntry>,
		artworkAvailable: (String) -> Boolean,
	): List<Map<String, String?>> = entries.mapNotNull { entry ->
		if (!PlumeContract.isValidId(entry.id) || entry.title.isBlank()) return@mapNotNull null
		val token = entry.artworkToken
		val artworkUri = token?.takeIf {
			PlumeContract.isValidToken(it) && artworkAvailable(it)
		}?.let { PlumeContract.artworkUri(it) }
		mapOf(
			PlumeContract.COL_ID to entry.id,
			PlumeContract.COL_TITLE to entry.title.trim(),
			PlumeContract.COL_SUBTITLE to entry.subtitle,
			PlumeContract.COL_PROGRESS to entry.progress.coerceIn(0f, 1f).toString(),
			PlumeContract.COL_ARTWORK_URI to artworkUri,
			PlumeContract.COL_PLAY_URI to PlumeContract.playUri(entry.id),
		)
	}

	/** Private server URL for [pickImage], never exposed outside [PlumeContinueStore]. */
	fun imageUrl(item: BaseItemDto, api: ApiClient): String? =
		pickImage(item)?.getUrl(api, maxWidth = ARTWORK_MAX_WIDTH)

	/**
	 * Builds a feed entry, or null when the item cannot be exposed to Plume
	 * (invalid id or blank title). [sourceImageUrl] stays private in the store;
	 * only its opaque token is ever turned into an `artwork_uri`.
	 */
	fun toEntry(item: BaseItemDto, sourceImageUrl: String?): PlumeCacheEntry? {
		val id = item.id.toString()
		if (!PlumeContract.isValidId(id)) return null
		val title = title(item)
		if (title.isBlank()) return null
		return PlumeCacheEntry(
			id = id,
			title = title,
			subtitle = subtitle(item),
			progress = progress(item),
			artworkToken = sourceImageUrl?.let { plumeArtworkToken(id, it) },
			artworkSourceUrl = sourceImageUrl,
		)
	}
}
