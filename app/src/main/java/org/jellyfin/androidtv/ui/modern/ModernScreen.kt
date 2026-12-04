package org.jellyfin.androidtv.ui.modern

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.apiclient.*
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.koin.compose.koinInject
import java.time.Instant

private val Canvas = Color(0xFF090D14)
private val Muted = Color(0xFF9AAABD)
private val Panel = Color(0xFF1C2532)
private val LocalHandles = staticCompositionLocalOf { mutableMapOf<String, FocusRequester>() }
private val LocalFocusKey = staticCompositionLocalOf<(String) -> Unit> { {} }

@Composable
private fun Label(text: String, size: Int = 16, color: Color = Color.White, bold: Boolean = false, lines: Int = 1, modifier: Modifier = Modifier) {
	BasicText(text, modifier, style = TextStyle(color = color, fontSize = size.sp,
		fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal), maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun handle(key: String): FocusRequester {
	val handles = LocalHandles.current
	val requester = remember(key) { FocusRequester() }
	DisposableEffect(key, handles) {
		handles[key] = requester
		onDispose { if (handles[key] === requester) handles.remove(key) }
	}
	return requester
}

@Composable
private fun Action(text: String, key: String, modifier: Modifier = Modifier, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
	val focused = LocalFocusKey.current
	Button(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(7.dp),
		modifier = modifier.focusRequester(handle(key)).onFocusChanged { if (it.isFocused) focused(key) },
		colors = ButtonDefaults.colors(containerColor = if (active) Color(0xFF354050) else Panel,
			contentColor = Color.White, focusedContainerColor = Color(0xFFF3F5FA), focusedContentColor = Canvas, disabledContainerColor = Panel.copy(alpha = .5f), disabledContentColor = Muted),
		contentPadding = PaddingValues(horizontal = 13.dp, vertical = 9.dp),
	) { org.jellyfin.androidtv.ui.base.Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

internal fun BaseItemDto.modernImage() = itemImages[ImageType.THUMB]
	?: itemImages[ImageType.PRIMARY].takeIf { type == BaseItemKind.EPISODE }
	?: itemBackdropImages.firstOrNull()
	?: parentImages[ImageType.THUMB]
	?: parentBackdropImages.firstOrNull()
	?: itemImages[ImageType.PRIMARY]

@Composable
private fun Artwork(item: BaseItemDto, modifier: Modifier) {
	val api = koinInject<ApiClient>()
	val context = LocalContext.current
	val density = LocalDensity.current
	val width = with(density) { 220.dp.roundToPx() }
	val height = with(density) { 124.dp.roundToPx() }
	val url = remember(item, width, height) { item.modernImage()?.getUrl(api, fillWidth = width, fillHeight = height) }
	val request = remember(url, width, height) { ImageRequest.Builder(context).data(url).size(width, height).crossfade(false).build() }
	Box(modifier.background(Panel)) {
		AsyncImage(model = request, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
	}
}

@Composable
private fun MediaCard(item: BaseItemDto, key: String, modifier: Modifier = Modifier, onFocus: (BaseItemDto) -> Unit, onClick: () -> Unit) {
	var focused by remember { mutableStateOf(false) }
	val changed = LocalFocusKey.current
	Column(modifier.focusRequester(handle(key)).onFocusChanged {
		focused = it.isFocused
		if (focused) { changed(key); onFocus(item) }
	}.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)) {
		Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(7.dp))
			.border(2.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(7.dp))) {
			Artwork(item, Modifier.fillMaxSize().padding(2.dp).clip(RoundedCornerShape(5.dp)))
			val position = item.userData?.playbackPositionTicks ?: 0L
			val duration = item.runTimeTicks ?: 0L
			if (position > 0L && duration > position) {
				Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp).height(2.dp).background(Color(0x667B8898))) {
					Box(Modifier.fillMaxWidth(position.toFloat() / duration).fillMaxHeight().background(Color.White))
				}
			}
		}
		Spacer(Modifier.height(6.dp))
		Label(if (item.type == BaseItemKind.EPISODE) item.seriesName ?: item.name.orEmpty() else item.name.orEmpty(), 14, bold = true)
		Spacer(Modifier.height(3.dp))
		Label(subtitle(item), 11, Muted)
	}
}

