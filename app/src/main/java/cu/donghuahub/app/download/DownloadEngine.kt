package cu.donghuahub.app.download

import android.content.Context
import cu.donghuahub.app.data.Dl
import cu.donghuahub.app.data.DownloadEntity
import cu.donghuahub.app.resolver.Hls
import cu.donghuahub.app.resolver.MediaCandidate
import cu.donghuahub.app.resolver.VideoResolver
import cu.donghuahub.app.source.Http
import cu.donghuahub.app.source.SourceException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

fun interface ProgressSink {
    suspend fun update(done: Long, total: Long, speed: Long)
}

@Singleton
class DownloadEngine @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val http: Http,
    private val resolver: VideoResolver,
) {
    /** Resuelve el video (probando cada fuente y servidor) y lo descarga. Devuelve el URI final guardado. */
    suspend fun run(
        e: DownloadEntity,
        quality: Int,
        setStatus: suspend (String) -> Unit,
        sink: ProgressSink,
    ): String {
        val urls = JSONObject(e.urlsJson)
        val workDir = Storage.workDir(ctx)
        val base = Storage.safe(e.id.replace('#', '_'))
        val name = "${Storage.safe(e.serieTitle)} - Ep ${"%03d".format(e.number)}"
        var lastErr: Throwable? = null

        // Enlace detectado manualmente (sniffer): se prueba primero, sin resolver.
        val manual = urls.optString("_media").takeIf { it.isNotBlank() }
        val manualRef = urls.optString("_ref").takeIf { it.isNotBlank() }
        val sources = urls.keys().asSequence().filter { !it.startsWith("_") }.toList()

        suspend fun tryCandidates(cands: List<MediaCandidate>): String? {
            for (c in cands) {
                try {
                    setStatus(Dl.DOWNLOADING)
                    val file = if (c.isHls) downloadHls(c, base, quality, workDir, sink)
                    else downloadDirect(c, base, workDir, sink)

                    var finalFile = file
                    var ext = "mp4"
                    var mime = "video/mp4"
                    if (file.extension == "ts") {
                        setStatus(Dl.MERGING)
                        val mp4 = File(workDir, "$base.remux.mp4")
                        if (Remuxer.tsToMp4(ctx, file, mp4)) {
                            file.delete()
                            finalFile = mp4
                        } else {
                            mp4.delete()
                            ext = "ts"
                            mime = "video/mp2t"
                        }
                    }
                    return Storage.saveToMovies(ctx, finalFile, Storage.safe(e.serieTitle), "$name.$ext", mime)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    lastErr = ex
                }
            }
            return null
        }

        if (manual != null) {
            val c = MediaCandidate(manual, manual.contains(".m3u8", true), null, "manual", manualRef)
            tryCandidates(listOf(c))?.let { return it }
        }

        for (src in sources) {
            val epUrl = urls.getString(src)
            setStatus(Dl.RESOLVING)
            val cands = try {
                resolver.resolve(epUrl, quality)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                lastErr = ex
                emptyList()
            }
            tryCandidates(cands)?.let { return it }
        }
        throw SourceException(
            "No se encontró el video automáticamente" + (lastErr?.message?.let { " ($it)" } ?: "") +
                ". Usa «Detectar manualmente» en el capítulo.",
            lastErr,
        )
    }

    // ---------- Archivo directo con reanudación (Range) ----------
    private suspend fun downloadDirect(
        c: MediaCandidate,
        base: String,
        workDir: File,
        sink: ProgressSink,
    ): File = withContext(Dispatchers.IO) {
        val out = File(workDir, "$base.${c.url.hashCode().toUInt()}.part")
        var existing = if (out.exists()) out.length() else 0L
        val headers = if (existing > 0) mapOf("Range" to "bytes=$existing-") else emptyMap()
        http.client.newCall(http.request(c.url, c.referer, headers)).execute().use { resp ->
            if (resp.code == 416 && existing > 0) return@withContext out // ya estaba completo
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("Respuesta vacía")
            if (body.contentType()?.type == "text") throw IOException("El servidor devolvió una página, no un video")
            val append = resp.code == 206 && existing > 0
            if (!append) existing = 0
            val len = body.contentLength()
            val total = if (len > 0) len + existing else -1L
            var done = existing
            var lastTick = System.currentTimeMillis()
            var lastBytes = done
            val buf = ByteArray(128 * 1024)
            body.byteStream().use { input ->
                FileOutputStream(out, append).use { os ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        os.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastTick >= 500) {
                            currentCoroutineContext().ensureActive()
                            val speed = (done - lastBytes) * 1000 / (now - lastTick)
                            sink.update(done, total, speed)
                            lastTick = now
                            lastBytes = done
                        }
                    }
                }
            }
            sink.update(done, if (total > 0) total else done, 0)
        }
        if (out.length() < 100 * 1024) throw IOException("Archivo demasiado pequeño (¿enlace caducado?)")
        out
    }

    // ---------- HLS: segmentos en paralelo, AES-128, unión ----------
    private suspend fun downloadHls(
        c: MediaCandidate,
        base: String,
        quality: Int,
        workDir: File,
        sink: ProgressSink,
    ): File = withContext(Dispatchers.IO) {
        val headers = c.referer?.let { mapOf("Referer" to it) } ?: emptyMap()
        var url = c.url
        var pl = Hls.parse(http.getString(url, c.referer, allowWebFallback = false), url)
        if (pl.variants.isNotEmpty()) {
            url = Hls.pick(pl.variants, quality).url
            pl = Hls.parse(http.getString(url, c.referer, allowWebFallback = false), url)
        }
        if (pl.segments.isEmpty()) throw IOException("Lista HLS sin segmentos")

        val dir = File(workDir, "$base.${c.url.hashCode().toUInt()}.hls").apply { mkdirs() }
        val keys = ConcurrentHashMap<String, ByteArray>()
        val sem = Semaphore(6)
        val doneSegs = AtomicInteger(0)
        val bytes = AtomicLong(0)
        val count = pl.segments.size
        val startedAt = System.currentTimeMillis()

        suspend fun fetch(u: String): ByteArray {
            var last: Exception? = null
            repeat(3) {
                try {
                    http.client.newCall(http.request(u, c.referer, headers)).execute().use { r ->
                        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                        return r.body!!.bytes()
                    }
                } catch (ex: IOException) {
                    last = ex
                    kotlinx.coroutines.delay(400)
                }
            }
            throw last ?: IOException("Segmento no disponible")
        }

        coroutineScope {
            pl.segments.mapIndexed { i, seg ->
                async {
                    sem.withPermit {
                        val f = File(dir, "%06d.seg".format(i))
                        if (!f.exists() || f.length() == 0L) {
                            var data = fetch(seg.url)
                            if (seg.keyUri != null) {
                                val key = keys.getOrPut(seg.keyUri) { fetch(seg.keyUri) }
                                val iv = seg.iv ?: ByteArray(16).also { arr ->
                                    var s = seg.seq
                                    for (k in 15 downTo 8) { arr[k] = (s and 0xFF).toByte(); s = s shr 8 }
                                }
                                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
                                data = cipher.doFinal(data)
                            }
                            val tmp = File(dir, "%06d.tmp".format(i))
                            tmp.writeBytes(data)
                            tmp.renameTo(f)
                        }
                        bytes.addAndGet(f.length())
                        val d = doneSegs.incrementAndGet()
                        val b = bytes.get()
                        val est = b * count / d
                        val secs = ((System.currentTimeMillis() - startedAt) / 1000).coerceAtLeast(1)
                        sink.update(b, est, b / secs)
                    }
                }
            }.awaitAll()
        }

        val fmp4 = pl.initUrl != null
        val out = File(workDir, "$base.${c.url.hashCode().toUInt()}.${if (fmp4) "mp4" else "ts"}")
        out.outputStream().buffered(256 * 1024).use { os ->
            pl.initUrl?.let { os.write(fetch(it)) }
            for (i in 0 until count) {
                currentCoroutineContext().ensureActive()
                File(dir, "%06d.seg".format(i)).inputStream().use { it.copyTo(os, 256 * 1024) }
            }
        }
        dir.deleteRecursively()
        sink.update(out.length(), out.length(), 0)
        out
    }
}
