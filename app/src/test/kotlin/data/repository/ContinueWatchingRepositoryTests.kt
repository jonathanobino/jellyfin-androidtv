package org.jellyfin.androidtv.data.repository

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID

class ContinueWatchingRepositoryTests : FunSpec({
	fun episode(series: UUID) = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE, seriesId = series)

	test("resume wins over next episode and multiple resumable episodes of the same series") {
		val series = UUID.randomUUID()
		val resume = episode(series)
		val other = episode(UUID.randomUUID())
		ContinueWatchingRepository.merge(listOf(resume, episode(series)), listOf(episode(series), other)) shouldBe listOf(resume, other)
	}

	test("movies remain independent and duplicate item ids are removed") {
		val movie = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE)
		val another = movie.copy(id = UUID.randomUUID())
		ContinueWatchingRepository.merge(listOf(movie, another), listOf(movie)) shouldBe listOf(movie, another)
	}

	test("completed items do not hide the next episode") {
		val series = UUID.randomUUID()
		val completed = episode(series).copy(userData = UserItemDataDto(playbackPositionTicks = 0, playCount = 1, isFavorite = false, played = true, key = "test", itemId = UUID.randomUUID()))
		val next = episode(series)
		ContinueWatchingRepository.merge(listOf(completed), listOf(next)) shouldBe listOf(next)
	}

	test("a rewatch with a saved position remains resumable") {
		val item = episode(UUID.randomUUID()).copy(userData = UserItemDataDto(playbackPositionTicks = 10000000, playCount = 1, isFavorite = false, played = true, key = "test", itemId = UUID.randomUUID()))
		ContinueWatchingRepository.merge(listOf(item), emptyList()) shouldBe listOf(item)
	}

	test("empty refresh removes all items and response is bounded") {
		ContinueWatchingRepository.merge(emptyList(), emptyList()) shouldBe emptyList()
		ContinueWatchingRepository.merge(List(70) { episode(UUID.randomUUID()) }, emptyList()).size shouldBe 50
	}

	test("all TV episodes precede movies while preserving order within each group") {
		val movie = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE)
		val anotherMovie = movie.copy(id = UUID.randomUUID())
		val resumedEpisode = episode(UUID.randomUUID())
		val nextEpisode = episode(UUID.randomUUID())
		ContinueWatchingRepository.merge(
			listOf(movie, resumedEpisode, anotherMovie), listOf(nextEpisode)
		) shouldBe listOf(resumedEpisode, nextEpisode, movie, anotherMovie)
	}

	test("TV priority is applied before the result limit") {
		val movies = List(50) { BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE) }
		val nextEpisode = episode(UUID.randomUUID())
		ContinueWatchingRepository.merge(movies, listOf(nextEpisode)) shouldBe listOf(nextEpisode) + movies.take(49)
	}
})
