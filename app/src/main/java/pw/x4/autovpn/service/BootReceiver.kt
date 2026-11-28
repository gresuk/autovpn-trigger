package pw.x4.autovpn.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Starts monitoring after a real Android reboot.
 * A new boot begins a new driving session, so the saved VPN latch is cleared here.
 * Screen-off / deep-sleep does not send BOOT_COMPLETED and therefore keeps the session.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            context.getSharedPreferences("autovpn_session", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("session_armed", false)
                .apply()
            AppMonitorService.start(context)
        }
    }
}
