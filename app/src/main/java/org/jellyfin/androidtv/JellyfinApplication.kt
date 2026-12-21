package org.jellyfin.androidtv

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.data.eventhandling.SocketHandler
import org.jellyfin.androidtv.integration.plume.PlumeContinueSyncer
import org.koin.android.ext.android.inject
import timber.log.Timber

@Suppress("unused")
class JellyfinApplication : Application() {

	// Fire-and-forget scope for session-start work that must not block navigation to the home screen.
	private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	/**
	 * Called from the StartupActivity when the user session is started.
	 * Non-blocking: everything runs on [appScope] so the home screen is not
	 * delayed by the socket setup or the Plume sync.
	 */
	fun onSessionStart() {
		// Update WebSockets
		appScope.launch {
			val socketListener by inject<SocketHandler>()
			socketListener.updateSession()
		}

		// Refresh the Plume launcher feed (custom API 22 provider). Best effort:
		// a failure here must never break session startup. Delay it so the home
		// screen's own Resume/NextUp/UserViews requests and first frame do not
		// compete with duplicate queries and artwork downloads.
		appScope.launch {
			delay(2_000)
			runCatching {
				val plumeContinueSyncer by inject<PlumeContinueSyncer>()
				plumeContinueSyncer.sync()
			}.onFailure { error -> Timber.w(error, "Failed to sync Plume continue watching on session start") }
		}
	}
}
