package org.jellyfin.androidtv.ui.browsing

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import android.util.AttributeSet
import android.widget.FrameLayout
import androidx.core.os.BundleCompat
import androidx.core.os.ParcelCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.FragmentTransaction
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.home.HomeFragment
import org.jellyfin.androidtv.ui.modern.ModernFragment
import org.jellyfin.androidtv.ui.navigation.Destination
import org.jellyfin.androidtv.ui.navigation.NavigationAction
import timber.log.Timber
import java.util.Stack
import java.util.UUID

private class HistoryEntry(
	val name: Class<out Fragment>,
	val arguments: Bundle = bundleOf(),
	val tag: String = UUID.randomUUID().toString(),

	var fragment: Fragment? = null,
	var savedState: Fragment.SavedState? = null,
) : Parcelable {
	override fun describeContents(): Int = 0

	override fun writeToParcel(dest: Parcel, flags: Int) {
		dest.writeString(name.name)
		dest.writeString(tag)
		dest.writeBundle(arguments)
		dest.writeParcelable(savedState, 0)
	}

	companion object CREATOR : Parcelable.Creator<HistoryEntry> {
		@Suppress("UNCHECKED_CAST")
		override fun createFromParcel(parcel: Parcel): HistoryEntry = HistoryEntry(
			name = Class.forName(parcel.readString()!!) as Class<out Fragment>,
			tag = parcel.readString()!!,
			arguments = parcel.readBundle(this::class.java.classLoader)!!,
			fragment = null,
			savedState = ParcelCompat.readParcelable(parcel, this::class.java.classLoader, Fragment.SavedState::class.java),
		)

		override fun newArray(size: Int): Array<HistoryEntry?> = arrayOfNulls(size)
	}
}

