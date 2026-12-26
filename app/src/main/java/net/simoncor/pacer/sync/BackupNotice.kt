package net.simoncor.pacer.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import net.simoncor.pacer.MainActivity
import net.simoncor.pacer.R
import net.simoncor.pacer.settings.BackupProblem

/** Tells that the automatic backup stopped working: nobody looks in Settings for that. */
object BackupNotice {
    private const val CHANNEL = "backup"
    private const val ID = 20

    fun show(context: Context, problem: BackupProblem) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.auto_backup),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        val text = context.getString(problem.text)
        val open = PendingIntent.getActivity(
            context,
            ID,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_run)
                .setContentTitle(context.getString(R.string.auto_backup_stopped))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    fun cancel(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
}

val BackupProblem.text: Int
    get() = when (this) {
        BackupProblem.NO_FOLDER -> R.string.auto_backup_no_folder
        BackupProblem.FAILED -> R.string.auto_backup_failed
        BackupProblem.OTHER_APP -> R.string.auto_backup_failed_remote
    }
