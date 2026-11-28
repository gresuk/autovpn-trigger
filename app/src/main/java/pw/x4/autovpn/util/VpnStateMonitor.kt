package pw.x4.autovpn.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.util.Collections

/** Tracks VPN transport networks and can synchronously refresh the current state. */
class VpnStateMonitor(context: Context) {

    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
    private val vpnNetworks = Collections.synchronizedSet(mutableSetOf<Network>())

    @Volatile
    var isActive: Boolean = false
        private set

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            vpnNetworks.add(network)
            isActive = vpnNetworks.isNotEmpty()
        }

        override fun onLost(network: Network) {
            vpnNetworks.remove(network)
            isActive = vpnNetworks.isNotEmpty()
        }
    }

    fun start() {
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { connectivityManager?.registerNetworkCallback(request, callback) }
        refresh()
    }

    /** Avoids a stale false state if a wake event arrives before callback replay. */
    fun refresh(): Boolean {
        val manager = connectivityManager ?: run {
            isActive = false
            return false
        }
        val activeNetworks: Set<Network> = runCatching {
            manager.allNetworks
                .filter { network ->
                    manager.getNetworkCapabilities(network)
                        ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                }
                .toSet()
        }.getOrDefault(emptySet())

        vpnNetworks.clear()
        vpnNetworks.addAll(activeNetworks)
        isActive = activeNetworks.isNotEmpty()
        return isActive
    }

    fun stop() {
        runCatching { connectivityManager?.unregisterNetworkCallback(callback) }
        vpnNetworks.clear()
        isActive = false
    }
}