class DestinationFragmentView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
	private companion object {
		private const val BUNDLE_SUPER = "super"
		private const val BUNDLE_HISTORY = "history"
		private val TAB_KINDS = setOf("movies", "series", "search")
	}

	private val fragmentManager by lazy {
		FragmentManager.findFragmentManager(this)
	}

	private val container = FragmentContainerView(context).also { view ->
		view.id = R.id.container
		addView(view)
	}

	private val history = Stack<HistoryEntry>()
	private val tabEntries = mutableMapOf<String, HistoryEntry>()

	fun navigate(action: NavigationAction.NavigateFragment) {
		val entry = HistoryEntry(action.destination.fragment.java, action.destination.arguments)
		val transaction = fragmentManager.beginTransaction()

		if (action.clear) {
			removeAllFragments(transaction)
			history.clear()
			tabEntries.clear()
			history.push(entry)
			rememberTab(action.destination, entry)
		} else if (action.replace && action.addToBackStack && history.isNotEmpty()) {
			val current = history[history.size - 1]
			current.fragment?.let { fragment -> if (fragment.isAdded) transaction.remove(fragment) }
			tabEntries.entries.removeAll { it.value === current }
			history[history.size - 1] = entry
		} else {
			saveCurrentFragmentState()
			history.push(entry)
			rememberTab(action.destination, entry)
		}

		activateHistoryEntry(entry, transaction)
	}

	fun switchTab(destination: Destination.Fragment) {
		val key = destinationKey(destination)
		val entry = tabEntries.getOrPut(key) {
			HistoryEntry(destination.fragment.java, destination.arguments)
		}
		if (history.size == 1 && history.last() === entry) return

		val transaction = fragmentManager.beginTransaction()
		history
			.filter { entryInHistory ->
				entryInHistory !== entry && tabEntries.values.none { tab -> tab === entryInHistory }
			}
			.forEach { stale ->
				stale.fragment?.let { fragment -> if (fragment.isAdded) transaction.remove(fragment) }
			}
		history.clear()
		history.push(entry)
		activateHistoryEntry(entry, transaction)
	}

	fun goBack(): Boolean {
		if (history.size < 2) return false

		val transaction = fragmentManager.beginTransaction()
		val currentEntry = history.pop()
		currentEntry.fragment?.let { fragment -> if (fragment.isAdded) transaction.remove(fragment) }
		tabEntries.entries.removeAll { it.value === currentEntry }

		activateHistoryEntry(history.last(), transaction)
		return true
	}

	private fun rememberTab(destination: Destination.Fragment, entry: HistoryEntry) {
		if (isTabDestination(destination)) tabEntries[destinationKey(destination)] = entry
	}

	private fun isTabDestination(destination: Destination.Fragment): Boolean =
		destination.fragment == HomeFragment::class ||
			(destination.fragment == ModernFragment::class && destination.arguments.getString("kind") in TAB_KINDS)

	private fun destinationKey(destination: Destination.Fragment): String = buildString {
		append(destination.fragment.java.name)
		destination.arguments.keySet().sorted().forEach { key ->
			append('|').append(key).append('=').append(destination.arguments.get(key))
		}
	}

	private fun removeAllFragments(transaction: FragmentTransaction) {
		(history.mapNotNull { it.fragment } + tabEntries.values.mapNotNull { it.fragment })
			.distinct()
			.forEach { fragment -> if (fragment.isAdded) transaction.remove(fragment) }
	}

	private fun saveCurrentFragmentState() {
		val entry = history.lastOrNull() ?: return
		val fragment = entry.fragment ?: return
		runCatching {
			fragmentManager.saveFragmentInstanceState(fragment)
		}.getOrNull()?.let { entry.savedState = it }
	}

	@SuppressLint("CommitTransaction")
	private fun activateHistoryEntry(
		entry: HistoryEntry,
		transaction: FragmentTransaction,
	) {
		var fragment = entry.fragment ?: fragmentManager.findFragmentByTag(entry.tag)
		if (fragment == null) {
			fragment = fragmentManager.fragmentFactory.instantiate(context.classLoader, entry.name.name).apply {
				setInitialSavedState(entry.savedState)
			}
		}
		entry.fragment = fragment
		fragment.arguments = entry.arguments

		val knownFragments = (history.mapNotNull { it.fragment } + tabEntries.values.mapNotNull { it.fragment })
			.distinct()

		transaction.apply {
			setReorderingAllowed(true)
			// A crossfade would draw the incoming loading state over the previous screen.
			if (fragment !is ModernFragment && fragment !is HomeFragment) {
				setCustomAnimations(R.anim.fade_in, R.anim.fade_out, R.anim.fade_in, R.anim.fade_out)
			}

			// Keep old tab/screen fragments attached (hidden) so their Compose
			// composition and ViewModel state survive tab switches.
			knownFragments.forEach { other ->
				if (other !== fragment && other.isAdded && !other.isHidden) hide(other)
			}

			if (!fragment.isAdded) add(container.id, fragment, entry.tag)
			else if (fragment.isHidden) show(fragment)
		}

		if (fragmentManager.isDestroyed) {
			Timber.w("FragmentManager is already destroyed")
		} else if (fragmentManager.isStateSaved) {
			transaction.commitAllowingStateLoss()
		} else {
			transaction.commit()
		}
	}

	override fun onSaveInstanceState(): Parcelable {
		saveCurrentFragmentState()
		return bundleOf(
			BUNDLE_SUPER to super.onSaveInstanceState(),
			BUNDLE_HISTORY to ArrayList(history),
		)
	}

	override fun onRestoreInstanceState(state: Parcelable?) {
		if (state !is Bundle) return super.onRestoreInstanceState(state)

		@Suppress("DEPRECATION")
		val parent = state.getParcelable<Parcelable>(BUNDLE_SUPER)
		super.onRestoreInstanceState(parent)

		val savedHistory = BundleCompat.getParcelableArrayList(state, BUNDLE_HISTORY, HistoryEntry::class.java)
		if (savedHistory != null) {
			history.clear()
			tabEntries.clear()
			history.addAll(savedHistory)
			if (history.isNotEmpty()) activateHistoryEntry(history.last(), fragmentManager.beginTransaction())
		}
	}
}
