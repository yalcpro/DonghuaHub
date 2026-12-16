package cu.donghuahub.app.work

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cu.donghuahub.app.data.Repository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Se dispara a la hora exacta de una serie y lanza la revisión. */
@AndroidEntryPoint
class AlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var scheduler: Scheduler

    override fun onReceive(context: Context, intent: Intent) {
        val norm = intent.getStringExtra(EXTRA_NORM) ?: return
        val windowEnd = intent.getLongExtra(EXTRA_WINDOW_END, 0L)
        scheduler.enqueueCheck(norm, windowEnd)
    }

    companion object {
        const val EXTRA_NORM = "norm"
        const val EXTRA_WINDOW_END = "window_end"
    }
}

/** Reprograma las alarmas tras reiniciar el teléfono o actualizar la app. */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {
    @Inject lateinit var scheduler: Scheduler

    override fun onReceive(context: Context, intent: Intent) {
        scheduler.ensurePeriodic()
        scheduler.rescheduleAll()
    }
}

/** Botón "Descargar" de la notificación: baja el capítulo sin abrir la app. */
@AndroidEntryPoint
class NotificationActionReceiver : BroadcastReceiver() {
    @Inject lateinit var repo: Repository

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DOWNLOAD) return
        val norm = intent.getStringExtra(EXTRA_NORM) ?: return
        val number = intent.getIntExtra(EXTRA_NUMBER, -1)
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, 0)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                repo.download(norm, number)
                context.getSystemService(NotificationManager::class.java).cancel(notifId)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_DOWNLOAD = "cu.donghuahub.app.ACTION_DOWNLOAD"
        const val EXTRA_NORM = "norm"
        const val EXTRA_NUMBER = "number"
        const val EXTRA_NOTIF_ID = "notif_id"
    }
}
