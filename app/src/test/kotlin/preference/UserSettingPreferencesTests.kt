package org.jellyfin.androidtv.preference

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.preference.stringPreference

class UserSettingPreferencesTests : FunSpec({
	test("reserved server home sections cannot override Lite defaults") {
		val store = UserSettingPreferences(mockk())
		store[stringPreference("homesection0", "")] = "nextup"
		store[UserSettingPreferences.homesection0] shouldBe HomeSectionType.LIBRARY_TILES_SMALL
	}

	test("Lite custom section survives reserved server section values") {
		val store = UserSettingPreferences(mockk())
		store[UserSettingPreferences.homesection1] = HomeSectionType.CONTINUE_UNIFIED
		store[stringPreference("homesection1", "")] = "resume"
		store[UserSettingPreferences.homesection1] shouldBe HomeSectionType.CONTINUE_UNIFIED
		store[stringPreference("lite.homesection1", "")] shouldBe "continueunified"
	}
})
