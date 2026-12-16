package cu.donghuahub.app.source

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import cu.donghuahub.app.data.Prefs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** Lista de dominios bloqueados (assets/blocklist.txt + los que añada el usuario). */
@Singleton
class AdBlock @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val prefs: Prefs,
) {
    @Volatile
    private var hosts: Set<String> = emptySet()

    suspend fun reload() {
        val base = withContext(Dispatchers.IO) {
            runCatching { ctx.assets.open("blocklist.txt").bufferedReader().readLines() }
                .getOrDefault(emptyList())
        }
        val extra = prefs.current().extraBlocked.lines()
        hosts = (base + extra)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { it.removePrefix("0.0.0.0 ").removePrefix("127.0.0.1 ").trim() }
            .toSet()
    }

    fun isBlocked(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        var h = host.lowercase()
        while (true) {
            if (h in hosts) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
        }
    }
}

data class Capture(val media: List<String>, val iframes: List<String>)

/**
 * WebView que nunca se muestra. Se usa (1) para saltar protección anti-bot y
 * (2) como último recurso para descubrir el video: intercepta peticiones .m3u8/.mp4,
 * hace clic en las pestañas de servidores y recoge los iframes. Bloquea anuncios,
 * pop-ups y redirecciones a otros dominios.
 */
