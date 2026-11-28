package pw.x4.autovpn.ui.main

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.x4.autovpn.domain.model.AppInfo
import pw.x4.autovpn.util.PermissionUtils

@Composable
fun HomeScreen(viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshPermissions() }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { viewModel.refreshPermissions() }
    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { viewModel.refreshPermissions() }

    var showVpnPicker by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Постійний VPN", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (state.settings.automationEnabled) "Watchdog працює у фоні" else "Watchdog вимкнений",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = state.settings.automationEnabled,
                onCheckedChange = viewModel::setAutomationEnabled,
            )
        }

        Text(
            "AutoVPN підтримує HAPP активним, відновлює з’єднання після втрати та примусово перезапускає його після пробудження магнітоли.",
            style = MaterialTheme.typography.bodyMedium,
        )

        HorizontalDivider()

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text("VPN-застосунок", style = MaterialTheme.typography.titleMedium)
                Text(
                    state.vpnAppLabel ?: state.settings.vpnPackage ?: "Не вибрано",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(onClick = { showVpnPicker = true }) { Text("Вибрати HAPP") }
        }

        if (!state.permissions.notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            PermissionCard(
                text = "Дозвольте сповіщення, щоб бачити стан watchdog.",
                actionLabel = "Дозволити",
                onAction = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
            )
        }

        if (!state.permissions.batteryUnrestricted) {
            PermissionCard(
                text = "Дозвольте AutoVPN працювати без оптимізації батареї. Це важливо для відновлення після глибокого сну.",
                actionLabel = "Дозволити",
                onAction = {
                    batteryLauncher.launch(PermissionUtils.requestIgnoreBatteryOptimizationsIntent(context))
                },
            )
        }

        HorizontalDivider()

        Text("Як це працює", style = MaterialTheme.typography.titleMedium)
        Text("• Перевірка стану VPN кожні 15 секунд")
        Text("• Автопідключення, якщо VPN зник")
        Text("• Перезапуск HAPP після пробудження")
        Text("• Жодного вимкнення VPN під час перемикання програм")
        Text(
            "Для найкращої роботи закріпіть AutoVPN у фонових процесах магнітоли та вимкніть для нього обмеження енергозбереження.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (showVpnPicker) {
        VpnPickerDialog(
            apps = state.apps,
            onSelect = {
                viewModel.selectVpn(it.packageName)
                showVpnPicker = false
            },
            onDismiss = { showVpnPicker = false },
        )
    }
}

@Composable
private fun PermissionCard(text: String, actionLabel: String, onAction: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Filled.Warning, contentDescription = null)
            Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
private fun VpnPickerDialog(apps: List<AppInfo>, onSelect: (AppInfo) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Виберіть VPN-застосунок") },
        text = {
            LazyColumn {
                items(apps, key = { it.packageName }) { app ->
                    TextButton(onClick = { onSelect(app) }, modifier = Modifier.fillMaxWidth()) {
                        Text(app.label, modifier = Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Скасувати") } },
    )
}
