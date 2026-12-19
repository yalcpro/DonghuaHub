package cu.donghuahub.app.download

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import cu.donghuahub.app.Notifier
import cu.donghuahub.app.data.Dl
import cu.donghuahub.app.data.DownloadDao
import cu.donghuahub.app.data.DownloadEntity
import cu.donghuahub.app.data.Prefs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cola de descargas. Respeta "solo WiFi" y el máximo de descargas simultáneas.
 * Las descargas viven en un servicio en primer plano mientras haya algo activo.
 */
@Singleton
class DownloadManager @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val dao: DownloadDao,
    private val engine: DownloadEngine,
    private val prefs: Prefs,
    private val net: NetworkMonitor,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val lock = Mutex()
    private var started = false

    /** Se llama una vez al iniciar la app (o al recibir una acción). */
    fun start() {
        if (started) return
        started = true
        scope.launch { dao.resetInterrupted() }
        // Cualquier cambio en la cola, en los ajustes o en la red reevalúa qué se descarga.
        combine(dao.observeAll(), prefs.settings, net.onWifi) { list, s, wifi -> Triple(list, s, wifi) }
            .distinctUntilChanged { a, b ->
                a.second == b.second && a.third == b.third &&
                    a.first.map { it.id to it.status } == b.first.map { it.id to it.status }
            }
            .onEach { (list, s, wifi) -> pump(list, s.wifiOnly, wifi, s.maxParallel, s.quality) }
            .launchIn(scope)
    }

    private suspend fun pump(list: List<DownloadEntity>, wifiOnly: Boolean, wifi: Boolean, maxPar: Int, quality: Int) =
        lock.withLock {
            val blocked = wifiOnly && !wifi
            if (blocked) {
                // Pausa lo que esté en curso y deja lo pendiente "esperando WiFi".
                list.filter { it.status in Dl.ACTIVE }.forEach { jobs.remove(it.id)?.cancel() }
                list.filter { it.status in Dl.ACTIVE || it.status == Dl.QUEUED }
                    .forEach { dao.setStatus(it.id, Dl.WAITING_WIFI) }
            } else {
                dao.wakeWaiting()
            }
            val active = list.count { it.status in Dl.ACTIVE && jobs.containsKey(it.id) }
            if (!blocked) {
                val free = (maxPar - active).coerceAtLeast(0)
                list.filter { it.status == Dl.QUEUED || it.status == Dl.WAITING_WIFI }
                    .sortedBy { it.createdAt }
                    .take(free)
                    .forEach { launchJob(it, quality) }
            }
            val anyWork = list.any { it.status in Dl.ACTIVE || it.status in Dl.PENDING }
            if (anyWork) ensureService() else stopService()
        }

    private fun launchJob(e: DownloadEntity, quality: Int) {
        if (jobs.containsKey(e.id)) return
        val job = scope.launch {
            try {
                dao.setStatus(e.id, if (e.urlsJson.contains("\"_media\"")) Dl.DOWNLOADING else Dl.RESOLVING)
                val uri = engine.run(
                    e, quality,
                    setStatus = { dao.setStatus(e.id, it) },
                    sink = { done, total, speed ->
                        val p = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
                        dao.setProgress(e.id, p, done, total, speed)
                    },
                )
                dao.setDone(e.id, uri, Storage.sizeOf(ctx, uri))
                Notifier.downloadDone(ctx, e.norm, e.serieTitle, e.number)
            } catch (c: CancellationException) {
                // pausa / cancelación: el estado lo fija quien canceló
            } catch (ex: Exception) {
                dao.setStatus(e.id, Dl.FAILED, ex.message ?: "Error desconocido")
            } finally {
                jobs.remove(e.id)
            }
        }
        jobs[e.id] = job
    }

    // ---------- API pública ----------

    suspend fun enqueue(
        norm: String,
        serieTitle: String,
        cover: String?,
        number: Int,
        urls: Map<String, String>,
    ): Boolean {
        val id = "$norm#$number"
        val existing = dao.get(id)
        if (existing != null && existing.status != Dl.FAILED) return false // evita duplicados
        if (existing?.outputUri != null) Storage.deleteOutput(ctx, existing.outputUri)
        val json = JSONObject().also { o -> urls.forEach { (k, v) -> o.put(k, v) } }.toString()
        dao.upsert(
            DownloadEntity(
                id = id, norm = norm, serieTitle = serieTitle, cover = cover,
                number = number, urlsJson = json, status = Dl.QUEUED,
            ),
        )
        start()
        return true
    }

    suspend fun pause(id: String) {
        jobs.remove(id)?.cancel()
        dao.setStatus(id, Dl.PAUSED)
    }

    suspend fun resume(id: String) {
        dao.setStatus(id, Dl.QUEUED)
        start()
    }

    suspend fun retry(id: String) = resume(id)

    suspend fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        val e = dao.get(id)
        dao.delete(id)
        Storage.cleanTemp(ctx, Storage.safe(id.replace('#', '_')))
        if (e != null && e.status == Dl.DONE) Storage.deleteOutput(ctx, e.outputUri)
    }

    suspend fun deleteFile(id: String) {
        val e = dao.get(id)
        Storage.deleteOutput(ctx, e?.outputUri)
        dao.delete(id)
    }

    private fun ensureService() {
        // Android 12+ no permite iniciar un servicio en primer plano desde segundo plano en
        // algunos casos (p. ej. un Worker). Si falla, la descarga sigue en el proceso de la app.
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
        } catch (e: Exception) {
            // sin notificación de progreso en este caso
        }
    }

    private fun stopService() {
        ctx.stopService(Intent(ctx, DownloadService::class.java))
    }
}
