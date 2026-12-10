package de.tagesplan.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AlarmScheduler.EXTRA_ID, -1)
        val isSnooze = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_SNOOZE, false)
        val r = Prefs.byId(context, id) ?: return

        if (isSnooze) {
            if (!Prefs.isDone(context, id)) {
                Notifier.show(context, r, withActions = true, isSnooze = true)
            }
            return
        }

        // Regulärer Tagesalarm: nur benachrichtigen, wenn aktiv und noch offen
        if (Prefs.isEnabled(context, id) && !Prefs.isDone(context, id)) {
            Notifier.show(context, r, withActions = true, isSnooze = false)
        }
        if (Prefs.isEnabled(context, id)) {
            AlarmScheduler.schedule(context, r)
        }
    }
}
