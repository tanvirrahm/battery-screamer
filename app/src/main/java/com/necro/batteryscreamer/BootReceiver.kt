package com.necro.batteryscreamer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the watcher after a reboot if it was on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (ScreamService.prefs(context).getBoolean(ScreamService.KEY_ENABLED, false)) {
            ScreamService.start(context)
        }
    }
}
