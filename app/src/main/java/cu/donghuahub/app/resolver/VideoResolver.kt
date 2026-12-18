package cu.donghuahub.app.resolver

import cu.donghuahub.app.source.AdBlock
import cu.donghuahub.app.source.HiddenWebView
import cu.donghuahub.app.source.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.jsoup.Jsoup
import javax.inject.Inject
import javax.inject.Singleton

data class MediaCandidate(
    val url: String,
    val isHls: Boolean,
    val height: Int?,
    val server: String,
    val referer: String?,
    val priority: Int = 0,
)

/**
 * Obtiene el enlace real del video de un capítulo SIN navegar:
 * 1) HTML de la página del capítulo (media directo, iframes, atributos data-*)
 * 2) Extractores por servidor (Dailymotion, OK.ru, Rumble y uno genérico con desempaquetado JS)
 * 3) Último recurso: WebView oculto que intercepta .m3u8/.mp4 y hace clic en los servidores.
 */
@Singleton
class VideoResolver @Inject constructor(
    private val http: Http,
    private val web: HiddenWebView,
    private val adBlock: AdBlock,
) {
    private val mediaRe = Regex(
        """https?://[^"'\s<>\\]+?\.(?:m3u8|mp4)(?:\?[^"'\s<>\\]*)?""",
        RegexOption.IGNORE_CASE,
    )
    private val hostRe = Regex(
        """https?://(?:[a-z0-9-]+\.)*(?:voe\.sx|dailymotion\.com|dai\.ly|ok\.ru|rumble\.com|streamwish\.\w+|\w*wish\w*\.\w+|vidhide\w*\.\w+|filemoon\.\w+|dood\w*\.\w+|streamtape\.\w+|mixdrop\.\w+|fembed\.\w+|vidmoly\.\w+)/[^"'\s<>\\]*""",
        RegexOption.IGNORE_CASE,
    )

    suspend fun resolve(episodeUrl: String, preferredHeight: Int): List<MediaCandidate> {
        adBlock.reload()
        val found = LinkedHashMap<String, MediaCandidate>()
        fun add(list: List<MediaCandidate>) = list.forEach { found.putIfAbsent(it.url, it) }

        // 1) HTML directo: media suelto, IDs de Dailymotion/OK.ru y embeds
        val html = runCatching { http.getString(episodeUrl) }.getOrDefault("")
        if (html.isNotBlank()) {
            add(directMedia(html, "página", episodeUrl).map { it.copy(priority = 1) })
            val clean = html.replace("\\/", "/").replace("&amp;", "&")
            val ids = LinkedHashSet<String>()
            Regex("""dailymotion\.com/(?:embed/)?video/([a-zA-Z0-9]+)""").findAll(clean).forEach { ids += it.groupValues[1] }
            Regex("""dai\.ly/([a-zA-Z0-9]+)""").findAll(clean).forEach { ids += it.groupValues[1] }
            for (id in ids.take(2)) add(extractSafe("https://www.dailymotion.com/embed/video/$id", episodeUrl))
            Regex("""ok\.ru/videoembed/(\d+)""").findAll(clean).map { it.groupValues[1] }.distinct().take(2)
                .forEach { add(extractSafe("https://ok.ru/videoembed/$it", episodeUrl)) }
            if (found.isEmpty()) for (embed in findEmbeds(html, episodeUrl)) add(extractSafe(embed, episodeUrl))
        }
        if (found.isNotEmpty()) return rank(found.values.toList(), preferredHeight)

        // 2) Modo 1DM: WebView oculto elige servidor, pulsa play y captura la red
        val cap = runCatching { web.capture(episodeUrl, preferServers = listOf("dailymotion", "ok.ru", "rumble")) }.getOrNull()
        if (cap != null) {
            for (iframe in cap.iframes) add(extractSafe(iframe, episodeUrl))
            add(cap.media.map { candidate(it, "webview", episodeUrl).copy(priority = 2) })
            // 3) Cargar cada iframe en el WebView (el reproductor suele necesitar JS)
            if (found.isEmpty()) {
                for (iframe in cap.iframes.take(4)) {
                    val c2 = runCatching { web.capture(iframe, referer = episodeUrl, timeoutMs = 25_000) }.getOrNull()
                        ?: continue
                    add(c2.media.map { candidate(it, "webview-embed", iframe).copy(priority = 2) })
                    if (found.isNotEmpty()) break
                }
            }
        }
        return rank(found.values.toList(), preferredHeight)
    }

    // Extractores (API) primero; luego sniffer: HLS maestro, resto de HLS, mp4. Cercanía a la calidad pedida.
    private fun rank(list: List<MediaCandidate>, pref: Int): List<MediaCandidate> =
        list.sortedWith(
            compareBy<MediaCandidate> { it.priority }
                .thenBy { if (it.isHls) 1 else 0 }
                .thenBy { c -> if (c.isHls && (c.url.contains("/manifest/") || c.height == null)) 0 else 1 }
                .thenBy { c ->
                    val h = c.height ?: pref
                    if (h <= pref) pref - h else (h - pref) + 10_000
                },
        )

    private fun candidate(url: String, server: String, referer: String?): MediaCandidate =
        MediaCandidate(
            url = url,
            isHls = url.contains(".m3u8", true),
            height = heightFromUrl(url),
            server = server,
            referer = referer,
        )

    private fun heightFromUrl(url: String): Int? {
        Regex("""(\d{3,4})x(\d{3,4})""").find(url)?.let { return it.groupValues[2].toIntOrNull() }
        return Regex("""(?:^|[/_.-])(2160|1440|1080|720|480|360|240)p?(?:[/_.\-?]|$)""").find(url)
            ?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun directMedia(text: String, server: String, referer: String): List<MediaCandidate> {
        val clean = text.replace("\\/", "/").replace("&amp;", "&")
        return mediaRe.findAll(clean).map { it.value }.distinct()
            .filter { !adBlock.isBlocked(hostOf(it)) && !it.contains("/ads/", true) }
            .map { candidate(it, server, referer) }.toList()
    }

    private fun hostOf(url: String): String? = runCatching { android.net.Uri.parse(url).host }.getOrNull()

    private fun normalizeUrl(u: String, base: String): String? {
        val s = u.trim().replace("\\/", "/").replace("&amp;", "&")
        if (s.isBlank() || s.startsWith("about:") || s.startsWith("javascript:") || s.startsWith("data:")) return null
        return when {
            s.startsWith("//") -> "https:$s"
            s.startsWith("http") -> s
            s.startsWith("/") -> runCatching {
                val b = java.net.URI(base)
                "${b.scheme}://${b.host}$s"
            }.getOrNull()
            else -> null
        }
    }

    private fun findEmbeds(html: String, base: String): List<String> {
        val out = LinkedHashSet<String>()
        val doc = Jsoup.parse(html, base)
        val attrs = listOf("src", "data-src", "data-video", "data-url", "data-embed", "data-iframe", "data-player", "value")
        for (el in doc.select("iframe, [data-video], [data-url], [data-embed], [data-iframe], [data-player], option[value], source[src]")) {
            for (a in attrs) {
                val v = el.attr(a)
                if (v.isNotBlank()) normalizeUrl(v, base)?.let { out += it }
            }
        }
        val clean = html.replace("\\/", "/").replace("&amp;", "&")
        hostRe.findAll(clean).forEach { out += it.value }
        return out.filter {
            !adBlock.isBlocked(hostOf(it)) && !it.endsWith(".js") && !it.endsWith(".css") &&
                !it.endsWith(".jpg") && !it.endsWith(".png") && !it.contains(".m3u8") && !it.contains(".mp4")
        }.take(8)
    }

    private suspend fun extractSafe(embedUrl: String, referer: String): List<MediaCandidate> =
        try {
            withTimeoutOrNull(18_000) { extract(embedUrl, referer, 0) } ?: emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }

    private suspend fun extract(url: String, referer: String, depth: Int): List<MediaCandidate> {
        val host = hostOf(url)?.lowercase() ?: return emptyList()
        return when {
            host.contains("dailymotion.com") || host == "dai.ly" -> dailymotion(url, referer)
            host.endsWith("ok.ru") -> okru(url, referer)
            host.contains("rumble.com") -> rumble(url, referer)
            else -> generic(url, referer, depth)
        }
    }

    // ---------- Extractores ----------

    private suspend fun dailymotion(url: String, referer: String): List<MediaCandidate> {
        val id = Regex("""(?:video/|video=|dai\.ly/)([a-zA-Z0-9]+)""").find(url)?.groupValues?.get(1)
            ?: return emptyList()
        val enc = java.net.URLEncoder.encode(referer, "UTF-8")
        val json = JSONObject(
            http.getString(
                "https://www.dailymotion.com/player/metadata/video/$id?embedder=$enc&app=com.dailymotion.neon",
                referer = referer,
                allowWebFallback = false,
            ),
        )
        val out = mutableListOf<MediaCandidate>()
        val q = json.optJSONObject("qualities") ?: return emptyList()
        for (key in q.keys()) {
            val arr = q.optJSONArray(key) ?: continue
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val u = o.optString("url")
                if (u.isBlank()) continue
                val h = key.toIntOrNull()
                out += MediaCandidate(u, u.contains(".m3u8"), h, "dailymotion", "https://www.dailymotion.com/")
            }
        }
        return out
    }

    private suspend fun okru(url: String, referer: String): List<MediaCandidate> {
        val id = Regex("""(?:videoembed|video)/(\d+)""").find(url)?.groupValues?.get(1) ?: return emptyList()
        val doc = Jsoup.parse(http.getString("https://ok.ru/videoembed/$id", referer = referer, allowWebFallback = false))
        val raw = doc.selectFirst("[data-options]")?.attr("data-options") ?: return emptyList()
        val opts = JSONObject(raw)
        val meta = JSONObject(opts.getJSONObject("flashvars").getString("metadata"))
        val names = mapOf(
            "mobile" to 144, "lowest" to 240, "low" to 360, "sd" to 480,
            "hd" to 720, "full" to 1080, "quad" to 1440, "ultra" to 2160,
        )
        val out = mutableListOf<MediaCandidate>()
        val vids = meta.optJSONArray("videos")
        if (vids != null) {
            for (i in 0 until vids.length()) {
                val v = vids.getJSONObject(i)
                val u = v.optString("url")
                if (u.isNotBlank()) out += MediaCandidate(u, false, names[v.optString("name")], "ok.ru", "https://ok.ru/")
            }
        }
        val hls = meta.optString("hlsManifestUrl")
        if (hls.isNotBlank()) out += MediaCandidate(hls, true, null, "ok.ru", "https://ok.ru/")
        return out
    }

    private suspend fun rumble(url: String, referer: String): List<MediaCandidate> {
        val id = Regex("""embed/(v?[a-z0-9]+)""").find(url)?.groupValues?.get(1) ?: return generic(url, referer, 0)
        val json = JSONObject(
            http.getString(
                "https://rumble.com/embedJS/u3/?request=video&ver=2&v=$id",
                referer = url,
                allowWebFallback = false,
            ),
        )
        val out = mutableListOf<MediaCandidate>()
        val ua = json.optJSONObject("ua") ?: json.optJSONObject("u")
        if (ua != null) {
            for (type in ua.keys()) {
                val group = ua.optJSONObject(type) ?: continue
                for (q in group.keys()) {
                    val u = group.optJSONObject(q)?.optString("url").orEmpty()
                    if (u.isBlank()) continue
                    out += MediaCandidate(u, u.contains(".m3u8"), q.toIntOrNull(), "rumble", "https://rumble.com/")
                }
            }
        }
        return out
    }

    /** Descarga la página del embed, desempaqueta JS y busca .m3u8/.mp4; sigue iframes anidados (1 nivel). */
    private suspend fun generic(url: String, referer: String, depth: Int): List<MediaCandidate> {
        val html = http.getString(url, referer = referer, allowWebFallback = false)
        val unpacked = JsUnpacker.unpackAll(html)
        val text = html + "\n" + unpacked
        val out = directMedia(text, hostOf(url) ?: "embed", url).toMutableList()
        // file:"..." sin extensión visible
        Regex("""["']?file["']?\s*:\s*["']([^"']+)["']""").findAll(text.replace("\\/", "/")).forEach {
            val u = normalizeUrl(it.groupValues[1], url)
            if (u != null && (u.contains(".m3u8") || u.contains(".mp4"))) out += candidate(u, hostOf(url) ?: "embed", url)
        }
        if (out.isEmpty() && depth < 1) {
            for (nested in findEmbeds(html, url).take(3)) {
                if (nested != url) out += extract(nested, url, depth + 1)
            }
        }
        return out.distinctBy { it.url }
    }
}
