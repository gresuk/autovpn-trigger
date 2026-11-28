package pw.x4.autovpn.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Запускає постійний VPN watchdog після повного завантаження Android. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            AppMonitorService.start(context)
        }
    }
}
