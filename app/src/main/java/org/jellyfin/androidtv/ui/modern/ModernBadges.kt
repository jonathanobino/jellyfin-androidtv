package org.jellyfin.androidtv.ui.modern

import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType

internal fun List<MediaStream>.preferredStream(type: MediaStreamType, index: Int? = null): MediaStream? =
	index?.let { id -> firstOrNull { it.type == type && it.index == id } }
		?: firstOrNull { it.type == type && it.isDefault }
		?: firstOrNull { it.type == type }

internal fun rangeBadge(dolbyVisionTitle: String?, range: VideoRangeType?): String? = when {
	!dolbyVisionTitle.isNullOrBlank() -> "Dolby Vision"
	range == null || range == VideoRangeType.UNKNOWN || range == VideoRangeType.SDR -> null
	range == VideoRangeType.HDR10_PLUS -> "HDR10+"
	range.name.startsWith("DOVI") -> "Dolby Vision"
	else -> range.serialName.uppercase()
}

internal fun audioBadge(codec: String?, profile: String?): String? = when {
	profile?.contains("Dolby Atmos", ignoreCase = true) == true -> "Dolby Atmos"
	profile?.contains("DTS:X", ignoreCase = true) == true -> "DTS:X"
	profile?.contains("DTS-HD", ignoreCase = true) == true -> "DTS-HD"
	else -> when (val format = codec?.trim()?.uppercase()) {
		null, "", "UNKNOWN" -> null
		"EAC3" -> "Dolby Digital+"
		"AC3" -> "Dolby Digital"
		"TRUEHD" -> "Dolby TrueHD"
		"DCA" -> "DTS"
		else -> format
	}
}
