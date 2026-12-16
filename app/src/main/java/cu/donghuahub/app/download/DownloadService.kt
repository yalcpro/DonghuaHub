package cu.donghuahub.app.download

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import cu.donghuahub.app.Notifier
import cu.donghuahub.app.R
import cu.donghuahub.app.data.Dl
import cu.donghuahub.app.data.DownloadDao
import cu.donghuahub.app.data.DownloadEntity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject

/** Servicio en primer plano con la notificación de progreso. Mantiene viva la app mientras se descarga. */
@AndroidEntryPoint
class DownloadService : Service() {
    @Inject lateinit var dao: DownloadDao

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        val n = build(emptyList())
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, n)
        }
        dao.observeAll().onEach { list ->
            val nm = getSystemService(android.app.NotificationManager::class.java)
            nm.notify(NOTIF_ID, build(list))
        }.launchIn(scope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun build(list: List<DownloadEntity>): Notification {
        val active = list.filter { it.status in Dl.ACTIVE }
        val pending = list.count { it.status in Dl.PENDING }
        val b = NotificationCompat.Builder(this, Notifier.CH_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(Notifier.openAppIntent(this))
        when {
            active.isNotEmpty() -> {
                val e = active.first()
                val pct = (e.progress * 100).toInt()
                val extra = if (active.size > 1) " (+${active.size - 1})" else ""
                b.setContentTitle("${e.serieTitle} – Ep ${e.number}$extra")
                when (e.status) {
                    Dl.RESOLVING -> b.setContentText("Buscando el video…").setProgress(0, 0, true)
                    Dl.MERGING -> b.setContentText("Preparando el archivo…").setProgress(0, 0, true)
                    else -> b.setContentText("$pct% · ${speed(e.speed)}" + if (pending > 0) " · $pending en cola" else "")
                        .setProgress(100, pct, e.bytesTotal <= 0)
                }
            }
            pending > 0 -> {
                val waiting = list.any { it.status == Dl.WAITING_WIFI }
                b.setContentTitle("Descargas en espera")
                    .setContentText(if (waiting) "Esperando WiFi ($pending)" else "$pending en cola")
            }
            else -> b.setContentTitle("DonghuaHub").setContentText("Sin descargas activas")
        }
        return b.build()
    }

    private fun speed(bps: Long): String = when {
        bps <= 0 -> "—"
        bps > 1_000_000 -> "%.1f MB/s".format(bps / 1_000_000.0)
        else -> "${bps / 1000} KB/s"
    }

    companion object {
        const val NOTIF_ID = 4101
    }
}
