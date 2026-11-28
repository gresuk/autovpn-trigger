package pw.x4.autovpn.trigger

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast

/**
 * A tiny launcher shortcut for head units without widgets.
 * It asks the main AutoVPN app to verify the tunnel and reconnect HAPP if needed.
 */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val installed = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(MAIN_PACKAGE, 0)
        }.isSuccess

        if (!installed) {
            Toast.makeText(this, "Спочатку встановіть основний AutoVPN", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val command = Intent(ACTION_RECONNECT).apply {
            component = ComponentName(MAIN_PACKAGE, RECEIVER_CLASS)
        }
        sendBroadcast(command)
        Toast.makeText(this, "Команду відновлення VPN надіслано", Toast.LENGTH_SHORT).show()
        finish()
    }

    private companion object {
        const val MAIN_PACKAGE = "pw.x4.autovpn"
        const val RECEIVER_CLASS = "pw.x4.autovpn.service.ReconnectReceiver"
        const val ACTION_RECONNECT = "pw.x4.autovpn.action.RECONNECT"
    }
}
