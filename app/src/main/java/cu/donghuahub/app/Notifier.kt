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

    private fun openIntent(ctx: Context, norm: String, code: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .putExtra(EXTRA_NORM, norm)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun openAppIntent(ctx: Context): PendingIntent =
        PendingIntent.getActivity(
            ctx, 1,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    fun newEpisode(ctx: Context, norm: String, title: String, number: Int, auto: Boolean) {
        if (!canNotify(ctx)) return
        val id = (norm + number).hashCode()
        val dl = PendingIntent.getBroadcast(
            ctx, id,
            Intent(ctx, NotificationActionReceiver::class.java)
                .setAction(NotificationActionReceiver.ACTION_DOWNLOAD)
                .putExtra(NotificationActionReceiver.EXTRA_NORM, norm)
                .putExtra(NotificationActionReceiver.EXTRA_NUMBER, number)
                .putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = openIntent(ctx, norm, id)
        val b = NotificationCompat.Builder(ctx, CH_NEW)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("$title – Episodio $number disponible")
            .setContentText(
                if (auto) "Descargando automáticamente (solo WiFi)"
                else "Descárgalo sin abrir la app o ábrelo",
            )
            .setAutoCancel(true)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        if (!auto) b.addAction(0, "Descargar", dl)
        b.addAction(0, "Abrir", open)
        NotificationManagerCompat.from(ctx).notify(id, b.build())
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
