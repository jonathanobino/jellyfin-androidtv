package org.jellyfin.androidtv.ui

import androidx.lifecycle.ViewModel
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.playback.PlaybackControllerContainer
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class InteractionTrackerViewModel(
	private val userPreferences: UserPreferences,
	private val playbackControllerContainer: PlaybackControllerContainer
) : ViewModel() {

	// Still Watching

	private var isWatchingEpisodes = false
	private var episodeCount = 0
	private var watchTime = 0L
	private var episodeWasInterrupted: Boolean = false

	// Preferences

	private val stillWatchingBehavior get() = userPreferences[UserPreferences.stillWatchingBehavior]

	fun getShowStillWatching(): Boolean {
		if (!stillWatchingBehavior.enabled) return false

		if (stillWatchingBehavior.episodeCount > 0 && episodeCount >= stillWatchingBehavior.episodeCount) return true
		if (stillWatchingBehavior.minDuration > Duration.ZERO && watchTime.milliseconds >= stillWatchingBehavior.minDuration) return true

		return false
	}

	fun notifyStartSession(item: BaseItemDto, items: List<BaseItemDto>) {
		// No need to track when only watching 1 episode
		if (item.type == BaseItemKind.EPISODE && items.size > 1) {
			resetSession()
			episodeWasInterrupted = false
		}
	}

	fun notifyStillWatching() {
		resetSession()
	}

	fun onEpisodeWatched() {
		if (!episodeWasInterrupted) episodeCount++
		watchTime += playbackControllerContainer.playbackController?.duration ?: 0
		episodeWasInterrupted = false
	}

	fun notifyStart(item: BaseItemDto) {
		if (item.type == BaseItemKind.EPISODE) isWatchingEpisodes = true
	}

	fun notifyInteraction(userInitiated: Boolean) {
		// If watching episodes, reset episode count and watch time
		if (isWatchingEpisodes && userInitiated) {
			resetSession()
			episodeWasInterrupted = true
		}
	}

	private fun resetSession() {
		watchTime = 0L
		episodeCount = 0
	}
}
