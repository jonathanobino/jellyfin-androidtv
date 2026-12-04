package org.jellyfin.androidtv.ui.modern

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import java.util.UUID

class ModernArtworkPolicyTests : FunSpec({
	test("disabled backgrounds never select an image") {
		val item = BaseItemDto(type = BaseItemKind.MOVIE, id = UUID.randomUUID(), backdropImageTags = listOf("background"))
		ModernArtworkPolicy.backdrop(item, false) shouldBe null
	}
	test("hero uses only the first own backdrop") {
		val id = UUID.randomUUID()
		val item = BaseItemDto(type = BaseItemKind.MOVIE, id = id, backdropImageTags = listOf("first", "second"),
			parentBackdropItemId = UUID.randomUUID(), parentBackdropImageTags = listOf("parent"))
		val image = ModernArtworkPolicy.backdrop(item, true)
		image?.item shouldBe id
		image?.tag shouldBe "first"
		image?.index shouldBe 0
	}
	test("episode can reuse a parent backdrop") {
		val parent = UUID.randomUUID()
		val item = BaseItemDto(type = BaseItemKind.MOVIE, id = UUID.randomUUID(), parentBackdropItemId = parent, parentBackdropImageTags = listOf("parent"))
		ModernArtworkPolicy.backdrop(item, true)?.item shouldBe parent
	}
	test("portrait-only items do not load a full-screen portrait") {
		val item = BaseItemDto(type = BaseItemKind.MOVIE, id = UUID.randomUUID(), imageTags = mapOf(ImageType.PRIMARY to "portrait"))
		ModernArtworkPolicy.backdrop(item, true) shouldBe null
	}
})
