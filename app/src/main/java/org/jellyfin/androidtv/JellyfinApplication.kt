package org.jellyfin.androidtv

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.acra.ACRA
import org.jellyfin.androidtv.data.eventhandling.SocketHandler
import org.jellyfin.androidtv.data.repository.NotificationsRepository
import org.jellyfin.androidtv.integration.LeanbackChannelWorker
import org.jellyfin.androidtv.integration.plume.PlumeContinueSyncer
import org.jellyfin.androidtv.telemetry.TelemetryService
import org.koin.android.ext.android.inject
import timber.log.Timber
import java.util.concurrent.TimeUnit

@Suppress("unused")
class JellyfinApplication : Application() {

	// Fire-and-forget scope for session-start work that must not block navigation to the home screen.
	private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	override fun onCreate() {
		super.onCreate()

		// Don't run in ACRA service
		if (ACRA.isACRASenderServiceProcess()) return

		appScope.launch {
			val notificationsRepository by inject<NotificationsRepository>()
			notificationsRepository.addDefaultNotifications()
		}
	}

	/**
	 * Called from the StartupActivity when the user session is started.
	 * Non-blocking: everything runs on [appScope] so the home screen is not
	 * delayed by WorkManager bookkeeping, the socket setup or the Plume sync.
	 */
	fun onSessionStart() {
		// Update background worker. The Leanback channels only exist on API 26+;
		// on lower versions the worker returns failure immediately, so skip the
		// WorkManager database work entirely (also keeps Room off the cold path).
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			appScope.launch {
				val workManager by inject<WorkManager>()

				// Cancel all current workers
				workManager.cancelAllWork().await()

				// Recreate periodic workers
				workManager.enqueueUniquePeriodicWork(
					LeanbackChannelWorker.PERIODIC_UPDATE_REQUEST_NAME,
					ExistingPeriodicWorkPolicy.UPDATE,
					PeriodicWorkRequestBuilder<LeanbackChannelWorker>(1, TimeUnit.HOURS)
						.setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES)
						.build()
				).await()
			}
		}

		// Update WebSockets
		appScope.launch {
			val socketListener by inject<SocketHandler>()
			socketListener.updateSession()
		}

		// Refresh the Plume launcher feed (custom API 22 provider, separate from
		// the Leanback worker above which stays untouched for API 26+). Best
		// effort: a failure here must never break session startup.
		appScope.launch {
			runCatching {
				val plumeContinueSyncer by inject<PlumeContinueSyncer>()
				plumeContinueSyncer.sync()
			}.onFailure { error -> Timber.w(error, "Failed to sync Plume continue watching on session start") }
		}
	}

	override fun attachBaseContext(base: Context?) {
		super.attachBaseContext(base)

		TelemetryService.init(this)
	}
}