@Singleton
class HiddenWebView @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val adBlock: AdBlock,
) {
    private val mediaRe = Regex("""\.(m3u8|mp4|mpd)(\?|$)""", RegexOption.IGNORE_CASE)

    private fun rootHost(h: String?): String =
        (h ?: "").lowercase().removePrefix("www.").split('.').takeLast(2).joinToString(".")

    @SuppressLint("SetJavaScriptEnabled")
    private fun newWebView(): WebView {
        val wv = WebView(ctx)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            userAgentString = USER_AGENT
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            blockNetworkImage = true
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?,
            ): Boolean = false // sin pop-ups
        }
        return wv
    }

    /** Descarga el HTML ya renderizado (sirve para páginas con protección anti-bot). */
    suspend fun fetchHtml(url: String, timeoutMs: Long = 25_000): String = withContext(Dispatchers.Main) {
        adBlock.reload()
        val wv = newWebView()
        val startHost = rootHost(android.net.Uri.parse(url).host)
        var finished = false
        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, r: WebResourceRequest?): WebResourceResponse? {
                if (adBlock.isBlocked(r?.url?.host)) return emptyResponse()
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView?, r: WebResourceRequest?): Boolean =
                r?.isForMainFrame == true && rootHost(r.url.host) != startHost

            override fun onPageFinished(view: WebView?, u: String?) {
                finished = true
            }
        }
        try {
            wv.loadUrl(url)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                delay(700)
                val html = evalString(wv, "document.documentElement.outerHTML")
                val challenge = html.contains("Just a moment", true) || html.contains("cf-browser", true)
                if (finished && html.length > 2000 && !challenge) return@withContext html
            }
            throw SourceException("La página tiene protección anti-bot y no se pudo superar.")
        } finally {
            cleanup(wv)
        }
    }

    /**
     * Carga la URL y devuelve los enlaces de media interceptados y los iframes encontrados
     * tras activar las pestañas de servidores.
     */
    suspend fun capture(url: String, referer: String? = null, timeoutMs: Long = 30_000): Capture =
        withContext(Dispatchers.Main) {
            adBlock.reload()
            val wv = newWebView()
            val startHost = rootHost(android.net.Uri.parse(url).host)
            val media = ConcurrentHashMap.newKeySet<String>()
            val iframes = LinkedHashSet<String>()
            var loaded = false
            wv.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, r: WebResourceRequest?): WebResourceResponse? {
                    val u = r?.url ?: return null
                    if (adBlock.isBlocked(u.host)) return emptyResponse()
                    val s = u.toString()
                    if (mediaRe.containsMatchIn(s)) media.add(s)
                    return null
                }

                override fun shouldOverrideUrlLoading(view: WebView?, r: WebResourceRequest?): Boolean {
                    // Bloquea redirecciones del documento principal a otros dominios y esquemas raros.
                    val u = r?.url ?: return true
                    val scheme = u.scheme ?: ""
                    if (scheme != "http" && scheme != "https") return true
                    return r.isForMainFrame && rootHost(u.host) != startHost
                }

                override fun onPageStarted(view: WebView?, u: String?, favicon: Bitmap?) {}
                override fun onPageFinished(view: WebView?, u: String?) {
                    loaded = true
                }
            }
            try {
                if (referer != null) wv.loadUrl(url, mapOf("Referer" to referer)) else wv.loadUrl(url)
                val deadline = System.currentTimeMillis() + timeoutMs
                var clicked = false
                var mediaSeenAt = 0L
                while (System.currentTimeMillis() < deadline) {
                    delay(800)
                    if (loaded) {
                        collectIframes(wv, iframes)
                        if (!clicked) {
                            clicked = true
                            val n = evalString(wv, CLICK_SERVERS_JS).toIntOrNull() ?: 0
                            // Recorre las pestañas de servidores una por una.
                            for (i in 0 until n.coerceAtMost(6)) {
                                evalString(wv, "(" + CLICK_INDEX_JS + ")($i)")
                                delay(1600)
                                collectIframes(wv, iframes)
                                if (media.isNotEmpty()) break
                            }
                            evalString(wv, PLAY_JS)
                        }
                    }
                    if (media.isNotEmpty()) {
                        if (mediaSeenAt == 0L) mediaSeenAt = System.currentTimeMillis()
                        if (System.currentTimeMillis() - mediaSeenAt > 2500) break
                    }
                }
                Capture(media.toList(), iframes.toList())
            } finally {
                cleanup(wv)
            }
        }

    private suspend fun collectIframes(wv: WebView, into: MutableSet<String>) {
        val json = evalString(wv, COLLECT_IFRAMES_JS)
        runCatching {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val s = arr.getString(i)
                if (s.startsWith("http") && !adBlock.isBlocked(android.net.Uri.parse(s).host)) into.add(s)
            }
        }
    }

    private suspend fun evalString(wv: WebView, js: String): String =
        suspendCancellableCoroutine { cont ->
            wv.evaluateJavascript(js) { raw ->
                val v = try {
                    when (val t = JSONTokener(raw ?: "null").nextValue()) {
                        is String -> t
                        null -> ""
                        else -> t.toString()
                    }
                } catch (e: Exception) {
                    raw ?: ""
                }
                if (cont.isActive) cont.resume(if (v == "null") "" else v)
            }
        }

    private fun emptyResponse() =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private fun cleanup(wv: WebView) {
        runCatching {
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.removeAllViews()
            wv.destroy()
        }
    }

    companion object {
        private const val COLLECT_IFRAMES_JS = """
            (function(){var o=[];
              document.querySelectorAll('iframe').forEach(function(f){
                var s=f.src||f.getAttribute('data-src')||'';if(s)o.push(s);});
              return JSON.stringify(o);})()
        """

        // Devuelve cuántos elementos "pestaña de servidor" hay.
        private const val CLICK_SERVERS_JS = """
            (function(){
              var re=/^(fm|voe|vh|sw|sb|ds|dm|dailymotion|ok\.?ru|rumble|vidhide|streamwish|streamtape|doodstream|filemoon|mixdrop)\b/i;
              var list=[];
              document.querySelectorAll('a,button,li,span').forEach(function(e){
                var t=(e.textContent||'').trim();
                if(t.length<40 && re.test(t) && e.children.length<=2) list.push(e);
              });
              window.__srv=list; return String(list.length);})()
        """

        private const val CLICK_INDEX_JS = """
            function(i){try{var e=(window.__srv||[])[i]; if(e){e.click();return '1';}}catch(x){} return '0';}
        """

        private const val PLAY_JS = """
            (function(){try{
              document.querySelectorAll('video').forEach(function(v){try{v.muted=true;v.play();}catch(e){}});
              var sel=['.vjs-big-play-button','.jw-icon-display','.play-button','.btn-play','[class*=play]'];
              sel.forEach(function(s){var e=document.querySelector(s); if(e) try{e.click();}catch(x){}});
            }catch(e){} return '1';})()
        """
    }
}
