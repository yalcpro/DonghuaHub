package cu.donghuahub.app.resolver

import java.net.URI

data class HlsVariant(val url: String, val height: Int?, val bandwidth: Long)

data class HlsSegment(
    val url: String,
    val seq: Long,
    val keyUri: String?,
    val iv: ByteArray?,
)

data class HlsPlaylist(
    val variants: List<HlsVariant>,
    val segments: List<HlsSegment>,
    val initUrl: String?,
)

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

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE") ->
                    seq = line.substringAfter(':').trim().toLongOrNull() ?: 0L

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
                        val h = pv["RESOLUTION"]?.substringAfter('x')?.toIntOrNull()
                        variants += HlsVariant(resolve(baseUrl, line), h, pv["BANDWIDTH"]?.toLongOrNull() ?: 0L)
                        pendingVariant = null
                    } else {
                        segments += HlsSegment(resolve(baseUrl, line), seq, keyUri, keyIv)
                        seq++
                    }
                }
            }
        }
        return HlsPlaylist(variants, segments, initUrl)
    }

    /** Elige la variante con mayor altura <= preferida; si no hay, la más baja por encima. */
    fun pick(variants: List<HlsVariant>, preferred: Int): HlsVariant {
        val withH = variants.filter { it.height != null }
        if (withH.isEmpty()) return variants.maxByOrNull { it.bandwidth } ?: variants.first()
        val below = withH.filter { it.height!! <= preferred }
        return below.maxByOrNull { it.height!! } ?: withH.minByOrNull { it.height!! }!!
    }
}
