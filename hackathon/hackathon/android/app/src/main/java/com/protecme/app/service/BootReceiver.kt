package com.protecme.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts background power-button protection after the device reboots. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val prefs = context.getSharedPreferences("protecme", Context.MODE_PRIVATE)
            val registered = prefs.getString("user", null) != null
            if (registered) {
                PowerButtonService.start(context)
            }
        }
    }
}
