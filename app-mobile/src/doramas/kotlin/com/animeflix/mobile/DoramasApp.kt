package com.animeflix.mobile

import android.app.UiModeManager
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.animeflix.data.Dorama
import com.animeflix.data.DoramaAvailability
import com.animeflix.data.DoramaEpisode
import com.animeflix.data.DoramaDetails
import com.animeflix.data.DoramaFilter
import com.animeflix.data.DoramaFilterOption
import com.animeflix.data.DoramaPublication
import com.animeflix.data.DoramasCatalog
import com.animeflix.data.ProfileAnimeRepository
import com.animeflix.data.ProfileEntry
import com.animeflix.playback.LocalProfileSwitchFocus
import com.animeflix.playback.tvRemoteFocus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private enum class LibraryTab(val label: String) {
    Recent("Últimos"), Catalog("Doramas"), Movies("Películas"), Favorites("Mi lista"), History("Historial")
}
private enum class DetailTab(val label: String) { Episodes("Episodios"), Details("Detalles"), Similar("Similares") }

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun ProductApp() {
    val context = LocalContext.current
    val tv = remember(context) {
        context.getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }
    val switchProfile = LocalProfileSwitchFocus.current
    val navigationFocus = remember { FocusRequester() }
    val repository = remember { ProfileAnimeRepository.create(context) }
    val entries by repository.observeDoramasEntries().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(LibraryTab.Catalog) }
    val movies = tab == LibraryTab.Movies
    val browsing = movies || tab == LibraryTab.Catalog
    val filterFocus = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var filters by remember { mutableStateOf(emptyMap<DoramaFilter, DoramaFilterOption>()) }
    var showFilters by remember { mutableStateOf(false) }
    var catalogJob by remember { mutableStateOf<Job?>(null) }
    val searchTerm = query.trim()
    val linkedSlug = searchTerm.takeIf { it.startsWith(DoramasCatalog.ORIGIN + "/") }?.let { if (movies) DoramasCatalog.movieSlug(it) else DoramasCatalog.series(it) }
    val remoteSearch = browsing && searchTerm.isNotEmpty() && linkedSlug == null
    val searchKey = searchTerm to filters
    var searchResult by remember(movies) { mutableStateOf<Pair<Pair<String, Map<DoramaFilter, DoramaFilterOption>>, List<Dorama>>?>(null) }
    var searchError by remember { mutableStateOf(false) }
    var searchRetry by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Dorama?>(null) }
    var playing by remember { mutableStateOf<DoramaEpisode?>(null) }
    var playingTitle by remember { mutableStateOf("") }
    val catalog = remember { mutableStateListOf<Dorama>() }
    var page by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var details by remember { mutableStateOf<DoramaDetails?>(null) }
    val episodes = details?.takeIf { it.show.url == selected?.url }?.episodes
    var detailTab by remember(selected?.slug) { mutableStateOf(DetailTab.Episodes) }
    var previousDetails by remember { mutableStateOf(emptyList<Dorama>()) }
    var detailError by remember { mutableStateOf(false) }
    var detailRetry by remember { mutableIntStateOf(0) }
    var hideWatched by rememberSaveable { mutableStateOf(false) }
    var previousTarget by remember { mutableStateOf<DoramaEpisode?>(null) }
    var marking by remember { mutableStateOf(false) }
    var recent by remember { mutableStateOf<List<DoramaPublication>?>(null) }
    val dayFormat = remember { java.time.format.DateTimeFormatter.ofPattern("EEEE d MMM", Locale.forLanguageTag("es")) }
    var selectedDay by rememberSaveable { mutableStateOf<String?>(null) }
    var recentError by remember { mutableStateOf(false) }
    var recentRetry by remember { mutableIntStateOf(0) }

    fun nextPage() {
        if (loading || !hasMore) return
        loading = true
        error = null
        catalogJob = scope.launch {
            try {
                val next = DoramasCatalog.catalog(page, filters, movies)
                val existing = catalog.mapTo(mutableSetOf()) { it.slug }
                val additions = next.filter { it.slug !in existing }
                catalog.addAll(additions)
                hasMore = additions.isNotEmpty()
                page++
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                error = "No se pudo cargar el catálogo."
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(filters, movies) {
        catalogJob?.cancel()
        catalogJob?.join()
        catalog.clear()
        page = 1
        hasMore = true
        nextPage()
    }
    LaunchedEffect(remoteSearch, searchKey, searchRetry, movies) {
        if (!remoteSearch) return@LaunchedEffect
        searchError = false
        delay(300)
        try {
            searchResult = searchKey to DoramasCatalog.search(searchTerm, filters, movies)
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            searchError = true
        }
    }
    LaunchedEffect(tab, recentRetry) {
        if (tab != LibraryTab.Recent || recent != null) return@LaunchedEffect
        recentError = false
        try {
            recent = DoramasCatalog.recent()
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            recentError = true
        }
    }
    LaunchedEffect(selected, detailRetry) {
        val dorama = selected ?: return@LaunchedEffect
        details = null
        detailError = false
        try {
            details = DoramasCatalog.details(dorama)
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            detailError = true
        }
    }

    val favorites = entries.filter { it.kind == "favorite" && it.json()?.optBoolean("enabled") == true }
        .mapNotNull { row ->
            val slug = DoramasCatalog.series(row.itemKey) ?: DoramasCatalog.movieSlug(row.itemKey) ?: return@mapNotNull null
            val data = row.json() ?: return@mapNotNull null
            Dorama(slug, data.optString("title"), data.optString("posterUrl"), DoramasCatalog.movieSlug(row.itemKey) != null)
        }.associateBy { it.url }
    val history = entries.filter { it.kind == "opened" }.sortedByDescending { it.json()?.optLong("openedAt") }
    val progress = entries.filter { it.kind == "progress" }.associateBy { it.itemKey }
    val watched = entries.filter { it.kind == "watched" && it.json()?.optBoolean("watched") == true }
        .mapTo(mutableSetOf()) { it.itemKey }
    val hideCaughtUp = entries.find { it.kind == "preference" && it.itemKey == "hideCaughtUp" }
        ?.json()?.optBoolean("enabled") == true

    fun play(episode: DoramaEpisode, title: String) {
        scope.launch { repository.recordDoramaOpened(episode, title) }
        playingTitle = title
        playing = episode
    }

    fun reportProgress(episode: DoramaEpisode, position: Long, duration: Long) {
        if (duration !in 60_000..86_400_000 || position !in 0..duration) return
        scope.launch {
            repository.saveDoramaProgress(episode, position, duration)
            if (position >= duration - 1_000 && episode.url !in watched) repository.markDoramaWatched(episode, true)
        }
    }

    val activeEpisode = playing
    if (activeEpisode != null) {
        key(activeEpisode) {
            val resume = remember { progress[activeEpisode.url]?.json()?.optLong("positionMs") ?: 0L }
            var native by remember { mutableStateOf<com.animeflix.model.PlaybackServer?>(null) }
            var preferWeb by remember { mutableStateOf(false) }
            val mark = { scope.launch { repository.markDoramaWatched(activeEpisode, activeEpisode.url !in watched) }; Unit }
            val server = native
            if (server == null) {
                DoramasPlayer(activeEpisode, playingTitle, resume, activeEpisode.url in watched, mark,
                    { position, duration -> reportProgress(activeEpisode, position, duration) }, { playing = null },
                    { if (!preferWeb) native = it })
            } else {
                com.animeflix.playback.NativeServerScreen(playingTitle, activeEpisode.url, listOf(server), false,
                    null, progress[activeEpisode.url]?.json()?.optLong("positionMs") ?: resume, activeEpisode.url in watched,
                    { _, position, duration -> reportProgress(activeEpisode, position, duration) }, mark,
                    { playing = null }, { preferWeb = true; native = null }, tv, allowDownloads = false,
                    onEnded = { _, position, duration -> reportProgress(activeEpisode, position, duration) })
            }
        }
        return
    }

    val dorama = selected
    fun backFromDetail() {
        selected = previousDetails.lastOrNull()
        previousDetails = previousDetails.dropLast(1)
    }
    BackHandler(enabled = dorama != null) { backFromDetail() }
    previousTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { previousTarget = null },
            title = { Text("Marcar anteriores como vistos") },
            text = { Text("Se marcarán los capítulos publicados anteriores a T${target.season} · E${target.number}.") },
            dismissButton = { TextButton(onClick = { previousTarget = null }) { Text("Cancelar") } },
            confirmButton = {
                TextButton(onClick = {
                    val prior = episodes.orEmpty().takeWhile { it != target }.filter { it.url !in watched }
                    previousTarget = null
                    marking = true
                    scope.launch {
                        try {
                            val published = coroutineScope {
                                prior.map { earlier -> async {
                                    earlier.takeIf { available(it).audio.isNotEmpty() }
                                } }.awaitAll().filterNotNull()
                            }
                            repository.markDoramaPrevious(published)
                            android.widget.Toast.makeText(context, "${published.size} episodios marcados",
                                android.widget.Toast.LENGTH_SHORT).show()
                        } finally {
                            marking = false
                        }
                    }
                }) { Text("Marcar") }
            }
        )
    }
    Column(Modifier.fillMaxSize()) {
        if (dorama != null) {
            val info = details?.takeIf { it.show.url == dorama.url }
            val display = info?.show ?: dorama
            TextButton(onClick = ::backFromDetail) { Text("Volver") }
            Text(display.title, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = {
                scope.launch { repository.setDoramaFavorite(display, dorama.url !in favorites) }
            }) { Text(if (dorama.url in favorites) "Quitar de Mi lista" else "Añadir a Mi lista") }
            TabRow(selectedTabIndex = detailTab.ordinal) {
                DetailTab.entries.filter { !dorama.movie || it != DetailTab.Similar }.forEach { option ->
                    Tab(selected = detailTab == option, onClick = { detailTab = option },
                        modifier = if (tv) Modifier.tvRemoteFocus() else Modifier, text = { Text(if (dorama.movie && option == DetailTab.Episodes) "Película" else option.label) })
                }
            }
            if (detailTab != DetailTab.Episodes) {
                when {
                    detailError -> TextButton(onClick = { detailRetry++ }) { Text("Reintentar ficha") }
                    info == null -> CircularProgressIndicator(Modifier.padding(16.dp))
                    detailTab == DetailTab.Details -> DoramaInfo(info)
                    else -> DoramaSimilar(info, tv) { related ->
                        previousDetails = previousDetails + display
                        selected = related
                    }
                }
                return@Column
            }
            val list = episodes
            val resume = list.orEmpty().firstOrNull { it.url == history.firstOrNull { row ->
                row.itemKey !in watched && row.itemKey in progress && DoramasCatalog.episode(row.itemKey)?.slug == dorama.slug
            }?.itemKey }
            val next by produceState<DoramaEpisode?>(null, list, watched, resume) {
                value = resume ?: list.orEmpty().asSequence().filter { it.url !in watched }
                    .firstOrNull { available(it).audio.isNotEmpty() }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                next?.let { episode ->
                    Button(onClick = { play(episode, display.title) }, modifier = Modifier.padding(start = 12.dp)) {
                        Text("Continuar · ${episode.label}")
                    }
                }
                FilterChip(selected = hideWatched, onClick = { hideWatched = !hideWatched }, modifier = Modifier.tvRemoteFocus(), label = { Text("Ocultar vistos") }, leadingIcon = if (hideWatched) ({ Text("✓") }) else null)
            }
            if (marking) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                detailError -> TextButton(onClick = { detailRetry++ }) { Text("Reintentar episodios") }
                list == null -> CircularProgressIndicator(Modifier.padding(16.dp))
                list.isEmpty() -> Text("No hay episodios disponibles.", Modifier.padding(16.dp))
                else -> LazyColumn {
                    if (info != null && info.synopsis.isNotBlank()) item {
                        Text(info.synopsis, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), maxLines = 3,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    list.filterNot { hideWatched && it.url in watched }.groupBy { it.season }.forEach { (season, seasonEpisodes) ->
                        if (!dorama.movie) item { Text("Temporada $season", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium) }
                        items(seasonEpisodes, key = { it.url }) { episode ->
                            val position = progress[episode.url]?.json()?.optLong("positionMs") ?: 0
                            val availability = episodeAvailability(episode)
                            ListItem(
                                headlineContent = { Text(if (episode.movie) "Ver película" else "Episodio ${episode.number}") },
                                supportingContent = {
                                    Column {
                                        Text(availability.label(), color = if (availability?.upcoming == true)
                                            MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (position > 0) Text("Continuar desde ${clock(position)}")
                                    }
                                },
                                trailingContent = {
                                    var actions by remember { mutableStateOf(false) }
                                    Box {
                                        TextButton(onClick = { actions = true }, enabled = availability.canPlay()) {
                                            Text(if (episode.url in watched) "Visto · ⋮" else "⋮")
                                        }
                                        DropdownMenu(expanded = actions, onDismissRequest = { actions = false }) {
                                            DropdownMenuItem(text = { Text(if (episode.url in watched) "Marcar como no visto" else "Marcar como visto") },
                                                onClick = {
                                                    actions = false
                                                    scope.launch { repository.markDoramaWatched(episode, episode.url !in watched) }
                                                })
                                            if (episode != list.first()) DropdownMenuItem(
                                                text = { Text("Marcar anteriores como vistos") }, enabled = !marking,
                                                onClick = { actions = false; previousTarget = episode })
                                        }
                                    }
                                },
                                modifier = Modifier.clickable(enabled = availability.canPlay()) { play(episode, display.title) }
                            )
                        }
                    }
                }
            }
        } else {
            if (browsing || tab == LibraryTab.Favorites)
                Row(Modifier.tvRemoteFocus().toggleable(hideCaughtUp, role = Role.Switch, onValueChange = { enabled -> scope.launch { repository.setDoramaHideCaughtUp(enabled) } }).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Ocultar al día")
                    Switch(checked = hideCaughtUp, onCheckedChange = null)
                }
            if (browsing) {
                if (showFilters) DoramaFilterDialog(filters, movies, tv, onDismiss = { showFilters = false }) {
                    filters = it
                    showFilters = false
                }
                if (tv) {
                    var editing by remember { mutableStateOf(false) }
                    TextButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth().focusProperties {
                        down = filterFocus
                        if (switchProfile != null) up = switchProfile
                    }.tvRemoteFocus()) { Text(query.ifBlank { "Buscar o pegar enlace a una ficha" }) }
                    if (editing) AlertDialog(onDismissRequest = { editing = false },
                        title = { Text("Buscar en el catálogo") },
                        text = { OutlinedTextField(query, { query = it }, singleLine = true) },
                        confirmButton = { TextButton(onClick = { editing = false }) { Text("Buscar") } })
                } else OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(12.dp),
                    label = { Text("Buscar o pegar enlace a una ficha") }, singleLine = true)
                TextButton(onClick = { showFilters = true },
                    modifier = if (tv) Modifier.fillMaxWidth().focusRequester(filterFocus).tvRemoteFocus() else Modifier) {
                    Text(if (filters.isEmpty()) "Filtros" else "Filtros (${filters.size})")
                }
                if (linkedSlug != null) TextButton(onClick = {
                    selected = catalog.find { it.slug == linkedSlug }
                        ?: Dorama(linkedSlug, linkedSlug.replace('-', ' ').replaceFirstChar { it.uppercase() }, movie = movies)
                }) { Text("Abrir ficha") }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (tab == LibraryTab.Recent) {
                    if (recentError) item { TextButton(onClick = { recentRetry++ }) { Text("Reintentar últimos episodios") } }
                    else if (recent == null) item { CircularProgressIndicator(Modifier.padding(16.dp)) }
                    else if (recent.orEmpty().isEmpty()) item { Text("No hay episodios recientes.", Modifier.padding(16.dp)) }
                    val days = recent.orEmpty().map { it.date }.distinct()
                    val day = days.firstOrNull { it?.toString().orEmpty() == selectedDay } ?: if (selectedDay == "" && null in days) null else days.firstOrNull()
                    if (days.isNotEmpty()) item {
                        androidx.compose.foundation.lazy.LazyRow {
                            items(days) { date ->
                                FilterChip(selected = date == day, onClick = { selectedDay = date?.toString().orEmpty() },
                                    modifier = Modifier.tvRemoteFocus(), label = { Text(date?.format(dayFormat) ?: "Sin fecha") })
                            }
                        }
                    }
                    items(recent.orEmpty().filter { it.date == day }, key = { it.episode.url }) { publication ->
                        val episode = publication.episode
                        val availability = episodeAvailability(episode)
                        ListItem(
                            headlineContent = { Text(publication.title) },
                            supportingContent = { Text("${episode.label} · ${availability.label()}") },
                            leadingContent = if (publication.poster.isNotEmpty()) ({
                                AsyncImage(publication.poster, null, Modifier.size(58.dp, 44.dp), contentScale = ContentScale.Crop)
                            }) else null,
                            modifier = Modifier.clickable(enabled = availability.canPlay()) { play(episode, publication.title) }
                        )
                    }
                } else if (tab == LibraryTab.History) {
                    if (history.isEmpty()) item { Text("Aún no has abierto episodios.", Modifier.padding(16.dp)) }
                    items(history, key = { it.itemKey }) { row ->
                        val episode = DoramasCatalog.episode(row.itemKey) ?: return@items
                        val title = row.json()?.optString("title").orEmpty().ifBlank { episode.slug }
                        val position = progress[row.itemKey]?.json()?.optLong("positionMs") ?: 0
                        val availability = episodeAvailability(episode)
                        ListItem(
                            headlineContent = { Text(title) },
                            supportingContent = {
                                Column {
                                    Text("${episode.label} · ${clock(position)}")
                                    Text(availability.label())
                                }
                            },
                            modifier = Modifier.clickable(enabled = availability.canPlay()) { play(episode, title) }
                        )
                    }
                } else {
                    val matching = searchResult?.takeIf { it.first == searchKey }?.second
                    val displayed = when {
                        tab == LibraryTab.Favorites -> favorites.values.sortedBy { it.title }
                        remoteSearch -> matching ?: emptyList()
                        linkedSlug != null -> emptyList()
                        else -> catalog
                    }
                    if (remoteSearch && searchError) {
                        item { TextButton(onClick = { searchRetry++ }) { Text("Reintentar búsqueda") } }
                    } else if (remoteSearch && matching == null) {
                        item { CircularProgressIndicator(Modifier.padding(16.dp)) }
                    } else if (displayed.isEmpty() && !loading && error == null && linkedSlug == null) {
                        item {
                            Text(if (tab == LibraryTab.Favorites) "Tu lista está vacía."
                                else if (filters.isNotEmpty()) "No hay resultados con estos filtros."
                                else "No hay resultados.", Modifier.padding(16.dp))
                            if (browsing && filters.isNotEmpty()) {
                                TextButton(onClick = { filters = emptyMap() },
                                    modifier = if (tv) Modifier.tvRemoteFocus() else Modifier) { Text("Quitar filtros") }
                            }
                        }
                    }
                    items(displayed, key = { it.url }) { show ->
                        val caughtUp by produceState(false, show.url, hideCaughtUp, watched) {
                            value = if (!hideCaughtUp) false else try {
                                val info = DoramasCatalog.details(show)
                                info.unpublished || (info.episodes.isNotEmpty() && info.episodes.all { episode ->
                                        if (episode.url in watched) true else {
                                            val status = available(episode)
                                            status.upcoming || (status.checked && status.audio.isEmpty())
                                        }
                                    })
                            } catch (failure: Exception) {
                                if (failure is CancellationException) throw failure
                                false
                            }
                        }
                        if (hideCaughtUp && caughtUp) return@items
                        ListItem(
                            headlineContent = { Text(show.title) },
                            supportingContent = { Text(if (show.movie) "Película" else "Dorama") },
                            leadingContent = if (show.poster.isNotBlank()) ({
                                AsyncImage(show.poster, null, Modifier.size(44.dp, 62.dp), contentScale = ContentScale.Crop)
                            }) else null,
                            modifier = Modifier.clickable { selected = show }
                        )
                    }
                    if (browsing && searchTerm.isEmpty()) item {
                        if (loading) Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        } else if (hasMore) TextButton(onClick = ::nextPage) {
                            Text(if (error == null) "Cargar más" else "Reintentar catálogo")
                        }
                        error?.let { Text(it, Modifier.padding(horizontal = 16.dp)) }
                    }
                }
            }
            NavigationBar {
                LibraryTab.entries.forEach { option ->
                    val icon = when (option) {
                        LibraryTab.Recent -> "◉"
                        LibraryTab.Catalog -> "▦"
                        LibraryTab.Favorites -> "★"
                        LibraryTab.History -> "◷"
                        LibraryTab.Movies -> "▸"
                    }
                    val focus = if (tv) Modifier.tvRemoteFocus() else Modifier
                    NavigationBarItem(selected = tab == option, onClick = { tab = option },
                        modifier = if (tv && option == tab) focus.focusRequester(navigationFocus).focusProperties { if (browsing) up = filterFocus } else focus,
                        icon = { Text(icon) }, label = { Text(option.label) })
                }
            }
            LaunchedEffect(Unit) { if (tv) navigationFocus.requestFocus() }
        }
    }
}

private fun ProfileEntry.json(): JSONObject? = runCatching { JSONObject(value) }.getOrNull()

@Composable
private fun episodeAvailability(episode: DoramaEpisode): DoramaAvailability? {
    val result by produceState<DoramaAvailability?>(null, episode) {
        value = available(episode)
    }
    return result
}
private suspend fun available(episode: DoramaEpisode): DoramaAvailability = try {
    DoramasCatalog.availability(episode)
} catch (failure: Exception) {
    if (failure is CancellationException) throw failure
    DoramaAvailability()
}

private fun DoramaAvailability?.canPlay() =
    this != null && !upcoming && (!checked || audio.isNotEmpty())

private fun DoramaAvailability?.label(): String = when {
    this == null -> "Comprobando disponibilidad…"
    upcoming -> airDateMs?.let {
        "Próximamente · ${DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.forLanguageTag("es-ES")).format(Date(it))}"
    }
        ?: "Próximamente"
    audio.isNotEmpty() -> audio.joinToString("  |  ")
    checked -> "Sin fuentes publicadas"
    else -> "Disponibilidad sin confirmar"
}

private fun clock(ms: Long): String {
    val seconds = ms / 1_000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
