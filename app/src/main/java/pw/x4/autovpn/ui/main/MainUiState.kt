package pw.x4.autovpn.ui.main

import pw.x4.autovpn.domain.model.AppInfo
import pw.x4.autovpn.domain.model.AutomationSettings

/** Стан дозволів, потрібних для постійної фонової роботи. */
data class PermissionState(
    val notifications: Boolean = false,
    val batteryUnrestricted: Boolean = true,
)

/** Стан головного екрана постійного VPN watchdog. */
data class MainUiState(
    val apps: List<AppInfo> = emptyList(),
    val settings: AutomationSettings = AutomationSettings(),
    val vpnAppLabel: String? = null,
    val permissions: PermissionState = PermissionState(),
)
