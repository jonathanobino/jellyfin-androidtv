package org.jellyfin.androidtv.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.modern.ModernHomeCache
import org.jellyfin.androidtv.ui.modern.ModernRepository
import org.jellyfin.androidtv.ui.modern.ModernScreen
import org.jellyfin.androidtv.ui.modern.ModernViewModel
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.LibraryChangedMessage
import org.jellyfin.sdk.model.api.UserDataChangedMessage
import org.koin.android.ext.android.inject

class HomeFragment : Fragment() {
	private val api by inject<ApiClient>()
	private val sections by inject<UserSettingPreferences>()
	private val views by inject<UserViewsRepository>()
	private val users by inject<UserRepository>()
	private val homeCache by inject<ModernHomeCache>()

	private val modernModel by viewModels<ModernViewModel> {
		object : ViewModelProvider.Factory {
			@Suppress("UNCHECKED_CAST")
			override fun <T : ViewModel> create(modelClass: Class<T>): T = ModernViewModel(
				ModernRepository(api, sections, views, users, homeCache, requireContext().applicationContext::getString),
				api,
				"home",
				null,
			) as T
		}
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	): View = FrameLayout(requireContext()).apply {
		layoutParams = ViewGroup.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT,
			ViewGroup.LayoutParams.MATCH_PARENT,
		)
		setBackgroundColor(0xFF090D14.toInt())
	}

	private fun attachModernContent(root: View) {
		val listener = object : ViewTreeObserver.OnPreDrawListener {
			override fun onPreDraw(): Boolean {
				root.viewTreeObserver.removeOnPreDrawListener(this)
				root.post {
					if (!isAdded || view !== root || root is FrameLayout && root.childCount > 0) return@post

					val composeView = ComposeView(requireContext()).apply {
						layoutParams = FrameLayout.LayoutParams(
							FrameLayout.LayoutParams.MATCH_PARENT,
							FrameLayout.LayoutParams.MATCH_PARENT,
						)
					}
					(root as FrameLayout).addView(composeView)
					composeView.setContent {
						JellyfinTheme { ModernScreen(modernModel) }
					}
				}
				return true
			}
		}
		root.viewTreeObserver.addOnPreDrawListener(listener)
	}

	@OptIn(FlowPreview::class)
	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)

		attachModernContent(view)

		viewLifecycleOwner.lifecycleScope.launch {
			viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				api.webSocket.subscribe<UserDataChangedMessage>().debounce(350).onEach { modernModel.refreshUserData() }.launchIn(this)
				api.webSocket.subscribe<LibraryChangedMessage>().debounce(350).onEach { modernModel.refresh() }.launchIn(this)
			}
		}
	}

	override fun onResume() {
		super.onResume()
		if (modernModel.state.value.loaded) modernModel.refreshUserData()
	}
}
