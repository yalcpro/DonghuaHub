package cu.donghuahub.app.source

import cu.donghuahub.app.data.CatalogKind
import cu.donghuahub.app.data.LatestEpisode
import cu.donghuahub.app.data.Norm
import cu.donghuahub.app.data.ParsedDetail
import cu.donghuahub.app.data.ParsedEpisode
import cu.donghuahub.app.data.ParsedSerie
import cu.donghuahub.app.data.Status
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

/** Configuración editable de una fuente (assets/sources.json, sobreescribible en Ajustes). */
data class SourceConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val lists: Map<String, String>,
    val latest: String,
    val pageParam: String,
    val seriesHref: String,
    val episodeHref: String,
    val episodeSlugGroup: Int,
    val episodeNumGroup: Int,
    val detailPath: String,
    val genreHref: String,
    val genreUrl: String,
    val searchUrl: String,
    val coverSelectors: List<String>,
    val excludeSlugs: List<String>,
    val manual: Boolean = false,
) {
    companion object {
        fun fromJson(o: JSONObject): SourceConfig {
            val lists = mutableMapOf<String, String>()
            o.optJSONObject("lists")?.let { l -> l.keys().forEach { k -> lists[k] = l.getString(k) } }
            fun strList(key: String): List<String> {
                val a = o.optJSONArray(key) ?: return emptyList()
                return (0 until a.length()).map { a.getString(it) }
            }
            return SourceConfig(
                id = o.getString("id"),
                name = o.optString("name", o.getString("id")),
                baseUrl = o.getString("baseUrl").trimEnd('/'),
                lists = lists,
                latest = o.optString("latest", "/"),
                pageParam = o.optString("pageParam", "page"),
                seriesHref = o.getString("seriesHref"),
                episodeHref = o.getString("episodeHref"),
                episodeSlugGroup = o.optInt("episodeSlugGroup", 1),
                episodeNumGroup = o.optInt("episodeNumGroup", 2),
                detailPath = o.getString("detailPath"),
                genreHref = o.optString("genreHref", "^\$a"),
                genreUrl = o.optString("genreUrl", ""),
                searchUrl = o.optString("searchUrl", ""),
                coverSelectors = strList("coverSelectors"),
                excludeSlugs = strList("excludeSlugs"),
                manual = o.optBoolean("manual", false),
            )
        }
    }
}

interface Source {
    val id: String
    val name: String
    val baseUrl: String
    /** true = el video de esta fuente se obtiene a mano con "Detectar video". */
    val manual: Boolean
    fun serieUrl(slug: String): String
    suspend fun listPage(kind: CatalogKind, page: Int): List<ParsedSerie>
    suspend fun genrePage(genre: String, page: Int): List<ParsedSerie>
    suspend fun search(query: String): List<ParsedSerie>
    suspend fun latest(): List<LatestEpisode>
    suspend fun detail(slug: String): ParsedDetail
}

/** Lógica común: se apoya en patrones de enlaces (href) y no en clases CSS frágiles. */
abstract class BaseSource(protected val cfg: SourceConfig, protected val http: Http) : Source {
    override val id get() = cfg.id
    override val name get() = cfg.name
    override val baseUrl get() = cfg.baseUrl
    override val manual get() = cfg.manual

    private val seriesRe = Regex(cfg.seriesHref)
    private val episodeRe = Regex(cfg.episodeHref)
    private val genreRe = Regex(cfg.genreHref)
    private val siteHost = runCatching { URI(cfg.baseUrl).host.removePrefix("www.") }.getOrDefault("")
    private val dateRe = Regex("""(\d{2})-(\d{2})-(\d{4})""")

    // ---- utilidades ----
    protected fun pathOf(url: String): String? = try {
        val u = URI(url)
        if (u.host != null && u.host.removePrefix("www.") != siteHost) null else u.rawPath
    } catch (e: Exception) {
        null
    }

