package org.jellyfin.androidtv.ui.modern

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontFamily
import org.jellyfin.androidtv.auth.repository.UserRepository
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.em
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
import org.jellyfin.androidtv.ui.composable.getResolutionName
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
import org.jellyfin.sdk.model.api.MediaStreamType
import org.koin.compose.koinInject
import java.time.Instant

private val Canvas = Color(0xFF090D14)
private val Muted = Color(0xFF9AAABD)
private val Panel = Color(0xFF1C2532)
private val CardShape = RoundedCornerShape(7.dp)
private val CardGap = 14.dp

private fun Modifier.cardFrame(focused: Boolean): Modifier =
	(if (focused) scale(1.025f).border(1.5.dp, Color.White, CardShape) else this).clip(CardShape)

private val LocalHandles = staticCompositionLocalOf { mutableMapOf<String, FocusRequester>() }
private val LocalFocusKey = staticCompositionLocalOf<(String) -> Unit> { {} }
private val LocalContentDown = staticCompositionLocalOf<() -> Unit> { {} }
private val LocalActionsDown = staticCompositionLocalOf<() -> Boolean> { { false } }
private val LocalCardUp = staticCompositionLocalOf<(String?) -> Unit> { {} }

// TV's default pivot scrolls even a fully visible action into the middle of the viewport.
// Move only enough to reveal the focused content, keeping an initially visible hero in place.
@OptIn(ExperimentalFoundationApi::class)
private object ModernBringIntoViewSpec : BringIntoViewSpec {
	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
		offset < 0f -> offset
		offset + size > containerSize -> (offset + size - containerSize).coerceAtMost(offset.coerceAtLeast(0f))
		else -> 0f
	}
}