@Composable
private fun subtitle(item: BaseItemDto): String = when (item.type) {
	BaseItemKind.EPISODE -> listOfNotNull(item.parentIndexNumber?.let { "S$it" }, item.indexNumber?.let { "E$it" }, item.name).joinToString(" · ")
	BaseItemKind.SERIES -> listOfNotNull(stringResource(R.string.lbl_series), item.productionYear?.toString()).joinToString(" · ")
	else -> item.productionYear?.toString().orEmpty()
}

@Composable
private fun Backdrop(item: BaseItemDto?, enabled: Boolean, detail: Boolean) {
	val api = koinInject<ApiClient>()
	val context = LocalContext.current
	var url by remember { mutableStateOf<String?>(null) }
	LaunchedEffect(item?.id, enabled) {
		if (!enabled || item == null) { url = null; return@LaunchedEffect }
		delay(ModernArtworkPolicy.FOCUS_DELAY_MS)
		val image = ModernArtworkPolicy.backdrop(item, enabled)
		url = image?.getUrl(api, maxWidth = ModernArtworkPolicy.WIDTH, maxHeight = ModernArtworkPolicy.HEIGHT)
	}
	// No image request, image layer or animation is composed when backgrounds are disabled.
	if (enabled && url != null) {
		val request = remember(url) { ImageRequest.Builder(context).data(url).size(ModernArtworkPolicy.WIDTH, ModernArtworkPolicy.HEIGHT).crossfade(false).build() }
		Box(Modifier.fillMaxWidth().height(if (detail) 390.dp else 305.dp)) {
			AsyncImage(model = request, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
			Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Canvas, Canvas.copy(alpha = .8f), Color.Transparent))))
			Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Canvas))))
		}
	}
}

