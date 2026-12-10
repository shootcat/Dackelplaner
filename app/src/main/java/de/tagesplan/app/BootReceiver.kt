package de.tagesplan.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Plant nach Neustart, Update oder Zeit- und Zeitzonenänderung alle Erinnerungen neu. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AlarmScheduler.scheduleAll(context)
    }
}