@Composable
private fun Label(text: String, size: Int = 16, color: Color = Color.White, bold: Boolean = false, lines: Int = 1, modifier: Modifier = Modifier) {
	BasicText(text, modifier, style = TextStyle(color = color, fontFamily = FontFamily.SansSerif, fontSize = size.sp, lineHeight = (size * 1.2).sp,
		fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal), maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun handle(key: String): FocusRequester {
	val handles = LocalHandles.current
	// Directional links can refer to a target before its lazy item is composed.
	return remember(key, handles) { handles.getOrPut(key) { FocusRequester() } }
}

@Composable
private fun Action(text: String, key: String, modifier: Modifier = Modifier, active: Boolean = false, enabled: Boolean = true, icon: Int? = null, onClick: () -> Unit) {
	val focused = LocalFocusKey.current
	val actionsDown = LocalActionsDown.current
	val cardUp = LocalCardUp.current
	Button(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(7.dp),
		modifier = modifier.height(34.dp).onPreviewKeyEvent {
			if (key in setOf("play", "restart", "favorite", "watched", "season") && it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown) { actionsDown() }
			else if (key == "season" && it.key == Key.DirectionUp && it.type == KeyEventType.KeyDown) { cardUp(null); true } else false
		}.focusRequester(handle(key)).onFocusChanged { if (it.isFocused) focused(key) },
		colors = ButtonDefaults.colors(containerColor = if (active) Color(0xFF354050) else Panel,
			contentColor = Color.White, focusedContainerColor = Color(0xFFF3F5FA), focusedContentColor = Canvas, disabledContainerColor = Panel.copy(alpha = .5f), disabledContentColor = Muted),
		contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
	) {
		if (icon != null) {
			Icon(ImageVector.vectorResource(icon), contentDescription = null, modifier = Modifier.size(16.dp))
			Spacer(Modifier.width(6.dp))
		}
		org.jellyfin.androidtv.ui.base.Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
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
private fun MediaCard(item: BaseItemDto, key: String, modifier: Modifier = Modifier, onFocus: (BaseItemDto) -> Unit, onClick: () -> Unit, episodeDetails: Boolean = false, upKey: String? = null) {
	var focused by remember { mutableStateOf(false) }
	val changed = LocalFocusKey.current
	val upTarget = upKey?.let { handle(it) }
	val cardUp = LocalCardUp.current
	Column(modifier.onPreviewKeyEvent {
		if (upKey != null && it.key == Key.DirectionUp && it.type == KeyEventType.KeyDown) { cardUp(upKey); true } else false
	}.focusProperties { if (upTarget != null) up = upTarget }.focusRequester(handle(key)).onFocusChanged {
		focused = it.isFocused
		if (focused) { changed(key); onFocus(item) }
	}.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)) {
		Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).cardFrame(focused)) {
			Artwork(item, Modifier.fillMaxSize())
			val position = item.userData?.playbackPositionTicks ?: 0L
			val duration = item.runTimeTicks ?: 0L
			if (position > 0L && duration > position) {
				Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp).height(3.dp).clip(CircleShape).background(Color(0x99090D14))) {
					Box(Modifier.fillMaxWidth(position.toFloat() / duration).fillMaxHeight().background(Color.White))
				}
			}
		}
		Spacer(Modifier.height(5.dp))
		Label(if (episodeDetails) listOfNotNull(item.indexNumber?.toString(), item.name).joinToString(". ") else if (item.type == BaseItemKind.EPISODE) item.seriesName ?: item.name.orEmpty() else item.name.orEmpty(), 13, bold = true)
		Spacer(Modifier.height(3.dp))
		Label(if (episodeDetails) episodeSubtitle(item) else subtitle(item), 10, Muted)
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
	var initialSelection by remember { mutableStateOf(true) }
	LaunchedEffect(item?.id, enabled) {
		if (!enabled || item == null) { url = null; return@LaunchedEffect }
		// Delay artwork on fast focus changes, but show the initial backdrop immediately.
		if (!initialSelection) delay(ModernArtworkPolicy.FOCUS_DELAY_MS)
		initialSelection = false
		val image = ModernArtworkPolicy.backdrop(item, enabled)
		url = image?.getUrl(api, maxWidth = ModernArtworkPolicy.WIDTH, maxHeight = ModernArtworkPolicy.HEIGHT)
	}
	// No image request, image layer or animation is composed when backgrounds are disabled.
	if (enabled && url != null) {
		val request = remember(url) { ImageRequest.Builder(context).data(url).size(ModernArtworkPolicy.WIDTH, ModernArtworkPolicy.HEIGHT).crossfade(false).build() }
		Box(Modifier.fillMaxWidth().height(if (detail) 340.dp else 285.dp).clipToBounds()) {
			// Fit the complete frame into the right-hand 62%, rather than enlarging it to the screen.
			// Only the fades obscure its edges; the source itself is never centre-cropped.
			Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(.62f).wrapContentHeight(Alignment.Top, unbounded = true).aspectRatio(16f / 9f)) {
				AsyncImage(model = request, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alignment = Alignment.TopEnd)
				Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
					0f to Canvas, .12f to Canvas.copy(alpha = .97f), .26f to Canvas.copy(alpha = .84f),
					.42f to Canvas.copy(alpha = .54f), .60f to Canvas.copy(alpha = .19f),
					.78f to Canvas.copy(alpha = .04f), 1f to Color.Transparent)))
				if (detail) {
					// Fade within the artwork's actual bounds so its bottom edge is fully hidden.
					Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
						0f to Canvas.copy(alpha = .6f), .18f to Color.Transparent, .32f to Color.Transparent,
						.48f to Canvas.copy(alpha = .16f), .64f to Canvas.copy(alpha = .48f),
						.80f to Canvas.copy(alpha = .82f), .94f to Canvas.copy(alpha = .98f), 1f to Canvas)))
				}
			}
			if (!detail) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
				0f to Canvas.copy(alpha = .6f), .20f to Color.Transparent, .48f to Canvas.copy(alpha = .08f), 1f to Canvas)))
		}
	}
}

