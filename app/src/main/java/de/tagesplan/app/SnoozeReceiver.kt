package de.tagesplan.app

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** "+15 Min."-Schlummer-Button direkt in der Benachrichtigung. */
class SnoozeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AlarmScheduler.EXTRA_ID, -1)
        val r = Prefs.byId(context, id) ?: return
        AlarmScheduler.scheduleSnooze(context, r, 15)
        Prefs.addLog(context, "⏰", "${r.title} um 15 Min. verschoben")
        context.getSystemService(NotificationManager::class.java).cancel(id)
    }
}
