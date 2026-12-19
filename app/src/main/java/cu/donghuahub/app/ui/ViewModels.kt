package cu.donghuahub.app.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cu.donghuahub.app.data.CatalogKind
import cu.donghuahub.app.data.DetailEntity
import cu.donghuahub.app.data.Dl
import cu.donghuahub.app.data.DownloadDao
import cu.donghuahub.app.data.DownloadEntity
import cu.donghuahub.app.data.EpisodeUi
import cu.donghuahub.app.data.FollowEntity
import cu.donghuahub.app.data.LatestEpisode
import cu.donghuahub.app.data.Prefs
import cu.donghuahub.app.data.Repository
import cu.donghuahub.app.data.SerieEntity
import cu.donghuahub.app.data.SerieGroup
import cu.donghuahub.app.data.Settings
import cu.donghuahub.app.data.Norm
import cu.donghuahub.app.data.SerieType
import cu.donghuahub.app.data.Status
import cu.donghuahub.app.download.DownloadManager
import cu.donghuahub.app.resolver.MediaInfo
import cu.donghuahub.app.resolver.MediaProbe
import kotlinx.coroutines.sync.withPermit
import cu.donghuahub.app.source.AdBlock
import cu.donghuahub.app.source.SourceInfo
import cu.donghuahub.app.source.SourceRegistry
import cu.donghuahub.app.work.Scheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// ======================= INICIO =======================

data class HomeState(
    val loading: Boolean = false,
    val items: List<LatestEpisode> = emptyList(),
    val errors: List<String> = emptyList(),
)

@HiltViewModel
class HomeViewModel @Inject constructor(private val repo: Repository) : ViewModel() {
    private val _state = MutableStateFlow(HomeState())
    val state = _state.asStateFlow()

    /** Series que sigue el usuario (aparecen primero, en una sección expandible). */
    val following: StateFlow<List<FollowEntity>> =
        repo.observeFollows().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    init { load() }

    fun load() {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, errors = emptyList()) }
        viewModelScope.launch {
            val r = repo.latest()
            _state.value = HomeState(false, r.items, r.errors)
        }
    }

    /** Devuelve la clave de la serie para abrir su detalle. */
    fun open(l: LatestEpisode, onReady: (String) -> Unit) {
        viewModelScope.launch { onReady(repo.ensureSerie(l)) }
    }
}

// ======================= SIGUIENDO =======================

@HiltViewModel
class FollowingViewModel @Inject constructor(repo: Repository) : ViewModel() {
    val following: StateFlow<List<FollowEntity>> =
        repo.observeFollows().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
}

// ======================= CATÁLOGO =======================

data class CatalogUi(
    val loading: Boolean = false,
    val ended: Boolean = false,
    val errors: List<String> = emptyList(),
)

object CatalogFilter {
    const val ALL = 0
    const val EMISION = 1
    const val FINALIZADO = 2
    const val PELICULA = 3
}

