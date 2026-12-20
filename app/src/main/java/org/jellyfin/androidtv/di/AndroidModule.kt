package org.jellyfin.androidtv.di

import android.app.UiModeManager
import android.media.AudioManager
import androidx.core.content.getSystemService
import androidx.work.Configuration
import androidx.work.WorkManager
import org.koin.android.ext.koin.androidApplication
import org.koin.dsl.module

/**
 * Provides DI for Android system components
 */
val androidModule = module {
	factory { androidApplication().getSystemService<UiModeManager>()!! }
	factory { androidApplication().getSystemService<AudioManager>()!! }
	single {
		val context = androidApplication()

		// The default WorkManagerInitializer is removed from the manifest (it opens
		// the Room database during process startup); initialize lazily on first use.
		try {
			WorkManager.getInstance(context)
		} catch (_: IllegalStateException) {
			try {
				WorkManager.initialize(context, Configuration.Builder().build())
			} catch (_: IllegalStateException) {
				// Another caller initialized it concurrently.
			}
			WorkManager.getInstance(context)
		}
	}
}
