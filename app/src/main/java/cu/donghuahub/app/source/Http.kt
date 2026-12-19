package cu.donghuahub.app.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/124.0.0.0 Mobile Safari/537.36"

/** Error con mensaje listo para mostrar al usuario. */
class SourceException(message: String, cause: Throwable? = null) : Exception(message, cause)

@Singleton
class Http @Inject constructor(private val web: HiddenWebView) {

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .connectionPool(okhttp3.ConnectionPool(48, 5, TimeUnit.MINUTES))
        .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 128; maxRequestsPerHost = 64 })
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun request(url: String, referer: String? = null, headers: Map<String, String> = emptyMap()): Request =
        Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
            .apply {
                referer?.let { header("Referer", it) }
                headers.forEach { (k, v) -> header(k, v) }
            }
            .build()

    /** GET con reintentos. Si hay protección anti-bot (Cloudflare) usa un WebView oculto de respaldo. */
    suspend fun getString(
        url: String,
        referer: String? = null,
        headers: Map<String, String> = emptyMap(),
        allowWebFallback: Boolean = true,
    ): String = withContext(Dispatchers.IO) {
        var last: Exception? = null
        var antiBot = false
        for (attempt in 0 until 3) {
            try {
                val resp = client.newCall(request(url, referer, headers)).execute()
                val code = resp.code
                val body = resp.use { it.body?.string().orEmpty() }
                if (code in 200..299) return@withContext body
                val blocked = (code == 403 || code == 503) &&
                    (body.contains("Just a moment", true) || body.contains("cf-browser", true) ||
                        body.contains("cloudflare", true))
                if (blocked) {
                    antiBot = true
                    break
                }
                last = SourceException("La página respondió HTTP $code")
                if (code in 400..499 && code != 429) break
            } catch (e: IOException) {
                last = e
            }
            delay(500L * (attempt + 1))
        }
        if (antiBot && allowWebFallback) {
            try {
                return@withContext web.fetchHtml(url)
            } catch (e: Exception) {
                last = e
            }
        }
        throw SourceException(
            when {
                antiBot -> "La página tiene protección anti-bot. Reintenta en unos minutos."
                last is SourceException -> last.message ?: "Error al abrir la página"
                last is IOException -> "Sin conexión o la página no responde"
                else -> "No se pudo abrir la página"
            },
            last,
        )
    }

    suspend fun getDoc(url: String, referer: String? = null): Document =
        Jsoup.parse(getString(url, referer), url)
}
