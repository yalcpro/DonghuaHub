package cu.donghuahub.app.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import cu.donghuahub.app.Notifier
import cu.donghuahub.app.data.FollowMode
import cu.donghuahub.app.data.Repository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Revisa si hay capítulos nuevos: avisa y, si la serie está en modo automático, los descarga. */
@HiltWorker
class CheckWorker @AssistedInject constructor(
    @Assisted ctx: Context,
    @Assisted params: WorkerParameters,
    private val repo: Repository,
    private val scheduler: Scheduler,
) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val norm = inputData.getString(KEY_NORM)
        val windowEnd = inputData.getLong(KEY_WINDOW_END, 0L)

        val targets = if (norm != null) listOfNotNull(repo.follow(norm)) else repo.follows()
        for (f in targets.filter { it.enabled }) {
            val (newEps, _) = try {
                repo.checkFollow(f)
            } catch (e: Exception) {
                emptyList<Int>() to listOf(e.message ?: "error")
            }
            val auto = f.mode == FollowMode.AUTO

            // Avisa de cada capítulo nuevo (máx. 5 notificaciones por serie para no saturar).
            for (n in newEps.takeLast(5)) {
                if (auto) repo.download(f.norm, n)
                Notifier.newEpisode(applicationContext, f.norm, f.title, n, auto)
            }
            if (auto && newEps.size > 5) newEps.dropLast(5).forEach { repo.download(f.norm, it) }

            // Si la revisión vino de una alarma: reintentar o pasar a la siguiente fecha.
            if (norm != null) {
                val now = System.currentTimeMillis()
                val retryAt = now + f.retryEveryMin.coerceAtLeast(5) * 60_000L
                if (newEps.isEmpty() && windowEnd > 0 && retryAt <= windowEnd) {
                    scheduler.scheduleRetry(f.norm, retryAt, windowEnd)
                } else {
                    scheduler.schedule(f)
                }
            }
        }
        return Result.success()
    }

    companion object {
        const val KEY_NORM = "norm"
        const val KEY_WINDOW_END = "window_end"
    }
}
