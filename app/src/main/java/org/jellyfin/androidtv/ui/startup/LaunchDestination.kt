package org.jellyfin.androidtv.ui.startup

import android.app.SearchManager
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.integration.plume.PlumeContract
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.navigation.Destination
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber

/**
 * Resolves the destination requested by a launch/deep-link intent. Returns null
 * for the default home screen.
 */
internal suspend fun resolveLaunchDestination(
	intent: Intent,
	api: ApiClient,
	itemLauncher: ItemLauncher,
): Destination.Fragment? {
	val itemId = when {
		// Plume deep-link: plume-jellyfin://play/<item UUID>. An invalid or
		// missing UUID falls through to null here, i.e. the home destination.
		intent.data?.scheme == PlumeContract.SCHEME -> intent.data?.lastPathSegment
		// All other VIEW intents keep the historical whole-URI parsing.
		intent.action == Intent.ACTION_VIEW && intent.data != null -> intent.data.toString()
		else -> intent.getStringExtra(StartupActivity.EXTRA_ITEM_ID)
	}?.toUUIDOrNull()
	val itemIsUserView = intent.getBooleanExtra(StartupActivity.EXTRA_ITEM_IS_USER_VIEW, false)

	Timber.i(
		"Determining next activity (action=${intent.action}, itemId=$itemId, itemIsUserView=$itemIsUserView)"
	)

	return when {
		// Search is requested
		intent.action == Intent.ACTION_SEARCH -> Destinations.search(
			query = intent.getStringExtra(SearchManager.QUERY)
		)
		// User view item is requested
		itemId != null && itemIsUserView -> runCatching {
			val item = withContext(Dispatchers.IO) {
				api.userLibraryApi.getItem(itemId = itemId).content
			}
			itemLauncher.getUserViewDestination(item)
		}.onFailure { throwable ->
			Timber.w(throwable, "Failed to retrieve item $itemId from server.")
		}.getOrNull()
		// Other item is requested
		itemId != null -> Destinations.modernDetail(itemId)
		// No destination requested, use default
		else -> null
	}
}
