package org.jellyfin.androidtv.ui.modern

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType

class ModernBadgesTests : FunSpec({
	test("Audio selection respects the source index even for non-contiguous stream IDs") {
		fun track(id: Int, default: Boolean) = mockk<MediaStream> {
			every { type } returns MediaStreamType.AUDIO
			every { index } returns id
			every { isDefault } returns default
		}
		val tracks = listOf(track(4, false), track(7, true))
		tracks.preferredStream(MediaStreamType.AUDIO, 4)?.index shouldBe 4
		tracks.preferredStream(MediaStreamType.AUDIO, 8)?.index shouldBe 7
		tracks.preferredStream(MediaStreamType.VIDEO) shouldBe null
	}

	test("Missing streams and SDR do not imply HDR") {
		rangeBadge(null, null) shouldBe null
		rangeBadge("", VideoRangeType.UNKNOWN) shouldBe null
		rangeBadge(null, VideoRangeType.SDR) shouldBe null
		rangeBadge(null, VideoRangeType.HDR10) shouldBe "HDR10"
		rangeBadge(null, VideoRangeType.HDR10_PLUS) shouldBe "HDR10+"
		rangeBadge(null, VideoRangeType.DOVI_WITH_HDR10) shouldBe "Dolby Vision"
		rangeBadge("Dolby Vision Profile 8", null) shouldBe "Dolby Vision"
	}

	test("Audio labels use known codecs and explicit profiles") {
		audioBadge(null, null) shouldBe null
		audioBadge("unknown", null) shouldBe null
		audioBadge("eac3", null) shouldBe "Dolby Digital+"
		audioBadge("EAC3", "Dolby Atmos") shouldBe "Dolby Atmos"
		audioBadge("aac", "LC") shouldBe "AAC"
	}
})
