package cu.donghuahub.app.data

import cu.donghuahub.app.download.DownloadManager
import cu.donghuahub.app.source.Source
import cu.donghuahub.app.source.SourceRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject
import javax.inject.Singleton

/** Resultado de consultar varias fuentes: lo que se pudo cargar y los errores por fuente. */
data class Loaded<T>(val items: T, val errors: List<String>)

@Singleton
class Repository @Inject constructor(
    private val sources: SourceRegistry,
    private val serieDao: SerieDao,
    private val detailDao: DetailDao,
    private val episodeDao: EpisodeDao,
    private val downloadDao: DownloadDao,
    private val followDao: FollowDao,
    private val watchedDao: WatchedDao,
    private val downloads: DownloadManager,
) {
    // ---------- Catálogo ----------

    fun observeCatalog(): Flow<List<SerieEntity>> = serieDao.all()

    fun group(list: List<SerieEntity>): List<SerieGroup> =
        list.groupBy { it.norm }.map { (norm, entries) ->
            val best = entries.firstOrNull { it.cover != null } ?: entries.first()
            val status = entries.map { it.status }.firstOrNull { it != Status.UNKNOWN } ?: Status.UNKNOWN
            val type = if (entries.any { it.type == SerieType.PELICULA }) SerieType.PELICULA else SerieType.SERIE
            SerieGroup(norm, best.title, best.cover, status, entries, type)
        }.sortedBy { Norm.of(it.title) }

    /** Carga una página del catálogo en todas las fuentes activas (en paralelo) y la guarda en caché. */
    private val seenKeys = HashMap<CatalogKind, MutableSet<String>>()

    /** Olvida lo recorrido de una lista para volver a empezar (al refrescar). */
    fun resetCatalog(kind: CatalogKind) { seenKeys.remove(kind) }

    suspend fun loadCatalogPage(kind: CatalogKind, page: Int): Loaded<Int> = coroutineScope {
        val srcs = sources.enabled()
        val results = srcs.map { s -> async { s to runCatching { s.listPage(kind, page) } } }.map { it.await() }
        var added = 0
        val errors = mutableListOf<String>()
        for ((s, r) in results) {
            r.onSuccess { list ->
                val seen = seenKeys.getOrPut(kind) { HashSet() }
                val fresh = list.count { seen.add("${s.id}:${it.slug}") }
                if (list.isNotEmpty()) {
                    val status = when (kind) {
                        CatalogKind.EMISION -> Status.EMISION
                        CatalogKind.FINALIZADO -> Status.FINALIZADO
                        CatalogKind.PELICULA, CatalogKind.TODOS -> Status.UNKNOWN
                    }
                    val now = System.currentTimeMillis()
                    val movies = serieDao.movieKeys().toHashSet()
                    val ents = list.map {
                        val forced = if (kind == CatalogKind.PELICULA || "${s.id}:${it.slug}" in movies) SerieType.PELICULA else null
                        it.toEntity(s.id, status, now, forced)
                    }
                    // Las películas no pisan el estado ya conocido (emisión/finalizado).
                    if (kind == CatalogKind.TODOS || kind == CatalogKind.PELICULA) serieDao.insertIgnore(ents) else serieDao.upsert(ents)
                    if (kind == CatalogKind.PELICULA) serieDao.markMovies(ents.map { it.key })
                    added += fresh
                }
            }.onFailure { errors += "${s.name}: ${it.message ?: "error"}" }
        }
        Loaded(added, errors)
    }

    private fun ParsedSerie.toEntity(sourceId: String, status: String, now: Long, type: String? = null) = SerieEntity(
        key = "$sourceId:$slug", sourceId = sourceId, slug = slug, title = title,
        norm = Norm.of(title), cover = cover, url = url, status = status, updatedAt = now,
        type = type ?: SerieType.fromTitle(title),
    )

    // ---------- Buscador ----------

    /**
     * Busca en el catálogo guardado y, si la fuente tiene buscador propio, también en línea.
     * Si el catálogo local está casi vacío, primero recorre la lista completa de cada fuente.
     */
    suspend fun search(query: String): Loaded<List<SerieGroup>> = coroutineScope {
        val q = query.trim()
        if (q.length < 2) return@coroutineScope Loaded(emptyList(), emptyList())
        val errors = mutableListOf<String>()
        if (serieDao.count() < 40) errors += warmCatalog()

        val remote = sources.enabled().map { s -> async { s to runCatching { s.search(q) } } }.map { it.await() }
        val now = System.currentTimeMillis()
        for ((s, r) in remote) r.onSuccess { list ->
            if (list.isNotEmpty()) serieDao.insertIgnore(list.map { it.toEntity(s.id, Status.UNKNOWN, now) })
        }
        Loaded(group(serieDao.search(q, Norm.of(q).ifBlank { q })), errors)
    }

    /** Recorre las páginas de "todos" de cada fuente hasta que dejan de traer series nuevas. */
    private suspend fun warmCatalog(maxPages: Int = 40): List<String> = coroutineScope {
        sources.enabled().map { s ->
            async {
                var err: String? = null
                val seen = HashSet<String>()
                try {
                    for (p in 1..maxPages) {
                        val list = s.listPage(CatalogKind.TODOS, p)
                        val fresh = list.filter { seen.add(it.slug) }
                        if (fresh.isEmpty()) break
                        val now = System.currentTimeMillis()
                        serieDao.insertIgnore(fresh.map { it.toEntity(s.id, Status.UNKNOWN, now) })
                    }
                } catch (e: Exception) {
                    err = "${s.name}: ${e.message ?: "error"}"
                }
                err
            }
        }.mapNotNull { it.await() }
    }

    suspend fun catalogCount(): Int = serieDao.count()

    /** Asegura que la serie de un "último episodio" exista en caché y devuelve su clave de grupo. */
    suspend fun ensureSerie(l: LatestEpisode): String {
        val key = "${l.sourceId}:${l.slug}"
        serieDao.byKey(key)?.let { return it.norm }
        val src = sources.get(l.sourceId)
        val e = SerieEntity(
            key = key, sourceId = l.sourceId, slug = l.slug, title = l.serieTitle,
            norm = Norm.of(l.serieTitle), cover = l.cover,
            url = src?.serieUrl(l.slug) ?: "", status = Status.UNKNOWN, updatedAt = System.currentTimeMillis(),
        )
        serieDao.insertIgnore(listOf(e))
        return e.norm
    }

    suspend fun latest(): Loaded<List<LatestEpisode>> = coroutineScope {
        val res = sources.enabled().map { s -> async { s to runCatching { s.latest() } } }.map { it.await() }
        val errors = res.mapNotNull { (s, r) -> r.exceptionOrNull()?.let { "${s.name}: ${it.message ?: "error"}" } }
        val items = res.flatMap { (_, r) -> r.getOrDefault(emptyList()) }
            .distinctBy { Norm.of(it.serieTitle) + "#" + it.number }
            .sortedWith(compareByDescending<LatestEpisode> { it.dateMillis }.thenByDescending { it.number })
        Loaded(items, errors)
    }

    // ---------- Detalle ----------

    fun observeEntries(norm: String): Flow<List<SerieEntity>> = serieDao.byNormFlow(norm)
    fun observeDetails(norm: String): Flow<List<DetailEntity>> = detailDao.byNormFlow(norm)

    /** Consulta el detalle en todas las fuentes que tienen la serie y guarda capítulos fusionados. */
    suspend fun refreshDetail(norm: String): Loaded<Int> = coroutineScope {
        val entries = serieDao.byNorm(norm)
        val reg = sources.all().associateBy { it.id }
        val res = entries.mapNotNull { e -> reg[e.sourceId]?.let { s -> Triple(e, s, async { runCatching { s.detail(e.slug) } }) } }
            .map { (e, s, d) -> Triple(e, s, d.await()) }
        val errors = mutableListOf<String>()
        var count = 0
        for ((e, s, r) in res) {
            r.onSuccess { d ->
                val st = if (d.status != Status.UNKNOWN) d.status else e.status
                if (st != e.status || (d.cover != null && e.cover == null)) {
                    serieDao.upsert(listOf(e.copy(status = st, cover = e.cover ?: d.cover)))
                }
                detailDao.upsert(
                    DetailEntity(e.key, norm, d.synopsis, st, d.genres.joinToString(", "), d.cover, System.currentTimeMillis()),
                )
                episodeDao.upsert(d.episodes.map { EpisodeEntity(e.key, norm, s.id, it.number, it.url, it.dateMillis, it.limited) })
                count += d.episodes.size
            }.onFailure { errors += "${s.name}: ${it.message ?: "error"}" }
        }
        Loaded(count, errors)
    }

    /** Une los capítulos de todas las fuentes: un número → un URL por fuente. */
    fun observeEpisodes(norm: String): Flow<List<EpisodeUi>> =
        combine(
            episodeDao.byNormFlow(norm),
            downloadDao.observeForNorm(norm),
            watchedDao.observe(norm),
        ) { eps, dls, watched ->
            val dlByNum = dls.associateBy { it.number }
            val seen = watched.map { it.number }.toSet()
            eps.groupBy { it.number }.map { (n, list) ->
                EpisodeUi(
                    number = n,
                    urls = list.associate { it.sourceId to it.url },
                    dateMillis = list.maxOf { it.dateMillis },
                    limited = list.all { it.limited },
                    download = dlByNum[n],
                    watched = n in seen,
                )
            }.sortedByDescending { it.number }
        }

    suspend fun maxEpisode(norm: String): Int =
        episodeDao.byNorm(norm).filter { !it.limited }.maxOfOrNull { it.number } ?: 0

    // ---------- Descargas ----------

    /** Encola un capítulo. Devuelve false si ya estaba descargado o en cola. */
    suspend fun canAutoDownload(norm: String, number: Int): Boolean {
        val auto = sources.all().filter { !it.manual }.map { it.id }.toSet()
        return episodeDao.byNorm(norm).any { it.number == number && !it.limited && it.sourceId in auto }
    }

    /** Encola con resolución automática (solo fuentes que no son "manuales"). */
    suspend fun download(norm: String, number: Int): Boolean {
        val auto = sources.all().filter { !it.manual }.map { it.id }.toSet()
        val eps = episodeDao.byNorm(norm).filter { it.number == number && !it.limited && it.sourceId in auto }
        if (eps.isEmpty()) return false
        val entries = serieDao.byNorm(norm)
        val title = entries.firstOrNull()?.title ?: Norm.prettySlug(norm)
        val cover = entries.firstNotNullOfOrNull { it.cover }
        return downloads.enqueue(norm, title, cover, number, eps.associate { it.sourceId to it.url })
    }

    /** URLs de la página del capítulo en cada fuente: sourceId -> url. */
    suspend fun episodeUrls(norm: String, number: Int): Map<String, String> =
        episodeDao.byNorm(norm).filter { it.number == number && !it.limited }.associate { it.sourceId to it.url }

    /** Descarga con un enlace de media detectado manualmente (sniffer). */
    suspend fun downloadManual(norm: String, number: Int, mediaUrl: String, referer: String?): Boolean {
        val entries = serieDao.byNorm(norm)
        val title = entries.firstOrNull()?.title ?: Norm.prettySlug(norm)
        val cover = entries.firstNotNullOfOrNull { it.cover }
        val urls = LinkedHashMap<String, String>()
        urls["_media"] = mediaUrl
        if (referer != null) urls["_ref"] = referer
        urls.putAll(episodeUrls(norm, number))
        return downloads.enqueue(norm, title, cover, number, urls)
    }

    suspend fun downloadRange(norm: String, from: Int, to: Int): Int {
        var n = 0
        for (i in minOf(from, to)..maxOf(from, to)) if (download(norm, i)) n++
        return n
    }

    fun observeDownloads(): Flow<List<DownloadEntity>> = downloadDao.observeAll()
    fun observeDownload(id: String): Flow<DownloadEntity?> = downloadDao.observe(id)
    suspend fun savePosition(id: String, pos: Long) = downloadDao.setPosition(id, pos)

    suspend fun setWatched(norm: String, number: Int, watched: Boolean) {
        if (watched) watchedDao.mark(WatchedEntity(norm, number)) else watchedDao.unmark(norm, number)
    }

    // ---------- Siguiendo ----------

    fun observeFollows(): Flow<List<FollowEntity>> = followDao.all()
    fun observeFollow(norm: String): Flow<FollowEntity?> = followDao.observe(norm)
    suspend fun follows(): List<FollowEntity> = followDao.allOnce()
    suspend fun follow(norm: String): FollowEntity? = followDao.get(norm)

    /** Empieza a seguir una serie. Los capítulos que ya existen no disparan alertas. */
    suspend fun startFollowing(norm: String, defaults: Settings): FollowEntity {
        followDao.get(norm)?.let { return it }
        if (episodeDao.byNorm(norm).isEmpty()) refreshDetail(norm)
        val entries = serieDao.byNorm(norm)
        val f = FollowEntity(
            norm = norm,
            title = entries.firstOrNull()?.title ?: Norm.prettySlug(norm),
            cover = entries.firstNotNullOfOrNull { it.cover },
            hour = defaults.defaultHour,
            minute = defaults.defaultMinute,
            lastKnown = maxEpisode(norm),
        )
        followDao.upsert(f)
        return f
    }

    suspend fun saveFollow(f: FollowEntity) = followDao.upsert(f)
    suspend fun unfollow(norm: String) = followDao.delete(norm)

    /**
     * Revisa una serie seguida. Devuelve los números de capítulo nuevos (mayores que lastKnown).
     * Actualiza lastKnown y lastCheck.
     */
    suspend fun checkFollow(f: FollowEntity): Pair<List<Int>, List<String>> {
        val r = refreshDetail(f.norm)
        val nums = episodeDao.byNorm(f.norm).filter { !it.limited && it.number > f.lastKnown }
            .map { it.number }.distinct().sorted()
        val now = System.currentTimeMillis()
        followDao.setLastCheck(f.norm, now)
        if (nums.isNotEmpty()) followDao.setLastKnown(f.norm, nums.max())
        return nums to r.errors
    }

    // ---------- Exportar / importar "Siguiendo" ----------

    suspend fun exportFollows(): String {
        val arr = org.json.JSONArray()
        for (f in followDao.allOnce()) {
            arr.put(
                org.json.JSONObject()
                    .put("norm", f.norm).put("title", f.title).put("cover", f.cover ?: "")
                    .put("mode", f.mode).put("daysMask", f.daysMask).put("hour", f.hour).put("minute", f.minute)
                    .put("retryEveryMin", f.retryEveryMin).put("retryHours", f.retryHours)
                    .put("lastKnown", f.lastKnown).put("enabled", f.enabled),
            )
        }
        return org.json.JSONObject().put("app", "DonghuaHub").put("version", 1).put("follows", arr).toString(2)
    }

    /** Importa la lista. Devuelve cuántas series se añadieron o actualizaron. */
    suspend fun importFollows(json: String): Int {
        val arr = org.json.JSONObject(json).getJSONArray("follows")
        var n = 0
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val norm = o.optString("norm").ifBlank { Norm.of(o.optString("title")) }
            if (norm.isBlank()) continue
            followDao.upsert(
                FollowEntity(
                    norm = norm,
                    title = o.optString("title", norm),
                    cover = o.optString("cover").ifBlank { null },
                    mode = o.optString("mode", FollowMode.ALERT),
                    daysMask = o.optInt("daysMask", 0),
                    hour = o.optInt("hour", 10),
                    minute = o.optInt("minute", 0),
                    retryEveryMin = o.optInt("retryEveryMin", 30),
                    retryHours = o.optInt("retryHours", 6),
                    lastKnown = o.optInt("lastKnown", 0),
                    enabled = o.optBoolean("enabled", true),
                ),
            )
            n++
        }
        return n
    }

    suspend fun sourceList(): List<Source> = sources.all()
}