@Composable
internal fun ModernScreen(model: ModernViewModel) {
	val state by model.state.collectAsState()
	val preferences = koinInject<UserPreferences>()
	val backgrounds = koinInject<BackgroundService>()
	val navigation = koinInject<NavigationRepository>()
	val context = LocalContext.current
	val owner = LocalLifecycleOwner.current
	var backdrops by remember { mutableStateOf(preferences[UserPreferences.backdropEnabled]) }
	var selected by remember { mutableStateOf<BaseItemDto?>(null) }
	var focusedKey by rememberSaveable { mutableStateOf<String?>(null) }
	val handles = remember { mutableMapOf<String, FocusRequester>() }
	var initialFocus by remember { mutableStateOf(true) }
	val columnState = rememberLazyListState()
	val gridState = rememberLazyGridState()
	var query by rememberSaveable { mutableStateOf("") }
	var genre by rememberSaveable { mutableStateOf<String?>(null) }
	var newest by rememberSaveable { mutableStateOf(false) }
	var showGenres by rememberSaveable { mutableStateOf(false) }
	val activity = LocalActivity.current
	fun open(kind: String, id: String? = null) { navigation.navigate(fragmentDestination<ModernFragment>("kind" to kind, "id" to id)) }
	fun openItem(item: BaseItemDto, library: Boolean = false) { open(if (library) "library" else "detail", item.id.toString()) }

	DisposableEffect(owner, backgrounds) {
		backgrounds.clearBackgrounds()
		backgrounds.disable()
		val observer = LifecycleEventObserver { _, event ->
			if (event == Lifecycle.Event.ON_RESUME) {
				backdrops = preferences[UserPreferences.backdropEnabled]
				backgrounds.clearBackgrounds()
				backgrounds.disable()
			}
		}
		owner.lifecycle.addObserver(observer)
		onDispose { owner.lifecycle.removeObserver(observer); backgrounds.clearBackgrounds() }
	}
	LaunchedEffect(state.data) {
		val all = state.data.rows.flatMap { it.items } + state.data.items
		selected = state.data.detail ?: all.firstOrNull { it.id == selected?.id } ?: all.firstOrNull()
	}
	LaunchedEffect(query) { if (model.kind == "search") model.search(query) }
	LaunchedEffect(newest) { model.sort(newest) }
	LaunchedEffect(genre) { model.filter(genre) }
	LaunchedEffect(state.loaded, initialFocus) {
		if (state.loaded && initialFocus) {
			repeat(2) { withFrameNanos {} }
			val fallback = when (model.kind) {
				"detail" -> "play"
				"search" -> "key:A"
				"home" -> state.data.rows.firstOrNull()?.items?.firstOrNull()?.let { "row:0:${it.id}" }
				else -> state.data.items.firstOrNull()?.let { "grid:${it.id}" }
			}
			try { (handles[focusedKey] ?: handles[fallback] ?: handles["nav:home"])?.requestFocus() } catch (_: IllegalStateException) { }
			initialFocus = false
		}
	}
	val lastVisible by remember { derivedStateOf { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 } }
	LaunchedEffect(lastVisible, state.loading, state.failed, state.data.items.size) {
		if (model.kind !in listOf("home", "detail") && lastVisible >= state.data.items.size - 8 && state.data.items.isNotEmpty() && !state.loading && !state.failed) model.more()
	}

	CompositionLocalProvider(LocalHandles provides handles, LocalFocusKey provides { focusedKey = it }) {
		Box(Modifier.fillMaxSize().background(Canvas)) {
			if (model.kind == "home" || model.kind == "detail") Backdrop(selected, backdrops, model.kind == "detail")
			Column(Modifier.fillMaxSize()) {
				ModernNav(model.kind, onHome = { navigation.reset(clearHistory = true) }, onMovies = { open("movies") }, onSeries = { open("series") }, onSearch = { open("search") })
				when (model.kind) {
					"home" -> LazyColumn(state = columnState, contentPadding = PaddingValues(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
						item(key = "hero") { Hero(selected, detail = false) }
						itemsIndexed(state.data.rows, key = { index, _ -> "row:$index" }) { index, row ->
							MediaRow(row.title, row.items, "row:$index", onFocus = { selected = it }, onClick = { openItem(it, row.libraries) })
						}
						item { Status(state, model::refresh) }
					}
					"detail" -> LazyColumn(state = columnState, contentPadding = PaddingValues(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
						item(key = "hero") { Hero(state.data.detail, detail = true) }
						item { DetailActions(state.data, state.loading, onRefresh = model::refresh) }
						if (state.data.seasons.isNotEmpty()) item {
							Row(Modifier.padding(horizontal = 42.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
								Label(stringResource(R.string.lbl_episodes), 20, bold = true)
								LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
								itemsIndexed(state.data.seasons, key = { _, season -> season.id.toString() }) { _, season ->
									Action(season.name.orEmpty(), "season:${season.id}") { model.season(season.id) }
								}
								}
							}
						}
						if (state.data.items.isNotEmpty()) item {
							MediaRow(if (state.data.seasons.isNotEmpty()) "" else stringResource(R.string.modern_related), state.data.items, "detail", onFocus = {}, onClick = { openItem(it) })
						}
						val people = state.data.detail?.people.orEmpty()
						if (people.isNotEmpty()) item {
							Column(Modifier.padding(horizontal = 42.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
								Label(stringResource(R.string.modern_cast), 20, bold = true)
								Label(people.take(12).joinToString("  ·  ") { it.name.orEmpty() }, 14, Muted, lines = 3)
							}
						}
						item { Status(state, model::refresh) }
					}
					else -> {
						Row(Modifier.padding(horizontal = 42.dp, vertical = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
							Label(stringResource(when (model.kind) { "search" -> R.string.lbl_search; "series" -> R.string.lbl_series; else -> R.string.lbl_movies }), 28, bold = true, modifier = Modifier.weight(1f))
							if (model.kind != "search") {
								Action(genre ?: stringResource(R.string.modern_genres), "filter", active = showGenres) { showGenres = !showGenres }
								Action(stringResource(if (newest) R.string.modern_newest else R.string.modern_az), "sort") { newest = !newest; model.sort(newest) }
							}
						}
						if (showGenres) LazyRow(contentPadding = PaddingValues(horizontal = 42.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
							item { Action(stringResource(R.string.modern_all), "genre:all", active = genre == null) { genre = null; model.filter(null) } }
							itemsIndexed(state.data.genres, key = { _, name -> name }) { _, name -> Action(name, "genre:$name", active = genre == name) { genre = name; model.filter(name) } }
						}
						Row(Modifier.fillMaxSize()) {
							if (model.kind == "search") SearchKeyboard(query, { query = it }, Modifier.width(310.dp).padding(start = 42.dp, end = 22.dp, top = 8.dp))
							LazyVerticalGrid(columns = GridCells.Adaptive(if (model.kind == "search") 190.dp else 195.dp), state = gridState,
								modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(start = if (model.kind == "search") 8.dp else 42.dp, end = 42.dp, top = 8.dp, bottom = 32.dp),
								horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
								gridItemsIndexed(state.data.items, key = { _, item -> item.id.toString() }) { _, item -> MediaCard(item, "grid:${item.id}", Modifier.fillMaxWidth(), onFocus = { selected = it }, onClick = { openItem(item) }) }
								item(span = { GridItemSpan(maxLineSpan) }) { Status(state, model::refresh) }
							}
						}
					}
				}
			}
		}
	}
}

@Composable
private fun ModernNav(kind: String, onHome: () -> Unit, onMovies: () -> Unit, onSeries: () -> Unit, onSearch: () -> Unit) {
	val activity = LocalActivity.current
	val context = LocalContext.current
	val session = koinInject<SessionRepository>()
	val media = koinInject<MediaManager>()
	val iconColors = ButtonDefaults.colors(containerColor = Panel, contentColor = Color.White, focusedContainerColor = Color.White, focusedContentColor = Canvas)
	Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 42.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		Label("JELLYFIN", 13, bold = true)
		Label("LITE", 10, Muted)
		Spacer(Modifier.weight(1f))
		Action(stringResource(R.string.lbl_home), "nav:home", active = kind == "home", onClick = onHome)
		Action(stringResource(R.string.lbl_movies), "nav:movies", active = kind == "movies", onClick = onMovies)
		Action(stringResource(R.string.lbl_series), "nav:series", active = kind == "series", onClick = onSeries)
		Action(stringResource(R.string.lbl_search), "nav:search", active = kind == "search", onClick = onSearch)
		Spacer(Modifier.weight(1f))
		Button(onClick = { activity?.startActivity(ActivityDestinations.userPreferences(context)) }, modifier = Modifier.size(38.dp), colors = iconColors, contentPadding = PaddingValues(8.dp)) {
			Icon(imageVector = ImageVector.vectorResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.lbl_settings))
		}
		Button(onClick = { media.clearAudioQueue(); session.destroyCurrentSession(); activity?.startActivity(ActivityDestinations.startup(context)); activity?.finish() }, modifier = Modifier.size(38.dp), colors = iconColors, contentPadding = PaddingValues(8.dp)) {
			Icon(imageVector = ImageVector.vectorResource(R.drawable.ic_user), contentDescription = stringResource(R.string.lbl_switch_user))
		}
	}
}

@Composable
private fun Hero(item: BaseItemDto?, detail: Boolean) {
	val series = item?.type == BaseItemKind.SERIES || item?.type == BaseItemKind.SEASON
	Column(Modifier.fillMaxWidth().heightIn(min = if (detail && !series) 200.dp else if (detail) 145.dp else 175.dp).padding(start = 42.dp, end = 42.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
		val title = if (item?.type == BaseItemKind.EPISODE) item.seriesName ?: item.name else item?.name
		Label(title ?: stringResource(R.string.home_section_continue_unified), if (detail) 38 else 34, bold = true, lines = 2, modifier = Modifier.fillMaxWidth(.65f))
		if (item != null) {
			Label(listOfNotNull(item.productionYear?.toString(), item.genres?.take(2)?.joinToString(" · "), item.runTimeTicks?.let { TimeUtils.formatMillis(it / 10_000) }).filter { it.isNotBlank() }.joinToString(" · "), 12, Muted)
			Label(item.overview.orEmpty(), 15, Color(0xFFDCE3EE), lines = if (detail) 3 else 2, modifier = Modifier.fillMaxWidth(.64f))
		}
	}
}

@Composable
private fun MediaRow(title: String, items: List<BaseItemDto>, key: String, onFocus: (BaseItemDto) -> Unit, onClick: (BaseItemDto) -> Unit) {
	Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
		if (title.isNotBlank()) Label(title, 20, bold = true, modifier = Modifier.padding(horizontal = 42.dp))
		LazyRow(modifier = Modifier.focusRestorer().focusGroup(), contentPadding = PaddingValues(horizontal = 42.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
			itemsIndexed(items, key = { _, item -> item.id.toString() }) { _, item -> MediaCard(item, "$key:${item.id}", Modifier.width(195.dp), onFocus, onClick = { onClick(item) }) }
		}
	}
}

@Composable
private fun DetailActions(data: ModernData, loading: Boolean, onRefresh: () -> Unit) {
	val item = data.detail ?: return
	val target = data.playItem
	val context = LocalContext.current
	val playback = koinInject<PlaybackHelper>()
	val mutations = koinInject<ItemMutationRepository>()
	val refresh = koinInject<DataRefreshService>()
	val scope = rememberCoroutineScope()
	var busy by remember { mutableStateOf(false) }
	var failed by remember { mutableStateOf(false) }
	fun mutate(favorite: Boolean) {
		busy = true
		scope.launch {
			try {
				if (favorite) mutations.setFavorite(item.id, item.userData?.isFavorite != true)
				else {
					mutations.setPlayed(item.id, item.userData?.played != true)
					refresh.lastPlayback = Instant.now()
					if (item.type == BaseItemKind.MOVIE) refresh.lastMoviePlayback = Instant.now() else refresh.lastTvPlayback = Instant.now()
				}
				failed = false
				onRefresh()
			} catch (error: CancellationException) { throw error }
			catch (_: Exception) { failed = true }
			finally { busy = false }
		}
	}
	Column(Modifier.padding(horizontal = 42.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
		Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
			val ticks = target?.userData?.playbackPositionTicks ?: 0L
			val label = if (ticks > 0L) stringResource(R.string.modern_resume, TimeUtils.formatMillis(ticks / 10_000)) else stringResource(R.string.lbl_play)
			Action(label, "play", enabled = target != null && !loading) { target?.let { playback.retrieveAndPlay(it.id, false, null, context) } }
			if (ticks > 0L) Action(stringResource(R.string.modern_start_over), "restart", enabled = !loading) { target?.let { playback.retrieveAndPlay(it.id, false, 0L, context) } }
			Action(stringResource(if (item.userData?.isFavorite == true) R.string.modern_unfavorite else R.string.modern_favorite), "favorite", enabled = !busy && !loading) { mutate(true) }
			Action(stringResource(if (item.userData?.played == true) R.string.modern_unwatched else R.string.modern_watched), "watched", enabled = !busy && !loading) { mutate(false) }
		}
		val position = target?.userData?.playbackPositionTicks ?: 0L
		val duration = target?.runTimeTicks ?: 0L
		if (item.type !in listOf(BaseItemKind.SERIES, BaseItemKind.SEASON) && position > 0L && duration > position) {
			Box(Modifier.width(310.dp).height(2.dp).background(Color(0x5548576A))) {
				Box(Modifier.fillMaxHeight().fillMaxWidth(position.toFloat() / duration).background(Color.White))
			}
			Label(stringResource(R.string.modern_remaining, TimeUtils.formatMillis((duration - position) / 10_000)), 12, Muted)
		}
		if (failed) Label(stringResource(R.string.modern_error), 13, Muted)
	}
}

@Composable
private fun SearchKeyboard(query: String, onQuery: (String) -> Unit, modifier: Modifier) {
	Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
		BasicTextField(query, onQuery, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 20.sp),
			modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(7.dp)).padding(12.dp))
		val characters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
		for (row in characters.chunked(6)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
			for (letter in row) Action(letter.toString(), "key:$letter", Modifier.width(37.dp)) { onQuery((query + letter).take(120)) }
		}
		Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			Action(stringResource(R.string.modern_space), "space", Modifier.weight(1f)) { onQuery((query + " ").take(120)) }
			Action(stringResource(R.string.modern_delete), "delete", Modifier.weight(1f)) { onQuery(query.dropLast(1)) }
		}
	}
}

@Composable
private fun Status(state: ModernState, retry: () -> Unit) {
	Column(Modifier.padding(horizontal = 42.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
		when {
			state.failed -> { Label(stringResource(R.string.modern_error), 14, Muted); Action(stringResource(R.string.modern_retry), "retry", onClick = retry) }
			state.loading -> Label(stringResource(R.string.modern_loading), 14, Muted)
			state.loaded && state.data.rows.isEmpty() && state.data.items.isEmpty() && state.data.detail == null -> Label(stringResource(R.string.modern_empty), 14, Muted)
		}
	}
}
