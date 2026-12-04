package org.jellyfin.androidtv.ui.modern

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.launchIn
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.UserDataChangedMessage
import org.jellyfin.sdk.model.api.LibraryChangedMessage
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.fragment.compose.content
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.preference.constant.InterfaceMode
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.android.ext.android.inject
import java.util.UUID

class ModernFragment : Fragment() {
	private val api by inject<ApiClient>()
	private val preferences by inject<UserPreferences>()
	private val sections by inject<UserSettingPreferences>()
	private val views by inject<UserViewsRepository>()
	private val users by inject<UserRepository>()
	private val navigation by inject<NavigationRepository>()
	private val model by viewModels<ModernViewModel> {
		object : ViewModelProvider.Factory {
			@Suppress("UNCHECKED_CAST")
			override fun <T : ViewModel> create(modelClass: Class<T>): T = ModernViewModel(
				ModernRepository(api, sections, views, users, requireContext().applicationContext::getString), api,
				arguments?.getString("kind") ?: "home", arguments?.getString("id")?.let(UUID::fromString),
			) as T
		}
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
		JellyfinTheme { ModernScreen(model) }
	}

	@OptIn(FlowPreview::class)
	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		viewLifecycleOwner.lifecycleScope.launch {
			viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				api.webSocket.subscribe<UserDataChangedMessage>().debounce(350).onEach { model.refresh() }.launchIn(this)
				api.webSocket.subscribe<LibraryChangedMessage>().debounce(350).onEach { model.refresh() }.launchIn(this)
			}
		}
	}

	override fun onResume() {
		super.onResume()
		if (preferences[UserPreferences.interfaceMode] != InterfaceMode.MODERN) navigation.reset(clearHistory = true)
		else if (model.state.value.loaded) model.refresh()
	}
}
