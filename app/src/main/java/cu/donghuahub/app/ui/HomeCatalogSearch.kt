package cu.donghuahub.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import cu.donghuahub.app.data.FollowEntity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.distinctUntilChanged
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ======================= INICIO =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpen: (String) -> Unit, onSearch: () -> Unit, vm: HomeViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    val following by vm.following.collectAsState()
    var followOpen by rememberSaveable { mutableStateOf(true) }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Inicio") }, actions = { SearchAction(onSearch) }) },
    ) { pad ->
        PullToRefreshBox(isRefreshing = s.loading, onRefresh = vm::load, modifier = Modifier.padding(pad).fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Sección expandible con las series que sigues
                item("following") {
                    FollowingSection(following, followOpen, { followOpen = !followOpen }, onOpen)
                }
                item("title") {
                    Text("Nuevos episodios", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                }
                item("errors") { ErrorBanner(s.errors, onRetry = vm::load) }
                if (s.items.isEmpty() && !s.loading) {
                    item("empty") {
                        Text(
                            if (s.errors.isEmpty()) "No hay episodios para mostrar." else "No se pudo cargar. Desliza hacia abajo para reintentar.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(s.items, key = { it.sourceId + it.slug + it.number }) { l ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { vm.open(l) { norm -> onOpen(norm) } }
                            .padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AsyncImage(
                            model = l.cover, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(width = 56.dp, height = 78.dp).clip(RoundedCornerShape(8.dp)),
                        )
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(l.serieTitle, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Episodio ${l.number}",
                                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium,
                                )
                                if (l.limited) {
                                    Icon(Icons.Filled.Lock, "Limitado", Modifier.padding(start = 8.dp).size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(" Limitado", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            val src = if (l.sourceId == "seriesdonghua") "Series Donghua" else "Mundo Donghua"
                            val date = if (l.dateMillis > 0) " · " + SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(l.dateMillis)) else ""
                            Text(src + date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowingSection(
    following: List<FollowEntity>,
    open: Boolean,
    onToggle: () -> Unit,
    onOpen: (String) -> Unit,
) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Favorite, null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    "Siguiendo (${following.size})",
                    Modifier.weight(1f).padding(start = 10.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "Contraer" else "Expandir")
            }
            AnimatedVisibility(open) {
                if (following.isEmpty()) {
                    Text(
                        "Aún no sigues ninguna serie. Entra a una y activa \"Siguiendo\" para recibir alertas.",
                        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(following, key = { it.norm }) { f ->
                            Box(Modifier.width(110.dp)) {
                                SerieCard(f.title, f.cover, null, badge = "Ep ${f.lastKnown}") { onOpen(f.norm) }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ======================= SIGUIENDO =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowingScreen(onOpen: (String) -> Unit, onSearch: () -> Unit, vm: FollowingViewModel = hiltViewModel()) {
    val following by vm.following.collectAsState()
    Scaffold(topBar = { TopAppBar(title = { Text("Siguiendo") }, actions = { SearchAction(onSearch) }) }) { pad ->
        if (following.isEmpty()) {
            Box(Modifier.padding(pad)) {
                EmptyState("Aún no sigues ninguna serie.\nEntra a una serie y activa \"Siguiendo\" para recibir alertas.")
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(pad).fillMaxSize(),
            ) {
                items(following.size) { i ->
                    val f = following[i]
                    SerieCard(f.title, f.cover, null, badge = "Ep ${f.lastKnown}") { onOpen(f.norm) }
                }
            }
        }
    }
}

// ======================= CATÁLOGO =======================

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CatalogScreen(onOpen: (String) -> Unit, onSearch: () -> Unit, vm: CatalogViewModel = hiltViewModel()) {
    val filter by vm.filter.collectAsState()
    val ui by vm.ui.collectAsState()
    val groups by vm.groups.collectAsState()
    val srcFilter by vm.sourceFilter.collectAsState()
    val names by vm.sourceNames.collectAsState()
    val gridState = rememberLazyGridState()

    LaunchedEffect(Unit) { vm.loadMore() }

    // Paginación infinita: al acercarse al final pide la siguiente página.
    LaunchedEffect(gridState, filter) {
        snapshotFlow {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= gridState.layoutInfo.totalItemsCount - 6
        }.distinctUntilChanged().collect { nearEnd -> if (nearEnd) vm.loadMore() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Catálogo") },
                actions = {
                    IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Actualizar") }
                    SearchAction(onSearch)
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("Todas", "En emisión", "Finalizadas", "Películas").forEachIndexed { i, t ->
                    FilterChip(selected = filter == i, onClick = { vm.select(i) }, label = { Text(t) })
                }
            }
            if (names.size > 1) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(selected = srcFilter == null, onClick = { vm.sourceFilter.value = null }, label = { Text("Todas las fuentes") })
                    names.forEach { (id, n) ->
                        FilterChip(selected = srcFilter == id, onClick = { vm.sourceFilter.value = id }, label = { Text(n) })
                    }
                }
            }
            ErrorBanner(ui.errors, onRetry = vm::loadMore)

            if (groups.isEmpty() && !ui.loading) {
                EmptyState(if (ui.errors.isEmpty()) "No hay nada en esta lista." else "No se pudo cargar el catálogo.")
            }
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(110.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(groups, key = { _, g -> g.norm }) { _, g -> GroupCard(g) { onOpen(g.norm) } }
                if (ui.loading) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    }
                }
            }
        }
    }
}

// ======================= BUSCADOR =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(onOpen: (String) -> Unit, onBack: () -> Unit, vm: SearchViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Buscar") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(
                value = s.query,
                onValueChange = vm::onQuery,
                modifier = Modifier.fillMaxWidth().padding(12.dp).focusRequester(focus),
                placeholder = { Text("Ej.: Combat Continent 2") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (s.query.isNotEmpty()) IconButton(onClick = { vm.onQuery("") }) { Icon(Icons.Filled.Close, "Borrar") } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.submit() }),
            )
            ErrorBanner(s.errors)
            when {
                s.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Text("Buscando en ambas fuentes…", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
                s.results == null -> EmptyState("Escribe el nombre de un donghua y pulsa buscar.\nLa primera búsqueda puede tardar mientras se descarga el catálogo.")
                s.results!!.isEmpty() -> EmptyState("Sin resultados para \"${s.query}\".")
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(110.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(s.results!!.size) { i ->
                        val g = s.results!![i]
                        GroupCard(g) { onOpen(g.norm) }
                    }
                }
            }
        }
    }
}
