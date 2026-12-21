package org.jellyfin.androidtv.ui.modern

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.data.repository.ContinueWatchingRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class ModernLoadingTests : FunSpec({
	test("Continue is published before slow libraries and survives their failure") {
		mockkConstructor(ContinueWatchingRepository::class)
		try {
			val item = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE)
			coEvery { anyConstructed<ContinueWatchingRepository>().load(any()) } returns listOf(item)
			val preferences = mockk<UserSettingPreferences>()
			every { preferences.activeHomesections } returns listOf(HomeSectionType.LATEST_MEDIA, HomeSectionType.CONTINUE_UNIFIED)
			val releaseLibraries = CompletableDeferred<Unit>()
			val views = mockk<UserViewsRepository>()
			every { views.views } returns flow { releaseLibraries.await(); throw IllegalStateException("Recent media unavailable") }
			val repository = ModernRepository(mockk<ApiClient>(), preferences, views, mockk<UserRepository>()) { "row" }
			val firstRow = CompletableDeferred<ModernHomeUpdate>()
			val updates = mutableListOf<ModernHomeUpdate>()
			coroutineScope {
				val collection = launch {
					repository.home().collect {
						updates += it
						if (it.row != null) firstRow.complete(it)
					}
				}
				try {
					val first = withTimeout(5000) { firstRow.await() }
					first.section shouldBe 1 // Configured order is retained despite completion order.
					first.row?.items shouldBe listOf(item)
					updates.any { it.failed } shouldBe false
				} finally { releaseLibraries.complete(Unit) }
				withTimeout(5000) { collection.join() }
			}
			updates.any { it.section == 0 && it.failed } shouldBe true
			updates.single { it.row != null }.row?.items shouldBe listOf(item)
		} finally { unmockkConstructor(ContinueWatchingRepository::class) }
	}

	test("cancelled home requests are not reported as failed rows") {
		val preferences = mockk<UserSettingPreferences>()
		every { preferences.activeHomesections } returns listOf(HomeSectionType.LIBRARY_BUTTONS)
		val views = mockk<UserViewsRepository>()
		every { views.views } returns flow { throw CancellationException("Screen closed") }
		val repository = ModernRepository(mockk<ApiClient>(), preferences, views, mockk<UserRepository>()) { "row" }
		val updates = mutableListOf<ModernHomeUpdate>()
		repository.home().collect { updates += it }
		updates.any { it.failed } shouldBe false
	}

	test("play never uses Next Up from a different season") {
		val s1 = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE, parentIndexNumber = 1)
		val s2 = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE, parentIndexNumber = 2)
		selectSeasonPlayItem(listOf(s2), s1) shouldBe s2
		selectSeasonPlayItem(emptyList(), s1) shouldBe null
	}

	test("Next Up in the selected season is preferred") {
		val first = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE)
		val next = first.copy(id = UUID.randomUUID())
		selectSeasonPlayItem(listOf(first, next), next) shouldBe next
	}
})
