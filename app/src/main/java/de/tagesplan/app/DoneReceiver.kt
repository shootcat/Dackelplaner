package de.tagesplan.app

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** "Erledigt"-Button direkt in der Benachrichtigung. */
class DoneReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AlarmScheduler.EXTRA_ID, -1)
        if (Prefs.byId(context, id) == null) return
        Prefs.setDone(context, id, true)
        AlarmScheduler.cancelSnoozeById(context, id)
        context.getSystemService(NotificationManager::class.java).cancel(id)
    }
}