@HiltViewModel
class CatalogViewModel @Inject constructor(
    private val repo: Repository,
    private val sources: SourceRegistry,
) : ViewModel() {

    val filter = MutableStateFlow(CatalogFilter.ALL)
    val sourceFilter = MutableStateFlow<String?>(null)

    val sourceNames: StateFlow<List<Pair<String, String>>> =
        MutableStateFlow(emptyList<Pair<String, String>>()).also { flow ->
            viewModelScope.launch { flow.value = sources.infos().map { it.id to it.name } }
        }

    private val pages = mutableMapOf<CatalogKind, Int>()
    private val ended = mutableSetOf<CatalogKind>()
    private val _ui = MutableStateFlow(CatalogUi())
    val ui: StateFlow<CatalogUi> = _ui.asStateFlow()

    /** En "Todas" se cargan por fases: primero en emisión, luego finalizadas, luego películas. */
    private fun kindsFor(f: Int): List<CatalogKind> = when (f) {
        CatalogFilter.EMISION -> listOf(CatalogKind.EMISION)
        CatalogFilter.FINALIZADO -> listOf(CatalogKind.FINALIZADO)
        CatalogFilter.PELICULA -> listOf(CatalogKind.PELICULA)
        else -> listOf(CatalogKind.EMISION, CatalogKind.FINALIZADO, CatalogKind.PELICULA)
    }

    val groups: StateFlow<List<SerieGroup>> =
        combine(repo.observeCatalog(), filter, sourceFilter) { all, f, src ->
            val list = repo.group(all.filter { src == null || it.sourceId == src })
            fun rank(g: SerieGroup) = when {
                g.type == SerieType.PELICULA -> 2
                g.status == Status.EMISION -> 0
                g.status == Status.FINALIZADO -> 1
                else -> 3
            }
            when (f) {
                CatalogFilter.EMISION -> list.filter { rank(it) == 0 }
                CatalogFilter.FINALIZADO -> list.filter { rank(it) == 1 }
                CatalogFilter.PELICULA -> list.filter { rank(it) == 2 }
                else -> list.sortedWith(compareBy<SerieGroup> { rank(it) }.thenBy { Norm.of(it.title) })
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    fun select(f: Int) {
        filter.value = f
        loadMore()
    }

    fun loadMore() {
        val kinds = kindsFor(filter.value)
        val kind = kinds.firstOrNull { it !in ended } ?: return
        if (_ui.value.loading) return
        _ui.update { it.copy(loading = true, errors = emptyList()) }
        viewModelScope.launch {
            val next = (pages[kind] ?: 0) + 1
            val r = repo.loadCatalogPage(kind, next)
            if (r.items == 0 && r.errors.isNotEmpty()) {
                // Error de red/fuente: no avanzamos de página para poder reintentar.
                _ui.value = CatalogUi(loading = false, ended = false, errors = r.errors)
                return@launch
            }
            pages[kind] = next
            if (r.items == 0) ended += kind
            _ui.value = CatalogUi(loading = false, ended = kinds.all { it in ended }, errors = r.errors)
        }
    }

    fun refresh() {
        for (k in kindsFor(filter.value)) {
            pages[k] = 0
            ended -= k
            repo.resetCatalog(k)
        }
        _ui.value = CatalogUi()
        loadMore()
    }
}

// ======================= BUSCADOR =======================

data class SearchState(
    val query: String = "",
    val loading: Boolean = false,
    val results: List<SerieGroup>? = null,
    val errors: List<String> = emptyList(),
)

@HiltViewModel
class SearchViewModel @Inject constructor(private val repo: Repository) : ViewModel() {
    private val _state = MutableStateFlow(SearchState())
    val state = _state.asStateFlow()
    private var job: Job? = null

    fun onQuery(q: String) {
        _state.update { it.copy(query = q) }
    }

    fun submit() {
        val q = _state.value.query
        job?.cancel()
        _state.update { it.copy(loading = true, errors = emptyList()) }
        job = viewModelScope.launch {
            val r = repo.search(q)
            _state.update { it.copy(loading = false, results = r.items, errors = r.errors) }
        }
    }
}

// ======================= DETALLE =======================

data class DetailUi(
    val loading: Boolean = true,
    val errors: List<String> = emptyList(),
    val message: String? = null,
)

@HiltViewModel
class DetailViewModel @Inject constructor(
    private val handle: SavedStateHandle,
    private val repo: Repository,
    private val prefs: Prefs,
    private val scheduler: Scheduler,
) : ViewModel() {
    val norm: String = handle["norm"] ?: ""

    private val _ui = MutableStateFlow(DetailUi())
    val ui = _ui.asStateFlow()
    /** false = Más recientes primero (predeterminado); true = Más antiguos primero. */
    val ascending = MutableStateFlow(false)

    val entries: StateFlow<List<SerieEntity>> =
        repo.observeEntries(norm).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val details: StateFlow<List<DetailEntity>> =
        repo.observeDetails(norm).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val episodes: StateFlow<List<EpisodeUi>> =
        combine(repo.observeEpisodes(norm), ascending) { list, asc ->
            if (asc) list.sortedBy { it.number } else list.sortedByDescending { it.number }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val follow: StateFlow<FollowEntity?> =
        repo.observeFollow(norm).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init { refresh() }

    fun refresh() {
        _ui.update { it.copy(loading = true, errors = emptyList()) }
        viewModelScope.launch {
            val r = repo.refreshDetail(norm)
            _ui.update { it.copy(loading = false, errors = r.errors) }
        }
    }

    /** Capítulo al que llevar al usuario (viene de la notificación), o -1. */
    val focusEpisode: Int = handle.get<Int>("ep") ?: -1

    fun setAscending(v: Boolean) { ascending.value = v }

    fun download(n: Int, onManual: () -> Unit) = viewModelScope.launch {
        if (!repo.canAutoDownload(norm, n)) { onManual(); return@launch }
        val ok = repo.download(norm, n)
        _ui.update { it.copy(message = if (ok) "Episodio $n en cola" else "Episodio $n ya está en la lista de descargas") }
    }

    fun downloadRange(from: Int, to: Int) = viewModelScope.launch {
        val n = repo.downloadRange(norm, from, to)
        _ui.update { it.copy(message = if (n > 0) "$n episodios en cola" else "No hay episodios nuevos que descargar en ese rango") }
    }

    fun setWatched(n: Int, w: Boolean) = viewModelScope.launch { repo.setWatched(norm, n, w) }

    fun toggleFollow(on: Boolean) = viewModelScope.launch {
        if (on) {
            val f = repo.startFollowing(norm, prefs.current())
            scheduler.schedule(f)
            scheduler.ensurePeriodic()
        } else {
            repo.unfollow(norm)
            scheduler.cancel(norm)
        }
    }

    fun saveFollow(f: FollowEntity) = viewModelScope.launch {
        repo.saveFollow(f)
        scheduler.schedule(f)
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }
}

// ======================= DESCARGAS =======================

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val repo: Repository,
    private val manager: DownloadManager,
) : ViewModel() {
    val items: StateFlow<List<DownloadEntity>> =
        repo.observeDownloads().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val usedBytes: StateFlow<Long> = items.map { l -> l.filter { it.status == Dl.DONE }.sumOf { it.bytesTotal } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    fun pause(id: String) = viewModelScope.launch { manager.pause(id) }
    fun resume(id: String) = viewModelScope.launch { manager.resume(id) }
    fun retry(id: String) = viewModelScope.launch { manager.retry(id) }
    fun cancel(id: String) = viewModelScope.launch { manager.cancel(id) }
    fun deleteFile(id: String) = viewModelScope.launch { manager.deleteFile(id) }
}

// ======================= REPRODUCTOR =======================

@HiltViewModel
class PlayerViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val dao: DownloadDao,
    private val repo: Repository,
) : ViewModel() {
    private val _current = MutableStateFlow<DownloadEntity?>(null)
    val current = _current.asStateFlow()
    private var queue: List<DownloadEntity> = emptyList()

    init {
        val id: String = handle["id"] ?: ""
        viewModelScope.launch {
            val e = dao.get(id)
            _current.value = e
            if (e != null) queue = dao.doneForNorm(e.norm)
        }
    }

    fun hasNext(): Boolean {
        val c = _current.value ?: return false
        return queue.any { it.number > c.number }
    }

    /** Marca como visto y pasa al siguiente capítulo descargado, si lo hay. */
    fun next(): Boolean {
        val c = _current.value ?: return false
        val n = queue.filter { it.number > c.number }.minByOrNull { it.number } ?: return false
        viewModelScope.launch { repo.setWatched(c.norm, c.number, true) }
        _current.value = n
        return true
    }

    fun savePosition(pos: Long) {
        val c = _current.value ?: return
        viewModelScope.launch { dao.setPosition(c.id, pos) }
    }

    fun markWatched() {
        val c = _current.value ?: return
        viewModelScope.launch { repo.setWatched(c.norm, c.number, true) }
    }
}

// ======================= AJUSTES =======================

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val prefs: Prefs,
    private val registry: SourceRegistry,
    private val repo: Repository,
    private val scheduler: Scheduler,
    private val adBlock: AdBlock,
) : ViewModel() {
    val settings: StateFlow<Settings> =
        prefs.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    private val _sources = MutableStateFlow<List<SourceInfo>>(emptyList())
    val sources = _sources.asStateFlow()

    private val _msg = MutableStateFlow<String?>(null)
    val message = _msg.asStateFlow()

    init { loadSources() }

    private fun loadSources() = viewModelScope.launch { _sources.value = registry.infos() }

    fun setWifiOnly(v: Boolean) = viewModelScope.launch {
        prefs.setWifiOnly(v)
        scheduler.ensurePeriodic()
    }

    fun setQuality(q: Int) = viewModelScope.launch { prefs.setQuality(q) }
    fun setTheme(t: String) = viewModelScope.launch { prefs.setTheme(t) }
    fun setDynamicColor(v: Boolean) = viewModelScope.launch { prefs.setDynamicColor(v) }
    fun setSeriesFolders(v: Boolean) = viewModelScope.launch { prefs.setSeriesFolders(v) }

    fun setDownloadTree(uri: android.net.Uri?) = viewModelScope.launch {
        if (uri == null) {
            prefs.setDownloadTree("")
            _msg.value = "Carpeta restablecida: Download/DonghuaHub"
        } else {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            prefs.setDownloadTree(uri.toString())
            _msg.value = "Carpeta de descarga guardada"
        }
    }

    fun setNotifyNew(v: Boolean) = viewModelScope.launch {
        prefs.setNotifyNew(v)
        scheduler.rescheduleAll()
        if (v) scheduler.ensurePeriodic()
    }

    fun templateFor(name: String, url: String) = registry.template(name, url)

    fun addSource(json: String) = viewModelScope.launch {
        val err = registry.addCustom(json)
        loadSources()
        _msg.value = err?.let { "Fuente inválida: $it" } ?: "Fuente añadida"
    }

    fun removeSource(id: String) = viewModelScope.launch {
        registry.removeCustom(id)
        loadSources()
        _msg.value = "Fuente eliminada"
    }

    fun setParallel(n: Int) = viewModelScope.launch { prefs.setMaxParallel(n) }
    fun setDefaultTime(h: Int, m: Int) = viewModelScope.launch { prefs.setDefaultTime(h, m) }

    fun setBlocked(text: String) = viewModelScope.launch {
        prefs.setExtraBlocked(text)
        adBlock.reload()
        _msg.value = "Lista de bloqueo guardada"
    }

    fun setSourceEnabled(id: String, on: Boolean) = viewModelScope.launch {
        prefs.setSourceEnabled(id, on)
        loadSources()
    }

    fun saveSourceConfig(id: String, json: String) = viewModelScope.launch {
        val err = registry.validate(json)
        if (err != null) {
            _msg.value = "Configuración inválida: $err"
        } else {
            prefs.setSourceConfig(id, json)
            loadSources()
            _msg.value = "Fuente guardada"
        }
    }

    fun resetSource(id: String) = viewModelScope.launch {
        prefs.setSourceConfig(id, null)
        loadSources()
        _msg.value = "Configuración restaurada"
    }

    fun defaultJson(id: String) = registry.defaultJson(id)

    fun export(uri: Uri) = viewModelScope.launch {
        try {
            val json = repo.exportFollows()
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray()) }
            _msg.value = "Lista exportada"
        } catch (e: Exception) {
            _msg.value = "No se pudo exportar: ${e.message}"
        }
    }

    fun import(uri: Uri) = viewModelScope.launch {
        try {
            val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            val n = repo.importFollows(text)
            repo.follows().forEach { scheduler.schedule(it) }
            _msg.value = "Se importaron $n series"
        } catch (e: Exception) {
            _msg.value = "Archivo no válido: ${e.message}"
        }
    }

    fun consumeMessage() { _msg.value = null }
}


