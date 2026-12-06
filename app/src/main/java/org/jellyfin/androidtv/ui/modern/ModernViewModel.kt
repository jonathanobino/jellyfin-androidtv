package org.jellyfin.androidtv.ui.modern

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.jellyfin.sdk.api.client.ApiClient
import java.util.UUID
import timber.log.Timber

internal data class ModernState(val data: ModernData = ModernData(), val loading: Boolean = false, val loaded: Boolean = false, val failed: Boolean = false)

internal class ModernViewModel(
	private val repository: ModernRepository,
	private val api: ApiClient,
	val kind: String,
	val id: UUID?,
) : ViewModel() {
	private val mutableState = MutableStateFlow(ModernState())
	val state = mutableState.asStateFlow()
	private var job: Job? = null
	private var query = ""
	private var genre: String? = null
	private var newest = false
	private var season: UUID? = null

	init { refresh() }

	fun search(value: String) {
		if (query == value) return
		query = value
		mutableState.value = ModernState()
		refresh()
	}

	fun filter(value: String?) { if (genre == value) return; genre = value; mutableState.value = ModernState(data = mutableState.value.data.copy(items = emptyList(), total = 0)); refresh() }
	fun sort(value: Boolean) { if (newest == value) return; newest = value; mutableState.value = ModernState(data = mutableState.value.data.copy(items = emptyList(), total = 0)); refresh() }
	fun season(value: UUID) { season = value; refresh() }
	fun refresh() = load(false)
	fun refreshUserData() = load(false, keepRelated = true)
	fun more() { if (!mutableState.value.loading && mutableState.value.data.items.size < mutableState.value.data.total) load(true) }

	private fun load(more: Boolean, keepRelated: Boolean = false) {
		job?.cancel()
		mutableState.value = mutableState.value.copy(loading = true, failed = false)
		job = viewModelScope.launch(Dispatchers.IO) {
			val previous = mutableState.value.data
			val token = api.accessToken
			try {
				if (kind == "search") kotlinx.coroutines.delay(400)
				if (kind == "home") {
					val rows = mutableMapOf<Pair<Int, Int>, ModernRow>()
					var failed = false
					fun visibleRows() = rows.entries.sortedWith(compareBy({ it.key.first }, { it.key.second }))
						.map { it.value }.filter { it.items.isNotEmpty() }
					repository.home().collect { update ->
						currentCoroutineContext().ensureActive()
						check(api.accessToken == token) { "Session changed while loading modern home" }
						failed = failed || update.failed
						update.row?.let { rows[update.section to update.index] = it }
						val visible = visibleRows()
						mutableState.value = ModernState(data = ModernData(rows = visible), loading = true, loaded = true, failed = failed)
					}
					mutableState.value = ModernState(data = ModernData(rows = visibleRows()), loaded = true, failed = failed)
					return@launch
				}
				val data = when (kind) {
					"detail" -> repository.detail(requireNotNull(id), season, previous.items.takeIf { keepRelated && previous.detail?.id == id })
					else -> repository.browse(kind, id, query, genre, newest,
						if (more) previous.items.size else 0,
						if (more) 40 else previous.items.size.coerceAtLeast(40))
				}
				currentCoroutineContext().ensureActive()
				check(api.accessToken == token) { "Session changed while loading modern screen" }
				mutableState.value = ModernState(
					data = if (more) data.copy(items = (previous.items + data.items).distinctBy { it.id }, genres = previous.genres, title = previous.title, total = if (data.items.isEmpty()) previous.items.size else data.total) else data,
					loaded = true,
				)
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				Timber.w(error, "Unable to load modern screen")
				mutableState.value = mutableState.value.copy(loading = false, failed = true)
			}
		}
	}
}
