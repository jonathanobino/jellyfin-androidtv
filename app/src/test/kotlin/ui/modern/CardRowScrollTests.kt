package org.jellyfin.androidtv.ui.modern

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class CardRowScrollTests : FunSpec({
	test("Moving up in home restores the heading below the fixed hero") {
		val home = FocusInsetSpec(81f, 0f)
		home.calculateScrollDistance(0f, 290f, 572f) shouldBe -81f
		home.calculateScrollDistance(81f, 290f, 572f) shouldBe 0f
		home.calculateScrollDistance(300f, 290f, 572f) shouldBe 18f
		home.calculateScrollDistance(0f, 290f, 310f) shouldBe -20f
	}

	val scroll = FocusInsetSpec(84f)

	test("Returning to the first card restores the title inset on the Tank") {
		scroll.calculateScrollDistance(0f, 390f, 1920f) shouldBe -84f
		scroll.calculateScrollDistance(-28f, 390f, 1920f) shouldBe -112f
		scroll.calculateScrollDistance(84f, 390f, 1920f) shouldBe 0f
	}

	test("The right edge keeps the same inset and interior cards stay still") {
		scroll.calculateScrollDistance(1530f, 390f, 1920f) shouldBe 84f
		scroll.calculateScrollDistance(1446f, 390f, 1920f) shouldBe 0f
		scroll.calculateScrollDistance(502f, 390f, 1920f) shouldBe 0f
	}

	test("A narrow viewport reduces the margin to fit the card") {
		scroll.calculateScrollDistance(5f, 390f, 400f) shouldBe 0f
	}
})
