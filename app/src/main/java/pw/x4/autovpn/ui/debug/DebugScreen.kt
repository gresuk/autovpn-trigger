package pw.x4.autovpn.ui.debug

import android.content.Intent
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.x4.autovpn.service.AppMonitorService
import pw.x4.autovpn.service.WatchdogDiagnostics
import pw.x4.autovpn.ui.main.MainViewModel
import pw.x4.autovpn.util.VpnStateChecker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Діагностика VPN watchdog та ручне керування відновленням. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugScreen(viewModel: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var vpnActive by remember { mutableStateOf(VpnStateChecker.isVpnActive(context)) }
    var snapshot by remember { mutableStateOf(WatchdogDiagnostics.snapshot(context)) }

    fun refresh() {
        vpnActive = VpnStateChecker.isVpnActive(context)
        snapshot = WatchdogDiagnostics.snapshot(context)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }

    val watchdogAlive = snapshot.lastCheckAt > 0L &&
        System.currentTimeMillis() - snapshot.lastCheckAt < 75_000L

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Watchdog") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Стан системи", style = MaterialTheme.typography.titleMedium)
            InfoRow("Автоматизація", if (state.settings.automationEnabled) "Увімкнена" else "Вимкнена")
            InfoRow("Служба watchdog", if (!state.settings.automationEnabled) "Не запущена" else if (watchdogAlive) "Працює" else "Немає свіжого сигналу")
            InfoRow("VPN-тунель", if (vpnActive) "Підключено" else "Неактивний")
            InfoRow("VPN-застосунок", state.settings.vpnPackage ?: "Не вибрано")
            InfoRow("Остання перевірка", formatTime(snapshot.lastCheckAt))
            InfoRow("Останнє пробудження", formatTime(snapshot.lastWakeAt))
            InfoRow("Спроб відновлення", snapshot.recoveries.toString())

            HorizontalDivider()
            Text("Керування", style = MaterialTheme.typography.titleMedium)
            Button(
                onClick = {
                    val pkg = state.settings.vpnPackage
                    if (pkg == null) {
                        Toast.makeText(context, "Спочатку виберіть VPN-застосунок", Toast.LENGTH_SHORT).show()
                    } else {
                        ContextCompat.startForegroundService(
                            context,
                            Intent(context, AppMonitorService::class.java)
                                .setAction(AppMonitorService.ACTION_RECONNECT),
                        )
                        Toast.makeText(context, "Команду перезапуску надіслано", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Перезапустити HAPP") }

            OutlinedButton(
                onClick = {
                    ContextCompat.startForegroundService(
                        context,
                        Intent(context, AppMonitorService::class.java)
                            .setAction(AppMonitorService.ACTION_CHECK_NOW),
                    )
                    refresh()
                },
                enabled = state.settings.automationEnabled,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Перевірити VPN зараз") }

            OutlinedButton(onClick = { refresh() }, modifier = Modifier.fillMaxWidth()) {
                Text("Оновити показники")
            }

            HorizontalDivider()
            Text("Журнал подій", style = MaterialTheme.typography.titleMedium)
            if (snapshot.events.isEmpty()) {
                Text("Подій поки немає", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                snapshot.events.forEach { event ->
                    Text(event, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

private fun formatTime(timestamp: Long): String =
    if (timestamp <= 0L) "Ще не було"
    else SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date(timestamp))
