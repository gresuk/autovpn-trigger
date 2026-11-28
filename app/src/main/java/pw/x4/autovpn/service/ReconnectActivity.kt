package pw.x4.autovpn.service

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.core.content.ContextCompat

/**
 * Transparent entry point called by the companion launcher.
 * A user-launched Activity can safely start the foreground service.
 */
class ReconnectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == AppMonitorService.ACTION_RECONNECT) {
            val serviceIntent = Intent(this, AppMonitorService::class.java)
                .setAction(AppMonitorService.ACTION_RECONNECT)
            ContextCompat.startForegroundService(this, serviceIntent)
        }
        finish()
    }
}
