package pw.x4.autovpn.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.widget.Toast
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
import kotlinx.coroutines.withContext
import pw.x4.autovpn.AutoVpnApp
import pw.x4.autovpn.R
import pw.x4.autovpn.domain.model.AutomationSettings
import pw.x4.autovpn.ui.MainActivity
import pw.x4.autovpn.util.VpnStateMonitor

/**
 * Ядро автоматизации. Foreground-служба раз в POLL_INTERVAL_MS сверяет нужное состояние
 * VPN с фактическим (VpnStateMonitor, событийно) и при рассинхроне шлёт broadcast-тумблер.
 * Решение принимает чистый [AutomationDecider]. Тумблер инвертирует — после отправки
 * держим кулдаун, пока состояние не устаканится.
 */
class AppMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val container by lazy { (application as AutoVpnApp).container }
    private val vpnState by lazy { VpnStateMonitor(this) }

    private var ownsVpn = false       // VPN включили МЫ
    // Persist the trip/session across Android process kills during head-unit sleep.
    private var sessionArmed: Boolean
        get() = getSharedPreferences(SESSION_PREFS, MODE_PRIVATE)
            .getBoolean(SESSION_ARMED_KEY, false)
        set(value) {
            getSharedPreferences(SESSION_PREFS, MODE_PRIVATE)
                .edit().putBoolean(SESSION_ARMED_KEY, value).apply()
        }
    private var cooldownUntil = 0L
    private var monitoringStarted = false
    private var statusText = "Стежу за застосунками"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val fgsType =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), fgsType)
        vpnState.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // «Зупинити» из уведомления — выключаем автоматизацию и гасим службу.
            scope.launch {
                container.settingsRepository.setAutomationEnabled(false)
                sessionArmed = false
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RECONNECT) {
            // The helper is a manual action and must work even when automation is paused.
            scope.launch {
                val settings = container.settingsRepository.settings.first()
                reconnectFromShortcut(settings)
                if (settings.automationEnabled) {
                    startMonitoring()
                } else {
                    delay(2_000L)
                    stopSelf()
                }
            }
            return START_NOT_STICKY
        }
        startMonitoring()
        return START_STICKY
    }

    /**
     * The companion icon always means "restart VPN":
     * - if inactive, send the HAPP toggle once to connect;
     * - if active, toggle off, wait for HAPP to stop, then toggle on again.
     */
    private suspend fun reconnectFromShortcut(settings: AutomationSettings) {
        val vpnPackage = settings.vpnPackage
        if (vpnPackage == null) {
            updateNotification("Спочатку виберіть VPN-застосунок у AutoVPN")
            return
        }

        if (settings.automationEnabled) sessionArmed = true

        // Reserve the normal monitor cooldown for the whole forced restart so its
        // polling loop cannot race with the two inverse HAPP toggle broadcasts.
        val now = SystemClock.elapsedRealtime()
        val allowed = synchronized(this) {
            if (now < cooldownUntil) {
                false
            } else {
                cooldownUntil = now + TOGGLE_COOLDOWN_MS
                true
            }
        }
        if (!allowed) {
            updateNotification("VPN уже перемикається, зачекайте кілька секунд")
            return
        }

        if (vpnState.isActive) {
            updateNotification("Перезапускаю VPN: вимикаю…")
            container.broadcastVpnTrigger.sendToggle(vpnPackage, settings.toggleAction)
            delay(FORCE_RESTART_OFF_DELAY_MS)
            updateNotification("Перезапускаю VPN: підключаю…")
            container.broadcastVpnTrigger.sendToggle(vpnPackage, settings.toggleAction)
        } else {
            updateNotification("VPN неактивний: підключаю…")
            container.broadcastVpnTrigger.sendToggle(vpnPackage, settings.toggleAction)
        }

        ownsVpn = true
        updateNotification("Команду перезапуску VPN надіслано")
    }

    private fun startMonitoring() {
        if (monitoringStarted) return
        monitoringStarted = true
        scope.launch {
            while (isActive) {
                val settings = container.settingsRepository.settings.first()
                if (!settings.automationEnabled) {
                    sessionArmed = false
                    stopSelf()
                    break
                }
                evaluate(settings)
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private suspend fun evaluate(settings: AutomationSettings) {
        val vpnPackage = settings.vpnPackage ?: return
        // A fresh foreground event may be unavailable immediately after deep sleep.
        // Keep evaluating the saved session even when the current package is unknown.
        val current = container.foregroundAppDetector.currentForegroundPackage()
        val now = SystemClock.elapsedRealtime()
        if (now < cooldownUntil) return // после тумбла ждём, пока VPN переключится

        val vpnOn = vpnState.isActive
        if (!vpnOn) ownsVpn = false

        // A selected app arms the session. Afterwards VPN stays on in every app.
        // When Android drops the tunnel during sleep, this retries after wake.
        if (current != null && container.triggerRepository.isTriggerApp(current)) {
            sessionArmed = true
        }

        val action = when {
            current != null && isNeutral(current, vpnPackage) -> VpnAction.NONE
            sessionArmed && !vpnOn -> VpnAction.TURN_ON
            else -> VpnAction.NONE
        }
        when (action) {
            VpnAction.NONE -> Unit
            VpnAction.TURN_ON -> {
                sendToggle(vpnPackage, settings.toggleAction, now)
                ownsVpn = true
                updateNotification("VPN підключається")
            }
            VpnAction.TURN_OFF -> Unit // Session mode never turns VPN off automatically.
        }
    }

    private suspend fun sendToggle(vpnPackage: String, toggleAction: String, now: Long) {
        // The helper app and foreground monitor may request reconnect at the same time.
        // Reserve the toggle cooldown atomically so HAPP's inverse switch is sent only once.
        val allowed = synchronized(this) {
            if (now < cooldownUntil) {
                false
            } else {
                cooldownUntil = now + TOGGLE_COOLDOWN_MS
                true
            }
        }
        if (!allowed) return
        container.broadcastVpnTrigger.sendToggle(vpnPackage, toggleAction)
        toast("VPN: надсилаю команду")
    }

    /** Экраны, которые не должны влиять на состояние VPN. */
    private fun isNeutral(pkg: String, vpnPackage: String): Boolean =
        pkg == packageName || pkg == vpnPackage || pkg == SYSTEM_UI_PACKAGE

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Пользователь смахнул приложение из «Недавних» — агрессивные OEM валят службу.
        // Планируем рестарт через AlarmManager (foreground-service).
        val restart = PendingIntent.getForegroundService(
            this,
            REQ_RESTART,
            Intent(this, AppMonitorService::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        getSystemService(AlarmManager::class.java)
            ?.set(AlarmManager.RTC, System.currentTimeMillis() + RESTART_DELAY_MS, restart)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        vpnState.stop()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun toast(message: String) = withContext(Dispatchers.Main) {
        Toast.makeText(this@AppMonitorService, message, Toast.LENGTH_SHORT).show()
    }

    // ── Уведомление ────────────────────────────────────────────────────────────

    private fun updateNotification(status: String) {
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
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            REQ_STOP,
            Intent(this, AppMonitorService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title))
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
                    getString(R.string.notif_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "vpn_automation"
        private const val POLL_INTERVAL_MS = 1_500L
        private const val TOGGLE_COOLDOWN_MS = 8_000L
        private const val FORCE_RESTART_OFF_DELAY_MS = 1_500L
        private const val RESTART_DELAY_MS = 2_000L
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        private const val SESSION_PREFS = "autovpn_session"
        private const val SESSION_ARMED_KEY = "session_armed"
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
            context.getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(SESSION_ARMED_KEY, false).apply()
            context.stopService(Intent(context, AppMonitorService::class.java))
        }
    }
}
