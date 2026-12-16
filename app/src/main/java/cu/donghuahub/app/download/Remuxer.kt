package cu.donghuahub.app.download

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume

/** Convierte el MPEG-TS descargado (HLS) a un MP4 real sin recodificar. */
object Remuxer {
    suspend fun tsToMp4(ctx: Context, ts: File, out: File): Boolean =
        withTimeoutOrNull(15 * 60_000L) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<Boolean> { cont ->
                    try {
                        val transformer = Transformer.Builder(ctx)
                            .addListener(object : Transformer.Listener {
                                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                    if (cont.isActive) cont.resume(true)
                                }

                                override fun onError(
                                    composition: Composition,
                                    exportResult: ExportResult,
                                    exportException: ExportException,
                                ) {
                                    if (cont.isActive) cont.resume(false)
                                }
                            })
                            .build()
                        cont.invokeOnCancellation {
                            Handler(Looper.getMainLooper()).post { runCatching { transformer.cancel() } }
                        }
                        transformer.start(MediaItem.fromUri(Uri.fromFile(ts)), out.absolutePath)
                    } catch (e: Exception) {
                        if (cont.isActive) cont.resume(false)
                    }
                }
            }
        } ?: false
}
