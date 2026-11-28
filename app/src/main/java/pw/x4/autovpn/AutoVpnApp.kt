package pw.x4.autovpn

import android.app.Application
import android.content.Context
import pw.x4.autovpn.data.installed.InstalledAppsProvider
import pw.x4.autovpn.data.local.settingsDataStore
import pw.x4.autovpn.data.repository.SettingsRepositoryImpl
import pw.x4.autovpn.data.update.UpdateManager
import pw.x4.autovpn.data.vpn.BroadcastVpnTrigger
import pw.x4.autovpn.domain.repository.SettingsRepository

/** Простий ручний DI: залежності створюються ліниво лише за потреби. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepositoryImpl(appContext.settingsDataStore)
    }
    val installedAppsProvider by lazy {
        InstalledAppsProvider(appContext.packageManager)
    }
    val broadcastVpnTrigger by lazy {
        BroadcastVpnTrigger(appContext)
    }
    val updateManager by lazy {
        UpdateManager(appContext)
    }
}

class AutoVpnApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
