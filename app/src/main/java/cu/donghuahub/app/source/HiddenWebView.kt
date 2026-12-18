package cu.donghuahub.app.source

import android.annotation.SuppressLint
import android.content.Context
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

/** Detección de medios, igual que el "sniffer" de 1DM: listas HLS, MP4 y MPD. */
object MediaSniff {
    private val re = Regex("""m3u8|\.mp4(\?|$)|\.mpd(\?|$)""", RegexOption.IGNORE_CASE)
    fun isMedia(url: String): Boolean = re.containsMatchIn(url)
}

data class Capture(val media: List<String>, val iframes: List<String>)

/**
 * WebView que nunca se muestra. Se usa (1) para saltar protección anti-bot y
 * (2) para descubrir el video como lo hace 1DM: abre el capítulo, elige el servidor,
 * pulsa play e intercepta las peticiones .m3u8/.mp4. Bloquea anuncios, pop-ups y
 * redirecciones a otros dominios.
 */
@Singleton
class HiddenWebView @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val adBlock: AdBlock,
) {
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
        // Un tamaño real hace que los reproductores se comporten como en un teléfono.
        wv.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1920, android.view.View.MeasureSpec.EXACTLY),
        )
        wv.layout(0, 0, 1080, 1920)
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
     * Modo "1DM": carga la página, elige el servidor preferido (Dailymotion, OK.ru…), pulsa el
     * play del reproductor y recoge los enlaces de media que pasan por la red, más los iframes.
     */
    suspend fun capture(
        url: String,
        referer: String? = null,
        timeoutMs: Long = 45_000,
        preferServers: List<String> = emptyList(),
    ): Capture = withContext(Dispatchers.Main) {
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
                if (MediaSniff.isMedia(s)) media.add(s)
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView?, r: WebResourceRequest?): Boolean {
                val u = r?.url ?: return true
                val scheme = u.scheme ?: ""
                if (scheme != "http" && scheme != "https") return true
                return r.isForMainFrame && rootHost(u.host) != startHost
            }

            override fun onPageFinished(view: WebView?, u: String?) {
                loaded = true
            }
        }
        try {
            val target = autoplayUrl(url)
            if (referer != null) wv.loadUrl(target, mapOf("Referer" to referer)) else wv.loadUrl(target)
            val deadline = System.currentTimeMillis() + timeoutMs

            // Espera a que cargue la página.
            while (!loaded && System.currentTimeMillis() < deadline) delay(400)
            delay(1200)
            collectIframes(wv, iframes)

            // Prueba los servidores por orden hasta que aparezca algún video.
            val order = (preferServers + DEFAULT_SERVERS).map { it.lowercase().replace(Regex("[^a-z0-9.]"), "") }.distinct()
            var attempt = 0
            for (name in order) {
                if (media.isNotEmpty() || System.currentTimeMillis() > deadline) break
                val clicked = evalString(wv, clickServerJs(name)) == "1"
                if (!clicked && attempt > 0) continue // ese servidor no existe en esta página
                attempt++
                delay(900)
                evalString(wv, PLAY_FACADE_JS)
                // Espera hasta ~9 s a que el reproductor pida el video.
                for (i in 0 until 11) {
                    delay(800)
                    collectIframes(wv, iframes)
                    if (i % 3 == 2) evalString(wv, PLAY_FACADE_JS)
                    if (media.isNotEmpty() || System.currentTimeMillis() > deadline) break
                }
            }
            // Deja un margen para que lleguen las listas de todas las calidades.
            if (media.isNotEmpty()) delay(3000)
            Capture(media.toList(), iframes.toList())
        } finally {
            cleanup(wv)
        }
    }

    /** Dailymotion solo arranca solo con autoplay: se lo añadimos a la URL del embed. */
    private fun autoplayUrl(url: String): String {
        val host = android.net.Uri.parse(url).host?.lowercase() ?: return url
        if (!host.contains("dailymotion.com") || !url.contains("/embed/")) return url
        if (url.contains("autoplay=")) return url
        return url + (if (url.contains('?')) "&" else "?") + "autoplay=1&mute=1"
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
        val DEFAULT_SERVERS = listOf("dailymotion", "ok.ru", "rumble", "voe", "wish", "filemoon", "dood", "streamtape", "mixdrop")

        private const val COLLECT_IFRAMES_JS = """
            (function(){var o=[];
              document.querySelectorAll('iframe').forEach(function(f){
                var s=f.src||f.getAttribute('data-src')||'';if(s)o.push(s);});
              return JSON.stringify(o);})()
        """

        /** Hace clic en la pestaña del servidor cuyo texto contenga [name]. Devuelve "1" si la encontró. */
        private fun clickServerJs(name: String): String = """
            (function(name){
              try{
                var els=[].slice.call(document.querySelectorAll('a,button,li,div,span,label'));
                var best=null, bl=1e9;
                els.forEach(function(e){
                  var t=(e.innerText||e.textContent||'').trim().toLowerCase();
                  if(t.indexOf(name)>=0 && t.length<70 && t.length<bl && t.indexOf('reproducir')<0){best=e;bl=t.length;}
                });
                if(best){best.click();return '1';}
              }catch(x){}
              return '0';
            })('$name')
        """

        /** Pulsa el "Reproducir Episodio…" de la página y los botones de play de los reproductores. */
        private const val PLAY_FACADE_JS = """
            (function(){
              try{
                var els=[].slice.call(document.querySelectorAll('a,button,div,span,i,svg'));
                var c=els.filter(function(e){
                  var t=(e.innerText||'').trim();
                  var cl=(e.className&&e.className.toString())||'';
                  var al=(e.getAttribute&&e.getAttribute('aria-label'))||'';
                  return (/^reproducir/i.test(t) && t.length<80) ||
                         (/(^|[-_ ])play([-_ ]|$)/i.test(cl) && e.offsetWidth>40) ||
                         /^play/i.test(al);
                });
                c.slice(0,3).forEach(function(e){try{e.click();}catch(x){}});
                document.querySelectorAll('video').forEach(function(v){try{v.muted=true;v.play();}catch(e){}});
                return String(c.length);
              }catch(x){return '0';}
            })()
        """
    }
}
