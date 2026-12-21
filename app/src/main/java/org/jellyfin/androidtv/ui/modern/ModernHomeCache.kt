package org.jellyfin.androidtv.ui.modern

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.BaseItemDto
import java.io.File

@Serializable
internal data class ModernHomeCacheData(
	val sessionKey: String = "",
	val libraries: List<BaseItemDto> = emptyList(),
	val updates: List<ModernHomeUpdate> = emptyList(),
)

/**
 * Small private on-disk cache of the last modern home rows and libraries.
 * Lets the home appear immediately from the previous session while the
 * network refresh runs in the background. Keyed by server + token, so a
 * different session never sees another user's cached feed.
 */
internal class ModernHomeCache(context: Context) {
	private val file = File(context.filesDir, "modern_home_cache.json")
	private val lock = Any()
	private val json = Json {
		ignoreUnknownKeys = true
		encodeDefaults = true
	}

	fun load(sessionKey: String): ModernHomeCacheData? = synchronized(lock) {
		runCatching {
			if (!file.isFile) null
			else json.decodeFromString<ModernHomeCacheData>(file.readText()).takeIf { it.sessionKey == sessionKey }
		}.getOrNull()
	}

	fun saveUpdates(sessionKey: String, updates: List<ModernHomeUpdate>) = update(sessionKey) {
		it.copy(updates = updates.filter { update -> update.row != null })
	}

	fun saveLibraries(sessionKey: String, libraries: List<BaseItemDto>) = update(sessionKey) {
		it.copy(libraries = libraries)
	}

	private fun update(sessionKey: String, transform: (ModernHomeCacheData) -> ModernHomeCacheData) {
		synchronized(lock) {
			val current = runCatching {
				if (file.isFile) json.decodeFromString<ModernHomeCacheData>(file.readText()) else null
			}.getOrNull()
			val base = current?.takeIf { it.sessionKey == sessionKey } ?: ModernHomeCacheData(sessionKey)
			val next = transform(base)

			runCatching {
				file.parentFile?.mkdirs()
				val tmp = File(file.parentFile, "${file.name}.tmp")
				tmp.writeText(json.encodeToString(next))
				if (file.exists()) file.delete()
				tmp.renameTo(file)
			}
		}
	}
}
