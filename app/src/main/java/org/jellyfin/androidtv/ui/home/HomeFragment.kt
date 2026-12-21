package org.jellyfin.androidtv.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.fragment.compose.AndroidFragment
import androidx.fragment.compose.content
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
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.preference.constant.InterfaceMode
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.modern.ModernRepository
import org.jellyfin.androidtv.ui.modern.ModernScreen
import org.jellyfin.androidtv.ui.modern.ModernViewModel
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.LibraryChangedMessage
import org.jellyfin.sdk.model.api.UserDataChangedMessage
import org.koin.android.ext.android.inject

class HomeFragment : Fragment() {
	private val preferences by inject<UserPreferences>()
	private val api by inject<ApiClient>()
	private val sections by inject<UserSettingPreferences>()
	private val views by inject<UserViewsRepository>()
	private val users by inject<UserRepository>()

	// Read once: changing modes recreates the whole fragment from MainActivity, so the
	// modern/classic layout is never swapped while this fragment is being destroyed.
	private val modernInterface by lazy { preferences[UserPreferences.interfaceMode] == InterfaceMode.MODERN }

	private val modernModel by viewModels<ModernViewModel> {
		object : ViewModelProvider.Factory {
			@Suppress("UNCHECKED_CAST")
			override fun <T : ViewModel> create(modelClass: Class<T>): T = ModernViewModel(
				ModernRepository(api, sections, views, users, requireContext().applicationContext::getString),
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
	): View {
		if (modernInterface) return createModernPlaceholder()

		return content {
			val rowsFocusRequester = remember { FocusRequester() }
		LaunchedEffect(rowsFocusRequester) { rowsFocusRequester.requestFocus() }

		JellyfinTheme {
			Column {
				MainToolbar(MainToolbarActiveButton.Home)

				// The leanback code has its own awful focus handling that doesn't work properly with Compose view inteop to workaround this
				// issue we add custom behavior that only allows focus exit when the current selected row is the first one. Additionally when
				// we do switch the focus, we reset the leanback state so it won't cause weird behavior when focus is regained
				var rowsSupportFragment by remember { mutableStateOf<HomeRowsFragment?>(null) }
				AndroidFragment<HomeRowsFragment>(
					modifier = Modifier
						.focusGroup()
						.focusRequester(rowsFocusRequester)
						.focusProperties {
							onExit = {
								val isFirstRowSelected = rowsSupportFragment?.selectedPosition?.let { it <= 0 } ?: false
								if (requestedFocusDirection != FocusDirection.Up || !isFirstRowSelected) {
									cancelFocusChange()
								} else {
									rowsSupportFragment?.selectedPosition = 0
									rowsSupportFragment?.verticalGridView?.clearFocus()
								}
							}
						}
						.fillMaxSize(),
					onUpdate = { fragment ->
						rowsSupportFragment = fragment
					}
				)
			}
		}
		}
	}

	private fun createModernPlaceholder(): View = FrameLayout(requireContext()).apply {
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

		if (!modernInterface) return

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
		if (modernInterface && modernModel.state.value.loaded) modernModel.refreshUserData()
	}
}
