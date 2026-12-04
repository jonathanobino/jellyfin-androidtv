package org.jellyfin.androidtv.ui.itemhandling

import android.content.Context
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.util.ImageHelper
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.apiclient.parentBackdropImages
import org.jellyfin.androidtv.util.apiclient.parentImages
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType as ApiImageType

/** Fixed-size landscape cards for the additional home section. */
class ContinueWatchingRowItem(item: BaseItemDto) : BaseItemDtoBaseRowItem(item, staticHeight = true) {
	override fun getImageUrl(context: Context, imageHelper: ImageHelper, imageType: ImageType, fillWidth: Int, fillHeight: Int): String? {
		val item = baseItem ?: return null
		val image = item.itemImages[ApiImageType.THUMB]
			?: item.itemImages[ApiImageType.PRIMARY].takeIf { item.type == BaseItemKind.EPISODE }
			?: item.itemBackdropImages.firstOrNull()
			?: item.parentImages[ApiImageType.THUMB]
			?: item.parentBackdropImages.firstOrNull()
			?: item.itemImages[ApiImageType.PRIMARY]
		return image?.let { imageHelper.getImageUrl(it, fillWidth, fillHeight) }
	}
}
