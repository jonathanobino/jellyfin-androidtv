package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

enum class InterfaceMode(override val nameRes: Int) : PreferenceEnum {
	CLASSIC(R.string.pref_interface_classic),
	MODERN(R.string.pref_interface_modern),
}
