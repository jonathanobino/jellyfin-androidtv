package org.jellyfin.androidtv.ui.browsing

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.JellyfinApplication
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.databinding.ActivityMainBinding
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.InterfaceMode
import org.jellyfin.androidtv.ui.InteractionTrackerViewModel
import org.jellyfin.androidtv.ui.background.AppBackground
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.navigation.NavigationAction
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.startup.StartupActivity
import org.jellyfin.androidtv.ui.startup.resolveLaunchDestination
import org.jellyfin.androidtv.util.applyTheme
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import timber.log.Timber

class MainActivity : FragmentActivity() {
	companion object {
		/** Set by StartupActivity after a login, when session start/navigation were already handled. */
		const val EXTRA_FROM_STARTUP = "FromStartup"
	}

	private val navigationRepository by inject<NavigationRepository>()
	private val sessionRepository by inject<SessionRepository>()
	private val userRepository by inject<UserRepository>()
	private val preferences by inject<UserPreferences>()
	private val api by inject<ApiClient>()
	private val itemLauncher by inject<ItemLauncher>()
	private val interactionTrackerViewModel by viewModel<InteractionTrackerViewModel>()

	private lateinit var binding: ActivityMainBinding
	private var interfaceMode: InterfaceMode? = null
	private var backgroundView: ComposeView? = null
	private var contentStarted = false

	private val backPressedCallback = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() {
			if (navigationRepository.canGoBack) navigationRepository.goBack()
		}
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		applyTheme()

		super.onCreate(savedInstanceState)

		interfaceMode = preferences[UserPreferences.interfaceMode]

		onBackPressedDispatcher.addCallback(this, backPressedCallback)

		binding = ActivityMainBinding.inflate(layoutInflater)
		setContentView(binding.root)
		applyBackgroundMode(interfaceMode!!)

		val launchedFromStartup = savedInstanceState != null ||
			intent.getBooleanExtra(EXTRA_FROM_STARTUP, false)

		lifecycleScope.launch {
			val session = sessionRepository.state
				.flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
				.filter { it == SessionRepositoryState.READY }
				.map { sessionRepository.currentSession.value }
				.first()

			if (session == null) {
				openStartupForLogin()
				return@launch
			}

			userRepository.currentUser.first { it != null }

			if (isFinishing || isDestroyed) return@launch

			if (!launchedFromStartup) {
				(application as? JellyfinApplication)?.onSessionStart()
				navigationRepository.reset(
					resolveLaunchDestination(intent, api, itemLauncher),
					true,
				)
			}

			startContent(savedInstanceState)
		}
	}

	private fun startContent(savedInstanceState: Bundle?) {
		if (contentStarted) return
		contentStarted = true

		if (savedInstanceState == null && navigationRepository.canGoBack) {
			navigationRepository.reset(clearHistory = true)
		}

		navigationRepository.currentAction
			.flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
			.onEach { action ->
				handleNavigationAction(action)
				backPressedCallback.isEnabled = navigationRepository.canGoBack
				interactionTrackerViewModel.notifyInteraction(userInitiated = false)
			}.launchIn(lifecycleScope)
	}

	private fun applyBackgroundMode(mode: InterfaceMode) {
		if (mode == InterfaceMode.CLASSIC) {
			val existing = backgroundView
			if (existing == null) {
				val composeView = binding.backgroundStub.inflate() as ComposeView
				composeView.setContent { AppBackground() }
				backgroundView = composeView
			} else {
				existing.visibility = View.VISIBLE
			}
		} else {
			backgroundView?.visibility = View.GONE
		}
	}

	private fun openStartupForLogin() {
		val startupIntent = Intent(this, StartupActivity::class.java).apply {
			action = intent.action
			data = intent.data
			putExtras(intent)
		}
		startActivity(startupIntent)
		finish()
	}

	override fun onResume() {
		super.onResume()

		applyTheme()

		if (!contentStarted) return
		if (!validateAuthentication()) return

		val currentInterfaceMode = preferences[UserPreferences.interfaceMode]
		if (interfaceMode != currentInterfaceMode) {
			interfaceMode = currentInterfaceMode
			applyBackgroundMode(currentInterfaceMode)
			// Recreate the root fragment so the new layout is composed from scratch instead
			// of swapping nested AndroidFragments in a fragment that is being destroyed.
			navigationRepository.reset(clearHistory = true)
		}
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		setIntent(intent)

		if (!contentStarted) return

		lifecycleScope.launch {
			val destination = resolveLaunchDestination(intent, api, itemLauncher)
			if (destination != null) navigationRepository.reset(destination, true)
		}
	}

	private fun validateAuthentication(): Boolean {
		if (sessionRepository.currentSession.value == null || userRepository.currentUser.value == null) {
			Timber.w("Activity ${this::class.qualifiedName} started without a session, bouncing to StartupActivity")
			startActivity(Intent(this, StartupActivity::class.java))
			finish()
			return false
		}

		return true
	}

	override fun onStop() {
		super.onStop()

		if (!contentStarted) return

		lifecycleScope.launch(Dispatchers.IO) {
			Timber.i("MainActivity stopped")
			sessionRepository.restoreSession(destroyOnly = true)
		}
	}

	private fun handleNavigationAction(action: NavigationAction) {
		interactionTrackerViewModel.notifyInteraction(userInitiated = false)

		when (action) {
			is NavigationAction.NavigateFragment -> binding.contentView.navigate(action)
			NavigationAction.GoBack -> binding.contentView.goBack()

			NavigationAction.Nothing -> Unit
		}
	}

	// Forward key events to fragments
	private fun Fragment.onKeyEvent(keyCode: Int, event: KeyEvent?): Boolean {
		var result = childFragmentManager.fragments.any { it.onKeyEvent(keyCode, event) }
		if (!result && this is View.OnKeyListener) result = onKey(currentFocus, keyCode, event)
		return result
	}

	private fun onKeyEvent(keyCode: Int, event: KeyEvent?): Boolean {
		return supportFragmentManager.fragments
			.any { it.onKeyEvent(keyCode, event) }
	}

	override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
		onKeyEvent(keyCode, event) || super.onKeyDown(keyCode, event)

	override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean =
		onKeyEvent(keyCode, event) || super.onKeyUp(keyCode, event)

	override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean =
		onKeyEvent(keyCode, event) || super.onKeyUp(keyCode, event)

	override fun onUserInteraction() {
		super.onUserInteraction()

		interactionTrackerViewModel.notifyInteraction(userInitiated = true)
	}
}
