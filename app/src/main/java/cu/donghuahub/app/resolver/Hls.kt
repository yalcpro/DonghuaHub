package cu.donghuahub.app.resolver

import java.net.URI

data class HlsVariant(
    val url: String,
    val height: Int?,
    val bandwidth: Long,
    val width: Int? = null,
    val avgBandwidth: Long = 0L,
)

data class HlsSegment(
    val url: String,
    val seq: Long,
    val keyUri: String?,
    val iv: ByteArray?,
    val duration: Double = 0.0,
)

data class HlsPlaylist(
    val variants: List<HlsVariant>,
    val segments: List<HlsSegment>,
    val initUrl: String?,
) {
    val totalDuration: Double get() = segments.sumOf { it.duration }
}

object Hls {
    private val attrRe = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")

    private fun attrs(line: String): Map<String, String> =
        attrRe.findAll(line.substringAfter(':')).associate { it.groupValues[1] to it.groupValues[2].trim('"') }

    private fun resolve(base: String, ref: String): String =
        try {
            URI(base).resolve(ref).toString()
        } catch (e: Exception) {
            ref
        }

    private fun hexToBytes(hex: String): ByteArray? {
        val h = hex.removePrefix("0x").removePrefix("0X")
        if (h.length % 2 != 0) return null
        return try {
            ByteArray(h.length / 2) { i -> h.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        } catch (e: Exception) {
            null
        }
    }

    fun parse(text: String, baseUrl: String): HlsPlaylist {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val variants = mutableListOf<HlsVariant>()
        val segments = mutableListOf<HlsSegment>()
        var initUrl: String? = null
        var seq = 0L
        var keyUri: String? = null
        var keyIv: ByteArray? = null
        var pendingVariant: Map<String, String>? = null
        var pendingDur = 0.0

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE") ->
                    seq = line.substringAfter(':').trim().toLongOrNull() ?: 0L

                line.startsWith("#EXTINF") ->
                    pendingDur = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0

                line.startsWith("#EXT-X-STREAM-INF") -> pendingVariant = attrs(line)

                line.startsWith("#EXT-X-KEY") -> {
                    val a = attrs(line)
                    val method = a["METHOD"] ?: "NONE"
                    when (method) {
                        "NONE" -> { keyUri = null; keyIv = null }
                        "AES-128" -> {
                            keyUri = a["URI"]?.let { resolve(baseUrl, it) }
                            keyIv = a["IV"]?.let { hexToBytes(it) }
                        }
                        else -> throw IllegalStateException("Cifrado HLS no soportado: $method")
                    }
                }

                line.startsWith("#EXT-X-MAP") ->
                    attrs(line)["URI"]?.let { initUrl = resolve(baseUrl, it) }

                line.startsWith("#") -> Unit

                else -> {
                    val pv = pendingVariant
                    if (pv != null) {
                        val res = pv["RESOLUTION"]
                        val h = res?.substringAfter('x')?.toIntOrNull()
                        val w = res?.substringBefore('x')?.toIntOrNull()
                        variants += HlsVariant(
                            resolve(baseUrl, line), h, pv["BANDWIDTH"]?.toLongOrNull() ?: 0L, w,
                            pv["AVERAGE-BANDWIDTH"]?.toLongOrNull() ?: 0L,
                        )
                        pendingVariant = null
                    } else {
                        segments += HlsSegment(resolve(baseUrl, line), seq, keyUri, keyIv, pendingDur)
                        pendingDur = 0.0
                        seq++
                    }
                }
            }
        }
        return HlsPlaylist(variants, segments, initUrl)
    }

    /**
     * Calidad "comercial" (1080, 720, 480, 360, 240) a partir de las dimensiones.
     * Se usa el lado mayor porque los videos panorámicos (p. ej. 1280x544) son de "720p".
     */
    fun pClass(width: Int?, height: Int?): Int? {
        val w = width ?: height?.let { it * 16 / 9 } ?: return null
        return when {
            w >= 3400 -> 2160
            w >= 2400 -> 1440
            w >= 1700 -> 1080
            w >= 1100 -> 720
            w >= 780 -> 480
            w >= 600 -> 360
            else -> 240
        }
    }

    /** Elige la variante con mayor calidad <= preferida; si no hay, la más baja por encima. */
    fun pick(variants: List<HlsVariant>, preferred: Int): HlsVariant {
        val withP = variants.mapNotNull { v -> pClass(v.width, v.height)?.let { v to it } }
        if (withP.isEmpty()) return variants.maxByOrNull { it.bandwidth } ?: variants.first()
        val below = withP.filter { it.second <= preferred }
        return (below.maxByOrNull { it.second } ?: withP.minByOrNull { it.second }!!).first
    }
}
