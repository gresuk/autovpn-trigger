package pw.x4.autovpn.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pw.x4.autovpn.AutoVpnApp
import pw.x4.autovpn.R
import pw.x4.autovpn.domain.model.AutomationSettings
import pw.x4.autovpn.ui.MainActivity
import pw.x4.autovpn.util.VpnStateMonitor

/**
 * Постійний VPN watchdog.
 *
 * - Після старту та кожні 15 секунд підключає HAPP, якщо VPN відсутній.
 * - Після пробудження примусово перезапускає HAPP (off -> on).
 * - Ніколи не вимикає VPN у звичайному циклі.
 */
class AppMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val container by lazy { (application as AutoVpnApp).container }
    private val vpnState by lazy { VpnStateMonitor(this) }

    private var cooldownUntil = 0L
    private var lastWakeRestartAt = 0L
    private var monitoringStarted = false
    private var receiverRegistered = false
    private var statusText = "Готую watchdog VPN"

    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_ON ||
                intent.action == Intent.ACTION_USER_PRESENT ||
                intent.action == Intent.ACTION_DREAMING_STOPPED
            ) {
                scope.launch {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastWakeRestartAt < WAKE_DEBOUNCE_MS) return@launch
                    lastWakeRestartAt = now
                    val settings = container.settingsRepository.settings.first()
                    if (settings.automationEnabled) {
                        forceRestartAfterWake(settings)
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val fgsType =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), fgsType)
        vpnState.start()
        registerWakeReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                scope.launch {
                    container.settingsRepository.setAutomationEnabled(false)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_RECONNECT -> {
                scope.launch {
                    val settings = container.settingsRepository.settings.first()
                    if (settings.vpnPackage == null) {
                        updateNotification("Спочатку виберіть HAPP у AutoVPN")
                    } else {
                        forceRestartAfterWake(settings)
                    }
                    if (settings.automationEnabled) startMonitoring() else {
                        delay(2_000L)
                        stopSelf()
                    }
                }
                return START_STICKY
            }
            else -> {
                startMonitoring()
                return START_STICKY
            }
        }
    }

    private fun registerWakeReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_DREAMING_STOPPED)
        }
        ContextCompat.registerReceiver(
            this,
            wakeReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        receiverRegistered = true
    }

    private fun startMonitoring() {
        if (monitoringStarted) return
        monitoringStarted = true
        scope.launch {
            // Даємо ConnectivityManager час повідомити про вже активний VPN.
            delay(2_000L)
            while (isActive) {
                val settings = container.settingsRepository.settings.first()
                if (!settings.automationEnabled) {
                    stopSelf()
                    break
                }
                ensureConnected(settings)
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    /** Звичайний watchdog: тільки підключає, ніколи не перемикає активний VPN. */
    private fun ensureConnected(settings: AutomationSettings) {
        val vpnPackage = settings.vpnPackage
        if (vpnPackage == null) {
            updateNotification("Виберіть HAPP у налаштуваннях AutoVPN")
            return
        }

        vpnState.refresh()
        val now = SystemClock.elapsedRealtime()
        if (!reserveCooldown(now)) return

        if (vpnState.isActive) {
            updateNotification("Watchdog активний · VPN підключено")
            return
        }

        container.broadcastVpnTrigger.sendToggle(vpnPackage, settings.toggleAction)
        updateNotification("VPN втрачено · надсилаю команду підключення")
    }

    /**
     * Після пробудження перезапускаємо тунель, навіть якщо Android досі показує VPN активним.
     * HAPP використовує toggle broadcast: активний VPN = off, пауза, on; неактивний = on.
     */
    private suspend fun forceRestartAfterWake(settings: AutomationSettings) {
        val vpnPackage = settings.vpnPackage ?: run {
            updateNotification("Виберіть HAPP у налаштуваннях AutoVPN")
            return
        }

        vpnState.refresh()
        val now = SystemClock.elapsedRealtime()
        if (!reserveCooldown(now)) {
            updateNotification("VPN щойно перемикався · перевірю трохи пізніше")
            return
        }

        if (vpnState.isActive) {
            updateNotification("Пробудження · перезапускаю HAPP")
            container.broadcastVpnTrigger.sendToggle(vpnPackage, settings.toggleAction)
            delay(FORCE_RESTART_OFF_DELAY_MS)
            container.broadcastVpnTrigger.sendToggle(vpnPackage, settings.toggleAction)
        } else {
            updateNotification("Пробудження · відновлюю VPN")
            container.broadcastVpnTrigger.sendToggle(vpnPackage, settings.toggleAction)
        }
        updateNotification("Watchdog активний · команда відновлення надіслана")
    }

    private fun reserveCooldown(now: Long): Boolean = synchronized(this) {
        if (now < cooldownUntil) {
            false
        } else {
            cooldownUntil = now + TOGGLE_COOLDOWN_MS
            true
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Додаткова страховка для прошивок, які зупиняють сервіс після закриття UI.
        val restart = PendingIntent.getForegroundService(
            this,
            REQ_RESTART,
            Intent(this, AppMonitorService::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        getSystemService(AlarmManager::class.java)
            ?.set(AlarmManager.RTC, System.currentTimeMillis() + RESTART_DELAY_MS, restart)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(wakeReceiver) }
            receiverRegistered = false
        }
        vpnState.stop()
        scope.cancel()
        super.onDestroy()
    }

    private fun updateNotification(status: String) {
        if (statusText == status) return
        statusText = status
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        ensureChannel()
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            REQ_STOP,
            Intent(this, AppMonitorService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AutoVPN · Watchdog")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setContentIntent(openApp)
            .addAction(0, "Зупинити", stop)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Постійний VPN watchdog",
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "vpn_watchdog"
        private const val POLL_INTERVAL_MS = 15_000L
        private const val TOGGLE_COOLDOWN_MS = 8_000L
        private const val FORCE_RESTART_OFF_DELAY_MS = 1_500L
        private const val WAKE_DEBOUNCE_MS = 15_000L
        private const val RESTART_DELAY_MS = 2_000L
        private const val REQ_STOP = 2
        private const val REQ_RESTART = 3

        const val ACTION_STOP = "pw.x4.autovpn.action.STOP"
        const val ACTION_RECONNECT = "pw.x4.autovpn.action.RECONNECT"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AppMonitorService::class.java),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AppMonitorService::class.java))
        }
    }
}