// ======================= DETECTAR MANUALMENTE (estilo 1DM) =======================

data class SnifferUi(
    val sources: List<Pair<String, String>> = emptyList(), // sourceId -> url del capítulo
    val selected: Int = 0,
    val media: List<MediaInfo> = emptyList(),
    val detected: Int = 0,    // enlaces vistos por la red
    val pending: Int = 0,     // enlaces que aún se están analizando
    val message: String? = null,
)

@HiltViewModel
class SnifferViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: Repository,
    private val probe: MediaProbe,
    val adBlock: AdBlock,
) : ViewModel() {
    val norm: String = handle["norm"] ?: ""
    val number: Int = handle.get<String>("number")?.toIntOrNull() ?: handle.get<Int>("number") ?: 0

    private val _ui = MutableStateFlow(SnifferUi())
    val ui = _ui.asStateFlow()
    private val seen = HashSet<String>()
    private val gate = kotlinx.coroutines.sync.Semaphore(3)

    init {
        viewModelScope.launch {
            adBlock.reload()
            val urls = repo.episodeUrls(norm, number)
            _ui.update { it.copy(sources = urls.toList()) }
        }
    }

    fun select(i: Int) {
        seen.clear()
        _ui.update { it.copy(selected = i, media = emptyList(), detected = 0, pending = 0) }
    }

    /** Llamado (desde cualquier hilo) por cada petición .m3u8/.mp4 que ve el WebView. */
    fun onMedia(url: String, referer: String?) {
        if (url.contains(".mpd", true)) return
        if (!synchronized(seen) { seen.add(url) }) return
        _ui.update { it.copy(detected = it.detected + 1, pending = it.pending + 1) }
        viewModelScope.launch {
            val infos = gate.withPermit { probe.probe(url, referer) }
            _ui.update { st ->
                val keys = st.media.map { it.dedupeKey }.toHashSet()
                val add = infos.filter { keys.add(it.dedupeKey) }
                st.copy(
                    media = (st.media + add).sortedWith(
                        compareByDescending<MediaInfo> { it.p ?: 0 }.thenByDescending { it.sizeBytes ?: 0L },
                    ),
                    pending = (st.pending - 1).coerceAtLeast(0),
                )
            }
        }
    }

    fun download(url: String, referer: String?) = viewModelScope.launch {
        val ok = repo.downloadManual(norm, number, url, referer)
        _ui.update { it.copy(message = if (ok) "Descarga en cola" else "Ya está descargándose o descargado") }
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }
}
