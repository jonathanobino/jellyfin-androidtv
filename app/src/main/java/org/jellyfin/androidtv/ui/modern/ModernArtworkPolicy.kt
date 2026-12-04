package org.jellyfin.androidtv.ui.modern

import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.apiclient.parentBackdropImages
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType

internal object ModernArtworkPolicy {
	const val WIDTH = 960
	const val HEIGHT = 540
	const val FOCUS_DELAY_MS = 450L

	fun backdrop(item: BaseItemDto, enabled: Boolean) = if (!enabled) null else {
		item.itemBackdropImages.firstOrNull()
			?: item.parentBackdropImages.firstOrNull()
			?: item.itemImages[ImageType.THUMB]
	}
}
