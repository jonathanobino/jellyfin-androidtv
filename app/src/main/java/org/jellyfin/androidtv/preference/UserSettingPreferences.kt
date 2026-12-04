package org.jellyfin.androidtv.preference

import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.preference.store.DisplayPreferencesStore
import org.jellyfin.preference.enumPreference
import org.jellyfin.preference.intPreference
import org.jellyfin.sdk.api.client.ApiClient

class UserSettingPreferences(
	api: ApiClient,
) : DisplayPreferencesStore(
	displayPreferencesId = "jellyfin-lite-settings-v1",
	api = api,
	// Isolate the container AND avoid reserved server homesection keys.
	// The server normalizes reserved values and cannot represent Lite-only sections.
	app = "jellyfin-lite",
) {
	companion object {
		val skipBackLength = intPreference("skipBackLength", 10_000)
		val skipForwardLength = intPreference("skipForwardLength", 30_000)

		val homesection0 = enumPreference("lite.homesection0", HomeSectionType.LIBRARY_TILES_SMALL)
		val homesection1 = enumPreference("lite.homesection1", HomeSectionType.RESUME)
		val homesection2 = enumPreference("lite.homesection2", HomeSectionType.RESUME_AUDIO)
		val homesection3 = enumPreference("lite.homesection3", HomeSectionType.RESUME_BOOK)
		val homesection4 = enumPreference("lite.homesection4", HomeSectionType.LIVE_TV)
		val homesection5 = enumPreference("lite.homesection5", HomeSectionType.NEXT_UP)
		val homesection6 = enumPreference("lite.homesection6", HomeSectionType.LATEST_MEDIA)
		val homesection7 = enumPreference("lite.homesection7", HomeSectionType.NONE)
		val homesection8 = enumPreference("lite.homesection8", HomeSectionType.NONE)
		val homesection9 = enumPreference("lite.homesection9", HomeSectionType.NONE)
	}

	val homesections = listOf(
		homesection0,
		homesection1,
		homesection2,
		homesection3,
		homesection4,
		homesection5,
		homesection6,
		homesection7,
		homesection8,
		homesection9,
	)

	val activeHomesections
		get() = homesections
			.map(::get)
			.filterNot { it == HomeSectionType.NONE }
}
