package cu.donghuahub.app.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import cu.donghuahub.app.data.FollowDao
import cu.donghuahub.app.data.FollowEntity
import cu.donghuahub.app.data.Prefs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Programación de las revisiones:
 *  - AlarmManager exacto (setExactAndAllowWhileIdle) a la hora elegida de cada serie → lanza un Worker.
 *  - Reintentos cada X minutos durante Y horas si el capítulo todavía no aparece.
 *  - Una revisión periódica de respaldo cada 6 h para las series sin horario fijo.
 *  - Los Workers exigen WiFi (UNMETERED) si "solo WiFi" está activo, y batería no baja.
 */
@Singleton
class Scheduler @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val prefs: Prefs,
    private val followDao: FollowDao,
    private val episodeDao: cu.donghuahub.app.data.EpisodeDao,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val alarms get() = ctx.getSystemService(AlarmManager::class.java)

    fun canScheduleExact(): Boolean = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    // ---------- WorkManager ----------

    // Revisar si hay capítulos nuevos solo lee páginas web (consume muy poco): no exige WiFi.
    @Suppress("UNUSED_PARAMETER")
    private fun constraints(wifiOnly: Boolean) = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    fun ensurePeriodic() {
        scope.launch {
            val wifi = prefs.current().wifiOnly
            val req = PeriodicWorkRequestBuilder<CheckWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints(wifi))
                .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(ctx)
                .enqueueUniquePeriodicWork("periodic-check", ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }

    /** Lanza ya una revisión de una serie (o de todas si norm es null). */
    fun enqueueCheck(norm: String?, windowEnd: Long = 0L) {
        scope.launch {
            val wifi = prefs.current().wifiOnly
            val data = Data.Builder()
                .putString(CheckWorker.KEY_NORM, norm)
                .putLong(CheckWorker.KEY_WINDOW_END, windowEnd)
                .build()
            val req = OneTimeWorkRequestBuilder<CheckWorker>()
                .setConstraints(constraints(wifi))
                .setInputData(data)
                .build()
            WorkManager.getInstance(ctx)
                .enqueueUniqueWork("check-${norm ?: "all"}", ExistingWorkPolicy.REPLACE, req)
        }
    }

    // ---------- AlarmManager ----------

    private fun pending(norm: String, windowEnd: Long, flags: Int = PendingIntent.FLAG_IMMUTABLE): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java)
            .setAction("cu.donghuahub.app.CHECK")
            .putExtra(AlarmReceiver.EXTRA_NORM, norm)
            .putExtra(AlarmReceiver.EXTRA_WINDOW_END, windowEnd)
        return PendingIntent.getBroadcast(ctx, norm.hashCode(), i, flags or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun setAlarm(at: Long, pi: PendingIntent) {
        if (canScheduleExact()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    fun cancel(norm: String) {
        alarms.cancel(pending(norm, 0L))
    }

    /** Próxima hora de revisión según los días marcados (bit0 = lunes … bit6 = domingo). */
    fun nextTrigger(f: FollowEntity, from: Long = System.currentTimeMillis()): Long? {
        if (!f.enabled || f.daysMask == 0) return null
        for (offset in 0..7) {
            val c = Calendar.getInstance().apply {
                timeInMillis = from
                add(Calendar.DAY_OF_YEAR, offset)
                set(Calendar.HOUR_OF_DAY, f.hour)
                set(Calendar.MINUTE, f.minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val bit = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
            if (f.daysMask and (1 shl bit) != 0 && c.timeInMillis > from) return c.timeInMillis
        }
        return null
    }

    /**
     * Calcula automáticamente cuándo avisar: los días de la semana en que salieron los 3 últimos
     * capítulos (si no hay fechas: sábado a martes), a las 9 p. m., con reintentos cada 30 min durante 2 h.
     */
    suspend fun plan(stale: FollowEntity): FollowEntity? {
        val f = followDao.get(stale.norm) ?: return null // ya no la sigues (y evita pisar datos recientes)
        val eps = episodeDao.byNorm(f.norm).filter { !it.limited && it.dateMillis > 0 }
            .groupBy { it.number }.map { (n, l) -> n to l.maxOf { it.dateMillis } }
            .sortedByDescending { it.first }.take(3)
        var mask = 0
        for ((_, t) in eps) {
            val c = Calendar.getInstance().apply { timeInMillis = t }
            mask = mask or (1 shl ((c.get(Calendar.DAY_OF_WEEK) + 5) % 7)) // 0 = lunes … 6 = domingo
        }
        if (mask == 0) mask = (1 shl 5) or (1 shl 6) or 1 or (1 shl 1) // sáb, dom, lun, mar
        val p = f.copy(daysMask = mask, hour = 21, minute = 0, retryEveryMin = 30, retryHours = 2, mode = "ALERT")
        if (p != f) followDao.upsert(p)
        return p
    }

    /** Programa (o reprograma) la alarma de una serie seguida. */
    fun schedule(f: FollowEntity) {
        scope.launch {
            cancel(f.norm)
            if (!prefs.current().notifyNew) return@launch
            val p = plan(f) ?: return@launch
            val at = nextTrigger(p) ?: return@launch
            val windowEnd = at + p.retryHours * 3_600_000L
            setAlarm(at, pending(p.norm, windowEnd))
        }
    }

    /** Reintento dentro de la ventana de espera. */
    fun scheduleRetry(norm: String, at: Long, windowEnd: Long) {
        setAlarm(at, pending(norm, windowEnd))
    }

    /** Tras reiniciar el teléfono, actualizar la app o cambiar la hora. */
    fun rescheduleAll() {
        scope.launch {
            val on = prefs.current().notifyNew
            followDao.allOnce().forEach { if (on) schedule(it) else cancel(it.norm) }
        }
    }
}
