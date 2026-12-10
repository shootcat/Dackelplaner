package de.tagesplan.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build

object Notifier {
    private const val CHANNEL_ID = "tagesplan"

    fun createChannel(ctx: Context) {
        val ch = NotificationChannel(
            CHANNEL_ID, "DackelPlaner Erinnerungen", NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Tägliche Erinnerungen aus dem DackelPlaner"
            enableVibration(true)
        }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    fun hasPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun show(ctx: Context, r: Reminder, withActions: Boolean = true, isSnooze: Boolean = false) {
        if (!hasPermission(ctx)) return
        createChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val prefix = if (isSnooze) "⏰ Nochmal: " else ""
        val body = buildString {
            append(r.text)
            if (r.note.isNotEmpty() && !r.text.contains(r.note)) {
                append(" · ")
                append(r.note)
            }
        }
        val b = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(r.color)
            .setContentTitle("$prefix${r.emoji} ${r.timeLabel} · ${r.title}")
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)

        if (withActions) {
            val donePi = PendingIntent.getBroadcast(
                ctx, 1000 + r.id,
                Intent(ctx, DoneReceiver::class.java)
                    .setAction("de.tagesplan.app.DONE_${r.id}")
                    .putExtra(AlarmScheduler.EXTRA_ID, r.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(ctx, R.drawable.ic_check), "✓ Erledigt", donePi
                ).build()
            )

            val snoozePi = PendingIntent.getBroadcast(
                ctx, 3000 + r.id,
                Intent(ctx, SnoozeReceiver::class.java)
                    .setAction("de.tagesplan.app.SNOOZE_ACT_${r.id}")
                    .putExtra(AlarmScheduler.EXTRA_ID, r.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(ctx, R.drawable.ic_snooze), "+15 Min.", snoozePi
                ).build()
            )
        }
        ctx.getSystemService(NotificationManager::class.java).notify(r.id, b.build())
    }
}
