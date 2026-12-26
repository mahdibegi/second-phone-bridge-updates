package com.secondphonebridge.companion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** Restarts the companion after a reboot or an update, so the BLE bridge comes back up. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val restart = Intent(context, BridgeService::class.java)
        try {
            // Both broadcasts are on Android's foreground-service start exemption list.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(restart)
            } else {
                @Suppress("DEPRECATION")
                context.startService(restart)
            }
        } catch (_: Exception) {
            // A restrictive ROM may refuse the start while the app was never opened since
            // boot; the service comes back the next time the user opens the companion.
        }
    }
}
