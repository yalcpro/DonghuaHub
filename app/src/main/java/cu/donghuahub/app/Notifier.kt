package cu.donghuahub.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cu.donghuahub.app.work.NotificationActionReceiver

object Notifier {
    const val CH_DOWNLOADS = "downloads"
    const val CH_NEW = "new_episodes"
    const val EXTRA_NORM = "open_norm"
    const val EXTRA_EPISODE = "open_episode"
    const val EXTRA_SNIFF = "open_sniff"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_DOWNLOADS, "Descargas", NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_NEW, "Capítulos nuevos", NotificationManager.IMPORTANCE_HIGH),
        )
    }

    fun canNotify(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun openIntent(ctx: Context, norm: String, code: Int, episode: Int = -1, sniff: Boolean = false): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .putExtra(EXTRA_NORM, norm)
            .putExtra(EXTRA_EPISODE, episode)
            .putExtra(EXTRA_SNIFF, sniff)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun openAppIntent(ctx: Context): PendingIntent =
        PendingIntent.getActivity(
            ctx, 1,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** "Hay un capítulo nuevo, ¿quieres descargarlo?" → lleva directo al capítulo. */
    fun newEpisode(ctx: Context, norm: String, title: String, number: Int) {
        if (!canNotify(ctx)) return
        val id = (norm + number).hashCode()
        val open = openIntent(ctx, norm, id, number)
        val dl = openIntent(ctx, norm, id + 1, number, sniff = true)
        val n = NotificationCompat.Builder(ctx, CH_NEW)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("$title – Episodio $number disponible")
            .setContentText("Hay un capítulo nuevo. ¿Quieres descargarlo?")
            .setAutoCancel(true)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, "Descargar", dl)
            .addAction(0, "Ver capítulo", open)
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }

    fun downloadDone(ctx: Context, norm: String, title: String, number: Int) {
        if (!canNotify(ctx)) return
        val id = ("done$norm$number").hashCode()
        val n = NotificationCompat.Builder(ctx, CH_NEW)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Descarga completa")
            .setContentText("$title – Episodio $number")
            .setAutoCancel(true)
            .setContentIntent(openIntent(ctx, norm, id))
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }
}