@OptIn(ExperimentalFoundationApi::class)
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
	var detailResumePending by rememberSaveable { mutableStateOf(false) }
	var screenResumed by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
	val columnState = rememberLazyListState()
	val firstHomeRowState = rememberLazyListState()
	val detailRowState = rememberLazyListState()
	val focusScope = rememberCoroutineScope()
	var detailActionKey by rememberSaveable { mutableStateOf("play") }
	val gridState = rememberLazyGridState()
	var query by rememberSaveable { mutableStateOf("") }
	var genre by rememberSaveable { mutableStateOf<String?>(null) }
	var newest by rememberSaveable { mutableStateOf(false) }
	val activity = LocalActivity.current
	fun enterContent(fromActions: Boolean = false) {
		focusScope.launch {
			val target = when (model.kind) {
				"home" -> {
					columnState.scrollToItem(0)
					firstHomeRowState.scrollToItem(0)
					state.data.rows.firstOrNull()?.let { row -> row.items.firstOrNull()?.let { "row:${row.key}:${it.id}" } }
				}
				"detail" -> if (fromActions && state.data.items.isNotEmpty()) {
					// Hero is index 0; a season selector, if present, is index 1.
					val rowIndex = if (state.data.seasons.isNotEmpty()) 2 else 1
					val rowVisible = columnState.layoutInfo.visibleItemsInfo.any { it.index == rowIndex }
					if (!rowVisible) columnState.scrollToItem(rowIndex)
					// The row can retain a horizontal offset after playback or a data refresh.
					// Compose the first card before requesting its focus.
					detailRowState.scrollToItem(0)
					"detail:${state.data.items.first().id}"
				} else { columnState.scrollToItem(0); "play" }
				"search" -> "key:A"
				else -> {
					gridState.scrollToItem(0)
					state.data.items.firstOrNull()?.let { "grid:${it.id}" }
				}
			}
			repeat(2) { withFrameNanos {} }
			handles[target]?.requestFocus()
		}
	}
	fun open(kind: String, id: String? = null) { navigation.navigate(fragmentDestination<ModernFragment>("kind" to kind, "id" to id)) }
	fun openTab(kind: String) { navigation.selectTab(fragmentDestination<ModernFragment>("kind" to kind)) }
	fun openItem(item: BaseItemDto, library: Boolean = false) { open(if (library) "library" else "detail", item.id.toString()) }

	DisposableEffect(owner, backgrounds) {
		backgrounds.clearBackgrounds()
		backgrounds.disable()
		val observer = LifecycleEventObserver { _, event ->
			if (event == Lifecycle.Event.ON_PAUSE) {
				screenResumed = false
				if (model.kind == "detail") detailResumePending = true
			}
			if (event == Lifecycle.Event.ON_RESUME) {
				screenResumed = true
				backdrops = preferences[UserPreferences.backdropEnabled]
				backgrounds.clearBackgrounds()
				backgrounds.disable()
			}
		}
		owner.lifecycle.addObserver(observer)
		onDispose { owner.lifecycle.removeObserver(observer); backgrounds.clearBackgrounds() }
	}
	LaunchedEffect(detailResumePending, screenResumed, state.loaded, state.loading) {
		if (model.kind == "detail" && detailResumePending && screenResumed && state.loaded && !state.loading) {
			columnState.scrollToItem(0)
			detailRowState.scrollToItem(0)
			repeat(2) { withFrameNanos {} }
			handles[detailActionKey]?.requestFocus()
			detailResumePending = false
		}
	}
	LaunchedEffect(state.data) {
		val all = state.data.rows.filterNot { it.libraries }.flatMap { it.items } + state.data.items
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
				"home" -> "nav:home"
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

	CompositionLocalProvider(LocalHandles provides handles, LocalFocusKey provides {
		if (state.loaded) focusedKey = it
		if (it in setOf("play", "restart", "favorite", "watched")) detailActionKey = it
	}, LocalContentDown provides { enterContent() }, LocalActionsDown provides { if (state.data.items.isNotEmpty()) { enterContent(fromActions = true); true } else false }, LocalCardUp provides { requestedKey ->
		focusScope.launch {
			val targetKey = requestedKey ?: detailActionKey
			columnState.scrollToItem(if (targetKey == "season") 1 else 0)
			repeat(2) { withFrameNanos {} }
			handles[targetKey]?.requestFocus()
		}
	}, LocalBringIntoViewSpec provides ModernBringIntoViewSpec) {
		Box(Modifier.fillMaxSize().background(Canvas)) {
			if (model.kind == "home" || model.kind == "detail") Backdrop(selected, backdrops, model.kind == "detail")
			Column(Modifier.fillMaxSize()) {
				ModernNav(model.kind, onHome = { navigation.selectTab(Destinations.home) }, onMovies = { openTab("movies") }, onSeries = { openTab("series") }, onSearch = { openTab("search") })
				when (model.kind) {
					"home" -> Column(Modifier.weight(1f).fillMaxWidth()) {
						val rows = state.data.rows
						var visibleRowCount by remember(model.kind) { mutableStateOf(0) }
						LaunchedEffect(rows.size) {
							if (visibleRowCount > rows.size) visibleRowCount = rows.size
							// Reveal one row per frame so the first screen is not blocked by all rows at once.
							while (visibleRowCount < rows.size) {
								withFrameNanos { }
								visibleRowCount++
							}
						}
						val visibleRows = rows.take(visibleRowCount)
						// The preview is not a lazy-list item: focus scrolling must never hide it behind the menu.
						Hero(selected, detail = false)
						// Keep the section heading, spacing and focus outline below the fixed preview.
						val headingInset = with(LocalDensity.current) { ((18 * 1.2).sp.roundToPx() + 19.dp.roundToPx()).toFloat() }
						val homeScroll = remember(headingInset) { FocusInsetSpec(headingInset, 0f) }
						CompositionLocalProvider(LocalBringIntoViewSpec provides homeScroll) {
							LazyColumn(state = columnState, modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
								contentPadding = PaddingValues(top = 8.dp, bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
								itemsIndexed(visibleRows, key = { _, row -> row.key }) { index, row ->
									MediaRow(row.title, row.items, "row:${row.key}", onFocus = { if (!row.libraries) selected = it }, onClick = { openItem(it, row.libraries) }, listState = if (index == 0) firstHomeRowState else null)
								}
								item { Status(state, model::refresh) }
							}
						}
					}
					"detail" -> if (state.data.detail == null) {
						Box(Modifier.weight(1f).fillMaxWidth().padding(top = 50.dp)) { Status(state, model::refresh) }
					} else LazyColumn(state = columnState, modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentPadding = PaddingValues(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
						item(key = "hero") {
							Column {
								Row(Modifier.padding(start = 42.dp, top = 6.dp)) {
									Action("‹  " + stringResource(R.string.modern_back), "back") { navigation.goBack() }
								}
								Hero(state.data.detail, detail = true)
								Spacer(Modifier.height(24.dp))
								// Refreshing cached data must not remove focus from the actions.
								DetailActions(state.data, state.loading && !state.loaded, onRefresh = model::refreshUserData)
							}
						}
						if (state.data.seasons.isNotEmpty()) item {
							Row(Modifier.padding(start = 42.dp, end = 42.dp, top = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
								Label(stringResource(R.string.lbl_episodes), 18, bold = true, modifier = Modifier.weight(1f))
								val seasons = state.data.seasons
								ChoiceMenu(seasons.firstOrNull { it.id == state.data.selectedSeason }?.name.orEmpty(), "season",
									seasons.map { it.name.orEmpty() }, seasons.indexOfFirst { it.id == state.data.selectedSeason }.coerceAtLeast(0)) { model.season(seasons[it].id) }
							}
						}
						if (state.data.items.isNotEmpty()) item {
							MediaRow(if (state.data.seasons.isNotEmpty()) "" else stringResource(R.string.modern_related), state.data.items, "detail", onFocus = {}, onClick = { openItem(it) }, episodeDetails = state.data.seasons.isNotEmpty(), cardWidth = if (state.data.seasons.isEmpty()) 164 else 195, listState = detailRowState, upKey = if (state.data.seasons.isNotEmpty()) "season" else detailActionKey)
						}
						val people = state.data.detail?.people.orEmpty()
						if (people.isNotEmpty()) item {
							Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
								Label(stringResource(R.string.modern_cast), 18, bold = true, modifier = Modifier.padding(horizontal = 42.dp))
								CardRow {
									itemsIndexed(people, key = { index, person -> "$index:${person.id}" }) { _, person ->
										var focused by remember { mutableStateOf(false) }
										Column(Modifier.width(164.dp).height(78.dp).cardFrame(focused)
											.onFocusChanged { focused = it.isFocused }.focusable().background(Panel).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
											Label(person.name.orEmpty(), 12, bold = true, lines = 2)
											person.role?.let { Label(it, 10, Muted, lines = 2) }
										}
									}
								}
							}
						}
						item { Status(state, model::refresh) }
					}
					else -> Column(Modifier.weight(1f).fillMaxWidth()) {
						val search = model.kind == "search"
						Row(Modifier.padding(start = 42.dp, end = 42.dp, top = 16.dp, bottom = 20.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
							Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
								Label(if (search) stringResource(R.string.lbl_search) else state.data.title ?: stringResource(if (model.kind == "series") R.string.lbl_series else R.string.lbl_movies), if (search) 28 else 32, bold = true)
								if (!search && state.loaded) Label(stringResource(R.string.modern_library_count, state.data.total), 12, Muted)
							}
							if (!search) {
								val choices = listOf(stringResource(R.string.modern_all)) + state.data.genres
								ChoiceMenu(genre ?: stringResource(R.string.modern_genres), "filter", choices, choices.indexOf(genre).coerceAtLeast(0)) { genre = state.data.genres.getOrNull(it - 1) }
								ChoiceMenu(stringResource(if (newest) R.string.modern_newest else R.string.modern_az), "sort", listOf(stringResource(R.string.modern_az), stringResource(R.string.modern_newest)), if (newest) 1 else 0) { newest = it == 1 }
							}
						}
						Row(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
							if (search) SearchKeyboard(query, { query = it }, Modifier.width(337.dp).padding(start = 42.dp, end = 28.dp))
							Column(Modifier.weight(1f).fillMaxHeight()) {
								if (search) Column(Modifier.padding(start = 18.dp, end = 42.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
									Label(if (query.isBlank()) stringResource(R.string.modern_search_hint) else stringResource(R.string.modern_search_results, query), 18, bold = true)
									if (query.isNotBlank() && state.loaded) Label(stringResource(R.string.modern_result_count, state.data.total), 11, Muted)
								}
								LazyVerticalGrid(columns = GridCells.Fixed(if (search) 2 else 4), state = gridState,
									modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = if (search) 18.dp else 42.dp, end = 42.dp, top = 4.dp, bottom = 24.dp),
									horizontalArrangement = Arrangement.spacedBy(CardGap), verticalArrangement = Arrangement.spacedBy(18.dp)) {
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
}

@Composable
private fun NavTab(text: String, key: String, active: Boolean, onClick: () -> Unit) {
	val focusChanged = LocalFocusKey.current
	val contentDown = LocalContentDown.current
	Button(onClick = onClick, shape = CircleShape,
		modifier = Modifier.height(30.dp).onPreviewKeyEvent {
			if (it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown) { contentDown(); true } else false
		}.focusRequester(handle(key)).onFocusChanged { if (it.isFocused) focusChanged(key) },
		colors = ButtonDefaults.colors(containerColor = if (active) Color.White.copy(alpha = .13f) else Color.Transparent,
			contentColor = if (active) Color.White else Color(0xFFB6BECB), focusedContainerColor = Color(0xFFF0F4FA), focusedContentColor = Canvas),
		contentPadding = PaddingValues(horizontal = 11.dp, vertical = 4.dp)) {
		org.jellyfin.androidtv.ui.base.Text(text, fontSize = 13.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
	}
}

@Composable
private fun ModernNav(kind: String, onHome: () -> Unit, onMovies: () -> Unit, onSeries: () -> Unit, onSearch: () -> Unit) {
	val activity = LocalActivity.current
	val context = LocalContext.current
	val session = koinInject<SessionRepository>()
	val media = koinInject<MediaManager>()
	val userRepository = koinInject<UserRepository>()
	val user by userRepository.currentUser.collectAsState()
	val focusChanged = LocalFocusKey.current
	val iconColors = ButtonDefaults.colors(containerColor = Color.Transparent, contentColor = Color(0xFFC7CED9), focusedContainerColor = Color.White, focusedContentColor = Canvas)
	Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 42.dp)) {
		Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			BasicText("JELLYFIN", style = TextStyle(color = Color(0xFFE3E7EE), fontFamily = FontFamily.SansSerif, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp))
			BasicText("LITE", style = TextStyle(color = Color(0xFF8BA3BB), fontSize = 7.sp, letterSpacing = 1.5.sp))
		}
		Row(Modifier.align(Alignment.Center).focusRestorer().focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
			NavTab(stringResource(R.string.lbl_home), "nav:home", kind == "home", onHome)
			NavTab(stringResource(R.string.lbl_movies), "nav:movies", kind == "movies", onMovies)
			NavTab(stringResource(R.string.lbl_series), "nav:series", kind == "series", onSeries)
			NavTab(stringResource(R.string.lbl_search), "nav:search", kind == "search", onSearch)
		}
		Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
			Button(onClick = { activity?.startActivity(ActivityDestinations.userPreferences(context)) },
				modifier = Modifier.size(32.dp).focusRequester(handle("nav:settings")).onFocusChanged { if (it.isFocused) focusChanged("nav:settings") },
				shape = CircleShape, colors = iconColors, contentPadding = PaddingValues(7.dp)) {
				Icon(imageVector = ImageVector.vectorResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.lbl_settings))
			}
			Button(onClick = { media.clearAudioQueue(); session.destroyCurrentSession(); activity?.startActivity(ActivityDestinations.startup(context)); activity?.finish() },
				modifier = Modifier.size(28.dp).focusRequester(handle("nav:user")).onFocusChanged { if (it.isFocused) focusChanged("nav:user") },
				shape = CircleShape, colors = ButtonDefaults.colors(containerColor = Color(0xFF2A3545), contentColor = Color(0xFFD9E3ED), focusedContainerColor = Color.White, focusedContentColor = Canvas), contentPadding = PaddingValues(6.dp)) {
				org.jellyfin.androidtv.ui.base.Text(user?.name.orEmpty().take(1).uppercase().ifBlank { "•" }, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
			}
		}
	}
}

@Composable
private fun Hero(item: BaseItemDto?, detail: Boolean) {
	val title = (if (item?.type == BaseItemKind.EPISODE) item.seriesName ?: item.name else item?.name)
		?: if (detail) "" else stringResource(R.string.home_section_continue_unified)
	val longTitle = title.length > 27
	val series = item?.type == BaseItemKind.SERIES || item?.type == BaseItemKind.SEASON
	val metadata = listOfNotNull(item?.productionYear?.toString(), item?.genres?.take(2)?.joinToString(" · "),
		if (detail && !series) item?.runTimeTicks?.takeIf { it > 0L }?.let { TimeUtils.formatMillis(it / 10_000) } else null, item?.officialRating).filter { it.isNotBlank() }.joinToString(" · ")
	val overview = remember(item?.overview) { androidx.core.text.HtmlCompat.fromHtml(item?.overview.orEmpty(), androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY).toString().trim() }
	Column((if (detail) Modifier.heightIn(min = if (series) 155.dp else 182.dp) else Modifier.height(198.dp))
		.fillMaxWidth().padding(start = 42.dp, end = 42.dp, top = if (detail) 14.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
		if (!detail && item != null) {
			val type = stringResource(if (item.type == BaseItemKind.EPISODE || item.type == BaseItemKind.SERIES) R.string.lbl_series else R.string.lbl_movies)
			BasicText(type.uppercase(), style = TextStyle(color = Muted, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp))
		}
		BasicText(title, modifier = Modifier.fillMaxWidth(.7f).heightIn(max = 80.dp),
			autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = if (longTitle) 36.sp else 50.sp, stepSize = 2.sp),
			style = TextStyle(color = Color.White, fontFamily = FontFamily.SansSerif,
			lineHeight = 1.08.em, fontWeight = FontWeight.Bold,
			letterSpacing = if (title.length < 14) 1.5.sp else 0.sp), maxLines = if (!longTitle) 1 else 2, overflow = TextOverflow.Ellipsis)
		if (metadata.isNotBlank()) Label(metadata, 12, Muted)
		if (overview.isNotBlank()) Label(overview, 14, Color(0xFFDCE3EE), lines = if (detail) 2 else if (longTitle) 1 else 2, modifier = Modifier.fillMaxWidth(.64f))
		if (detail && item != null) MediaBadges(item)
		if (!detail && !longTitle && item?.type == BaseItemKind.EPISODE) Label(subtitle(item), 11, Muted, modifier = Modifier.fillMaxWidth(.7f))
	}
}

@Composable
private fun MediaBadges(item: BaseItemDto) {
	val source = item.mediaSources?.firstOrNull { !it.mediaStreams.isNullOrEmpty() }
	val streams = source?.mediaStreams ?: item.mediaStreams.orEmpty()
	if (streams.isEmpty()) return
	val video = streams.preferredStream(MediaStreamType.VIDEO)
	val audio = streams.preferredStream(MediaStreamType.AUDIO, source?.defaultAudioStreamIndex)
	val width = video?.width ?: 0
	val height = video?.height ?: 0
	val badges = listOfNotNull(
		if (video != null && width > 0 && height > 0) getResolutionName(width, height, video.isInterlaced) else null,
		rangeBadge(video?.videoDoViTitle, video?.videoRangeType),
		audioBadge(audio?.codec, audio?.profile),
		audio?.language?.uppercase()?.takeUnless { it.isBlank() || it == "UND" },
		if (streams.any { it.type == MediaStreamType.SUBTITLE }) stringResource(R.string.modern_subtitles_available) else null,
	)
	if (badges.isEmpty()) return
	Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		for (badge in badges) {
			Label(badge, 10, Color(0xFFD4DFEC), bold = true, modifier = Modifier
				.background(Panel, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 3.dp))
		}
	}
}

// Reserve space around the focused card, shrinking the insets if the viewport is too small.
@OptIn(ExperimentalFoundationApi::class)
internal class FocusInsetSpec(private val start: Float, private val end: Float = start) : BringIntoViewSpec {
	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
		val total = start + end
		val scale = if (total > 0f) ((containerSize - size) / total).coerceIn(0f, 1f) else 0f
		return ModernBringIntoViewSpec.calculateScrollDistance(offset - start * scale, size, containerSize - total * scale)
	}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardRow(
	modifier: Modifier = Modifier,
	state: LazyListState = rememberLazyListState(),
	content: LazyListScope.() -> Unit,
) {
	val margin = 42.dp
	val inset = with(LocalDensity.current) { margin.roundToPx().toFloat() }
	val scrollSpec = remember(inset) { FocusInsetSpec(inset) }
	CompositionLocalProvider(LocalBringIntoViewSpec provides scrollSpec) {
		LazyRow(
			state = state, modifier = modifier, contentPadding = PaddingValues(horizontal = margin, vertical = 3.dp),
			horizontalArrangement = Arrangement.spacedBy(CardGap), content = content,
		)
	}
}

@Composable
private fun MediaRow(title: String, items: List<BaseItemDto>, key: String, onFocus: (BaseItemDto) -> Unit, onClick: (BaseItemDto) -> Unit, episodeDetails: Boolean = false, cardWidth: Int = 195, listState: LazyListState? = null, upKey: String? = null) {
	val rowState = listState ?: rememberLazyListState()
	Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
		if (title.isNotBlank()) Label(title, 18, bold = true, modifier = Modifier.padding(horizontal = 42.dp))
		CardRow(Modifier.focusRestorer().focusGroup(), rowState) {
			itemsIndexed(items, key = { _, item -> item.id.toString() }) { _, item -> MediaCard(item, "$key:${item.id}", Modifier.width(cardWidth.dp), onFocus, onClick = { onClick(item) }, episodeDetails = episodeDetails, upKey = upKey) }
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
			Action(label, "play", icon = R.drawable.ic_play, enabled = target != null && !loading) { target?.let { playback.retrieveAndPlay(it.id, false, null, context) } }
			if (ticks > 0L) Action(stringResource(R.string.modern_start_over), "restart", enabled = !loading) { target?.let { playback.retrieveAndPlay(it.id, false, 0L, context) } }
			Action(stringResource(if (item.userData?.isFavorite == true) R.string.modern_unfavorite else R.string.modern_favorite), "favorite", icon = R.drawable.ic_heart, enabled = !busy && !loading) { mutate(true) }
			Action(stringResource(if (item.userData?.played == true) R.string.modern_unwatched else R.string.modern_watched), "watched", icon = if (item.userData?.played == true) R.drawable.ic_unwatch else R.drawable.ic_watch, enabled = !busy && !loading) { mutate(false) }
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
private fun episodeSubtitle(item: BaseItemDto): String {
	val duration = item.runTimeTicks ?: 0L
	val position = item.userData?.playbackPositionTicks ?: 0L
	return listOfNotNull(duration.takeIf { it > 0 }?.let { TimeUtils.formatMillis(it / 10_000) },
		when {
			position in 1 until duration -> stringResource(R.string.modern_remaining, TimeUtils.formatMillis((duration - position) / 10_000))
			item.userData?.played == true -> stringResource(R.string.modern_seen)
			else -> null
		}).joinToString(" · ")
}

@Composable
private fun ChoiceMenu(label: String, key: String, choices: List<String>, selected: Int, onChoice: (Int) -> Unit) {
	var expanded by remember { mutableStateOf(false) }
	var restoreFocus by remember { mutableStateOf(false) }
	val handles = LocalHandles.current
	fun dismiss() { expanded = false; restoreFocus = true }
	LaunchedEffect(expanded, restoreFocus) {
		if (!expanded && restoreFocus) {
			repeat(2) { withFrameNanos {} }
			handles[key]?.requestFocus()
			restoreFocus = false
		}
	}
	Box {
		Action("$label  ▾", key, Modifier.widthIn(max = 230.dp), active = key == "filter" && selected > 0) { expanded = true }
		if (expanded) Popup(alignment = Alignment.TopEnd, offset = IntOffset(0, with(LocalDensity.current) { 40.dp.roundToPx() }),
			onDismissRequest = { dismiss() }, properties = PopupProperties(focusable = true)) {
			val listState = rememberLazyListState(initialFirstVisibleItemIndex = selected)
			LazyColumn(state = listState, modifier = Modifier.width(235.dp).heightIn(max = 240.dp).background(Panel, RoundedCornerShape(8.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
				itemsIndexed(choices) { index, value -> Action(value, "$key:option:$index", Modifier.fillMaxWidth(), active = index == selected) { onChoice(index); dismiss() } }
			}
			LaunchedEffect(Unit) {
				withFrameNanos { }
				handles["$key:option:$selected"]?.requestFocus()
			}
		}
	}
}

@Composable
private fun SearchKeyboard(query: String, onQuery: (String) -> Unit, modifier: Modifier) {
	Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
		BasicTextField(query, { onQuery(it.take(120)) }, singleLine = true, keyboardOptions = KeyboardOptions.Default.copy(showKeyboardOnFocus = false), textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
			modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(7.dp)).padding(12.dp))
		Label(stringResource(R.string.modern_search_hint), 10, Muted, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
		val characters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
		for (row in characters.chunked(6)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			for (letter in row) Action(letter.toString(), "key:$letter", Modifier.weight(1f)) { onQuery((query + letter).take(120)) }
		}
		Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
			state.loading -> {
				// Skip the text entirely for fast loads without delaying content or errors.
				var visible by remember { mutableStateOf(false) }
				LaunchedEffect(Unit) { delay(300); visible = true }
				if (visible) Label(stringResource(R.string.modern_loading), 14, Muted)
			}
			state.loaded && state.data.rows.isEmpty() && state.data.items.isEmpty() && state.data.detail == null -> Label(stringResource(R.string.modern_empty), 14, Muted)
		}
	}
}
