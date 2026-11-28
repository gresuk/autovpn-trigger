package pw.x4.autovpn.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * Receives an explicit launch request from AutoVPN Trigger.
 * The service verifies the VPN state before sending HAPP's toggle broadcast.
 */
class ReconnectReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != AppMonitorService.ACTION_RECONNECT) return
        val serviceIntent = Intent(context, AppMonitorService::class.java)
            .setAction(AppMonitorService.ACTION_RECONNECT)
        ContextCompat.startForegroundService(context, serviceIntent)
    }
}
