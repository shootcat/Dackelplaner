package de.tagesplan.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.ZonedDateTime

object AlarmScheduler {
    const val EXTRA_ID = "reminder_id"
    const val EXTRA_IS_SNOOZE = "is_snooze"

    fun scheduleAll(ctx: Context) {
        Prefs.ensureInitialized(ctx)
        Prefs.getReminders(ctx).forEach { r ->
            if (Prefs.isEnabled(ctx, r.id)) schedule(ctx, r) else cancelById(ctx, r.id)
        }
    }

    fun schedule(ctx: Context, r: Reminder) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val trigger = nextTrigger(r)
        val pi = regularPendingIntent(ctx, r.id)
        setAlarm(am, trigger, pi)
    }

    /** Einmalige Schlummer-Erinnerung in X Minuten (lässt den regulären Tagesplan unberührt). */
    fun scheduleSnooze(ctx: Context, r: Reminder, minutes: Int) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val trigger = System.currentTimeMillis() + minutes * 60_000L
        val pi = snoozePendingIntent(ctx, r.id)
        setAlarm(am, trigger, pi)
    }

    fun cancel(ctx: Context, r: Reminder) {
        cancelById(ctx, r.id)
    }

    fun cancelById(ctx: Context, id: Int) {
        ctx.getSystemService(AlarmManager::class.java).cancel(regularPendingIntent(ctx, id))
    }

    fun cancelSnoozeById(ctx: Context, id: Int) {
        ctx.getSystemService(AlarmManager::class.java).cancel(snoozePendingIntent(ctx, id))
    }

    private fun setAlarm(am: AlarmManager, trigger: Long, pi: PendingIntent) {
        val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exactAllowed) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
        }
    }

    /** Nächster Zeitpunkt (heute oder morgen), berücksichtigt Sommer- und Winterzeit. */
    private fun nextTrigger(r: Reminder): Long {
        val now = ZonedDateTime.now()
        var t = now.withHour(r.hour).withMinute(r.minute).withSecond(0).withNano(0)
        if (!t.isAfter(now)) t = t.plusDays(1)
        return t.toInstant().toEpochMilli()
    }

    private fun regularPendingIntent(ctx: Context, id: Int): PendingIntent {
        val intent = Intent(ctx, ReminderReceiver::class.java)
            .setAction("de.tagesplan.app.REMINDER_$id")
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_IS_SNOOZE, false)
        return PendingIntent.getBroadcast(
            ctx, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun snoozePendingIntent(ctx: Context, id: Int): PendingIntent {
        val intent = Intent(ctx, ReminderReceiver::class.java)
            .setAction("de.tagesplan.app.SNOOZE_$id")
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_IS_SNOOZE, true)
        return PendingIntent.getBroadcast(
            ctx, 20000 + id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
