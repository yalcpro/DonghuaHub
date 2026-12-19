package cu.donghuahub.app.resolver

import cu.donghuahub.app.source.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Información aproximada de un enlace de video detectado. */
data class MediaInfo(
    val url: String,
    val kind: String, // "HLS" | "MP4"
    val width: Int?,
    val height: Int?,
    val sizeBytes: Long?,
    val durationSec: Double?,
) {
    /** 1080, 720, 480, 360, 240… (para videos panorámicos se mira el ancho). */
    val p: Int? get() = Hls.pClass(width, height)

    val dedupeKey: String get() = "$kind|$width|$height|${durationSec?.toInt()}"
}

/** Lee las listas HLS / cabeceras HTTP de un enlace para mostrar calidad, tamaño y duración. */
@Singleton
class MediaProbe @Inject constructor(private val http: Http) {

    private val dimsRe = Regex("""(\d{3,4})x(\d{3,4})""")

    private fun dimsFromUrl(url: String): Pair<Int?, Int?> =
        dimsRe.find(url)?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() } ?: (null to null)

    suspend fun probe(url: String, referer: String?): List<MediaInfo> = withContext(Dispatchers.IO) {
        try {
            if (url.contains(".m3u8", true)) probeHls(url, referer) else listOfNotNull(probeFile(url, referer))
        } catch (e: Exception) {
            emptyList()
        }
    }

    private suspend fun probeHls(url: String, referer: String?): List<MediaInfo> {
        val text = http.getString(url, referer, allowWebFallback = false)
        val pl = Hls.parse(text, url)
        if (pl.variants.isNotEmpty()) {
            // Lista maestra: una entrada por calidad. La duración se saca de la primera variante.
            val dur = runCatching {
                Hls.parse(http.getString(pl.variants.first().url, referer, allowWebFallback = false), pl.variants.first().url)
                    .totalDuration
            }.getOrDefault(0.0).takeIf { it > 0 }
            return pl.variants.map { v ->
                val (uw, uh) = dimsFromUrl(v.url)
                val bw = if (v.avgBandwidth > 0) v.avgBandwidth else v.bandwidth
                MediaInfo(
                    url = v.url, kind = "HLS",
                    width = v.width ?: uw, height = v.height ?: uh,
                    sizeBytes = if (dur != null && bw > 0) (bw * dur / 8).toLong() else null,
                    durationSec = dur,
                )
            }
        }
        if (pl.segments.isEmpty()) return emptyList()
        // Lista de medios: tamaño ≈ tamaño del primer segmento × nº de segmentos.
        val first = headLength(pl.segments.first().url, referer)
        val (w, h) = dimsFromUrl(url)
        return listOf(
            MediaInfo(
                url, "HLS", w, h,
                sizeBytes = first?.let { it * pl.segments.size },
                durationSec = pl.totalDuration.takeIf { it > 0 },
            ),
        )
    }

    private fun probeFile(url: String, referer: String?): MediaInfo? {
        val len = headLength(url, referer)
        val (w, h) = dimsFromUrl(url)
        return MediaInfo(url, "MP4", w, h, len, null)
    }

    private fun headLength(url: String, referer: String?): Long? = try {
        val head = http.request(url, referer).newBuilder().head().build()
        http.client.newCall(head).execute().use { r ->
            val l = r.header("Content-Length")?.toLongOrNull()
            if (r.isSuccessful && l != null && l > 0) return@use l
            null
        } ?: http.client.newCall(http.request(url, referer, mapOf("Range" to "bytes=0-0"))).execute().use { r ->
            r.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
        }
    } catch (e: Exception) {
        null
    }
}
