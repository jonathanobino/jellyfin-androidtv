package org.jellyfin.androidtv

import android.content.Context
import android.util.Log
import androidx.startup.Initializer
import timber.log.Timber

class LogInitializer : Initializer<Unit> {
	override fun create(context: Context) {
		// Enable improved logging for leaking resources
		// https://wh0.github.io/2020/08/12/closeguard.html
		if (BuildConfig.DEBUG) {
			try {
				Class.forName("dalvik.system.CloseGuard")
					.getMethod("setEnabled", Boolean::class.javaPrimitiveType)
					.invoke(null, true)
			} catch (e: ReflectiveOperationException) {
				@Suppress("TooGenericExceptionThrown")
				throw RuntimeException(e)
			}

			// Initialize the logging library
			Timber.plant(Timber.DebugTree())
			Timber.i("Debug tree planted")
		} else {
			// Release builds only log warnings and errors, without the
			// stack-walking tag discovery of DebugTree on every call.
			Timber.plant(ReleaseTree())
		}
	}

	override fun dependencies() = emptyList<Class<out Initializer<*>>>()

	private class ReleaseTree : Timber.Tree() {
		override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
			if (priority < Log.WARN) return

			val safeTag = tag ?: "Jellyfin"
			if (t == null) {
				Log.println(priority, safeTag, message)
			} else {
				Log.println(priority, safeTag, "$message\n${Log.getStackTraceString(t)}")
			}
		}
	}
}
