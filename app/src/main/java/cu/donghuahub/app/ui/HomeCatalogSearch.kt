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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
fun HomeScreen(onOpen: (String) -> Unit, vm: HomeViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    Scaffold(topBar = { TopAppBar(title = { Text("Nuevos episodios") }) }) { pad ->
        PullToRefreshBox(isRefreshing = s.loading, onRefresh = vm::load, modifier = Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                ErrorBanner(s.errors, onRetry = vm::load)
                if (s.items.isEmpty() && !s.loading) {
                    EmptyState(if (s.errors.isEmpty()) "No hay episodios para mostrar." else "No se pudo cargar. Desliza hacia abajo para reintentar.")
                }
                LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                Text(
                                    "Episodio ${l.number}" + if (l.limited) " · 🔒 Limitado" else "",
                                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium,
                                )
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
}

// ======================= CATÁLOGO =======================

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CatalogScreen(onOpen: (String) -> Unit, vm: CatalogViewModel = hiltViewModel()) {
    val tab by vm.tab.collectAsState()
    val ui by vm.currentUi.collectAsState()
    val groups by vm.groups.collectAsState()
    val following by vm.following.collectAsState()
    val srcFilter by vm.sourceFilter.collectAsState()
    val names by vm.sourceNames.collectAsState()
    val gridState = rememberLazyGridState()

    LaunchedEffect(Unit) { vm.select(tab) }

    // Paginación infinita: al acercarse al final pide la siguiente página.
    LaunchedEffect(gridState, tab) {
        snapshotFlow {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= gridState.layoutInfo.totalItemsCount - 6
        }.distinctUntilChanged().collect { nearEnd -> if (nearEnd && tab != 2) vm.loadMore() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Catálogo") },
                actions = { if (tab != 2) IconButton(onClick = vm::refresh) { Icon(Icons.Filled.Refresh, "Actualizar") } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            TabRow(selectedTabIndex = tab) {
                listOf("En emisión", "Finalizados", "Siguiendo").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { vm.select(i) }, text = { Text(t) })
                }
            }
            if (tab != 2 && names.size > 1) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = srcFilter == null, onClick = { vm.sourceFilter.value = null }, label = { Text("Todas") })
                    names.forEach { (id, n) ->
                        FilterChip(selected = srcFilter == id, onClick = { vm.sourceFilter.value = id }, label = { Text(n) })
                    }
                }
            }
            if (tab != 2) ErrorBanner(ui.errors, onRetry = vm::loadMore)

            if (tab == 2) {
                if (following.isEmpty()) EmptyState("Aún no sigues ninguna serie.\nEntra a una serie y activa \"Siguiendo\" para recibir alertas.")
                else LazyVerticalGrid(
                    columns = GridCells.Adaptive(110.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(following.size) { i ->
                        val f = following[i]
                        SerieCard(f.title, f.cover, null, badge = "Ep ${f.lastKnown}") { onOpen(f.norm) }
                    }
                }
            } else {
                if (groups.isEmpty() && !ui.loading) {
                    EmptyState(if (ui.errors.isEmpty()) "No hay series en esta lista." else "No se pudo cargar el catálogo.")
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
}

// ======================= BUSCADOR =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(onOpen: (String) -> Unit, vm: SearchViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    Scaffold(topBar = { TopAppBar(title = { Text("Buscar") }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(
                value = s.query,
                onValueChange = vm::onQuery,
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                placeholder = { Text("Ej.: Combat Continent 2") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) },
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