    protected fun imgUrl(img: Element): String? =
        listOf("data-src", "data-original", "data-lazy-src", "src")
            .map { img.absUrl(it) }
            .firstOrNull { it.isNotBlank() && !it.startsWith("data:") && !it.contains("bg_player") }

    protected fun parseDate(text: String): Long {
        val m = dateRe.find(text) ?: return 0L
        return try {
            SimpleDateFormat("dd-MM-yyyy", Locale.US).parse(m.value)?.time ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    protected fun cleanTitle(raw: String): String {
        var t = raw.trim()
        t = t.replace(Regex("^(Ver|Donghua)\\s+", RegexOption.IGNORE_CASE), "")
        t = t.replace(Regex("\\s+(Donghua\\s+)?Sub Espa[ñn]ol.*$", RegexOption.IGNORE_CASE), "")
        return t.trim()
    }

    private fun cleanEpisodeTitle(raw: String): String =
        cleanTitle(raw.replace(Regex("\\s*Episodio\\s+\\d+.*$", RegexOption.IGNORE_CASE), ""))

    private fun pickTitle(a: Element, img: Element?, slug: String, episode: Boolean): String {
        val cands = listOf(a.attr("title"), img?.attr("alt") ?: "")
        for (c in cands) {
            val t = if (episode) cleanEpisodeTitle(c) else cleanTitle(c)
            if (t.length in 2..80) return t
        }
        return Norm.prettySlug(slug)
    }

    override fun serieUrl(slug: String) = cfg.baseUrl + cfg.detailPath.replace("{slug}", slug)

    private fun pagedUrl(base: String, page: Int): String {
        if (page <= 1) return base
        val sep = if (base.contains('?')) "&" else "?"
        return "$base$sep${cfg.pageParam}=$page"
    }

    // ---- catálogo ----
    protected fun parseSeries(doc: Document): List<ParsedSerie> {
        val out = LinkedHashMap<String, ParsedSerie>()
        for (a in doc.select("a[href]")) {
            val img = a.selectFirst("img") ?: continue
            val path = pathOf(a.absUrl("href")) ?: continue
            if (episodeRe.matches(path)) continue
            val m = seriesRe.matchEntire(path) ?: continue
            val slug = m.groupValues[1]
            if (slug in cfg.excludeSlugs || slug.contains("-episodio-")) continue
            val cover = imgUrl(img)
            val prev = out[slug]
            if (prev == null || (prev.cover == null && cover != null)) {
                out[slug] = ParsedSerie(slug, pickTitle(a, img, slug, false), cover, serieUrl(slug))
            }
        }
        return out.values.toList()
    }

    override suspend fun listPage(kind: CatalogKind, page: Int): List<ParsedSerie> {
        val path = cfg.lists[kind.name]
            ?: if (kind == CatalogKind.PELICULA) return emptyList() // lista de películas opcional
            else throw SourceException("${cfg.name}: sin lista para $kind")
        return parseSeries(http.getDoc(pagedUrl(cfg.baseUrl + path, page)))
    }

    override suspend fun genrePage(genre: String, page: Int): List<ParsedSerie> {
        if (cfg.genreUrl.isBlank()) return emptyList()
        val path = cfg.genreUrl
            .replace("{n}", URLEncoder.encode(genre, "UTF-8"))
            .replace("{s}", Norm.slugify(genre))
        return parseSeries(http.getDoc(pagedUrl(cfg.baseUrl + path, page)))
    }

    override suspend fun search(query: String): List<ParsedSerie> {
        if (cfg.searchUrl.isBlank()) return emptyList()
        val url = cfg.baseUrl + cfg.searchUrl.replace("{q}", URLEncoder.encode(query, "UTF-8"))
        return parseSeries(http.getDoc(url))
    }

    // ---- últimos episodios ----
    override suspend fun latest(): List<LatestEpisode> {
        val doc = http.getDoc(cfg.baseUrl + cfg.latest)
        val out = LinkedHashMap<String, LatestEpisode>()
        for (a in doc.select("a[href]")) {
            val path = pathOf(a.absUrl("href")) ?: continue
            val m = episodeRe.matchEntire(path) ?: continue
            val slug = m.groupValues[cfg.episodeSlugGroup]
            val num = m.groupValues[cfg.episodeNumGroup].toIntOrNull() ?: continue
            val img = a.selectFirst("img")
            val text = a.text()
            val key = "$slug#$num"
            if (key in out) continue
            out[key] = LatestEpisode(
                sourceId = id,
                slug = slug,
                serieTitle = pickTitle(a, img, slug, true),
                number = num,
                url = a.absUrl("href"),
                dateMillis = parseDate(text),
                cover = img?.let { imgUrl(it) },
                limited = text.contains("Limitado", true),
            )
        }
        return out.values.toList()
    }

    // ---- detalle ----
    override suspend fun detail(slug: String): ParsedDetail {
        val doc = http.getDoc(serieUrl(slug))
        val title = cleanTitle(doc.selectFirst("h1")?.text().orEmpty()).ifBlank { Norm.prettySlug(slug) }

        var cover: String? = null
        for (sel in cfg.coverSelectors) {
            val el = doc.selectFirst(sel) ?: continue
            cover = if (el.tagName() == "meta") el.attr("content").takeIf { it.isNotBlank() } else imgUrl(el)
            if (cover != null) break
        }

        val synopsis = extractSynopsis(doc)
        val status = extractStatus(doc)

        val genres = doc.select("a[href]")
            .mapNotNull { a ->
                val p = pathOf(a.absUrl("href")) ?: return@mapNotNull null
                if (genreRe.matches(p)) a.text().trim().takeIf { it.isNotBlank() } else null
            }.distinct().take(12)

        val eps = LinkedHashMap<Int, ParsedEpisode>()
        for (a in doc.select("a[href]")) {
            val path = pathOf(a.absUrl("href")) ?: continue
            val m = episodeRe.matchEntire(path) ?: continue
            if (m.groupValues[cfg.episodeSlugGroup] != slug) continue
            val num = m.groupValues[cfg.episodeNumGroup].toIntOrNull() ?: continue
            val ctx = a.text() + " " + (a.parent()?.text() ?: "")
            val limited = ctx.contains("Limitado", true) || ctx.contains("Patreon", true)
            if (num !in eps) eps[num] = ParsedEpisode(num, a.absUrl("href"), parseDate(a.text()), limited)
        }
        return ParsedDetail(title, cover, synopsis, status, genres, eps.values.sortedByDescending { it.number })
    }

    private fun extractSynopsis(doc: Document): String? {
        val head = doc.select("h2,h3,h4").firstOrNull { it.text().trim().equals("Sinopsis", true) }
        val paras = mutableListOf<String>()
        var el = head?.nextElementSibling()
        while (el != null && !el.tagName().matches(Regex("h[1-6]")) && paras.size < 6) {
            val t = el.text().trim()
            if (t.isNotEmpty()) paras += t
            el = el.nextElementSibling()
        }
        return paras.joinToString("\n\n").ifBlank {
            doc.selectFirst("meta[name=description]")?.attr("content")?.takeIf { it.isNotBlank() }
        }
    }

    private fun extractStatus(doc: Document): String {
        // OJO: el menú de navegación también dice "En Emisión", por eso se busca "Estado:/Emisión: <valor>".
        val body = doc.body()?.text().orEmpty()
        val m = Regex("(?:Estado|Emisi[oó]n)\\s*:\\s*(En Emisi[oó]n|Finaliza\\w+|Complet\\w+)", RegexOption.IGNORE_CASE)
            .find(body) ?: return Status.UNKNOWN
        val v = m.groupValues[1].lowercase()
        return if (v.contains("emisi")) Status.EMISION else Status.FINALIZADO
    }
}

class MundoDonghuaSource(cfg: SourceConfig, http: Http) : BaseSource(cfg, http)

class SeriesDonghuaSource(cfg: SourceConfig, http: Http) : BaseSource(cfg, http)
