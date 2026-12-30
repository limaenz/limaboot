package dev.lima.limaboot

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything outside the phone. The QA build replaces it with a simulated PC and simulated outlets. */
internal interface Grid {
    fun vpn(): Boolean
    suspend fun read(config: Map<Role, Access>, rooms: Map<String, String>, probeStream: Boolean,
                     onHost: (Host) -> Unit = {}): Snapshot
    suspend fun switch(ids: Map<String, String>, room: String, on: Boolean)
    suspend fun send(access: Access, host: Host, action: String, room: String)

    companion object {
        internal var create: (Application, Outlets) -> Grid = ::LiveGrid
    }
}

internal fun Context.vpnConnected(): Boolean {
    val network = getSystemService(ConnectivityManager::class.java) ?: return false
    return network.getNetworkCapabilities(network.activeNetwork)
        ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
}

/** Follows the VPN, so connecting or losing it updates the dashboard at once. Null until it changes. */
@Composable
internal fun vpnState(): Boolean? {
    val context = LocalContext.current
    var state by remember { mutableStateOf<Boolean?>(null) }
    DisposableEffect(context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        var last = context.vpnConnected()
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val callback = object : ConnectivityManager.NetworkCallback() {
            fun update(now: Boolean) { if (now != last) { last = now; state = now } }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                update(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
            override fun onLost(network: Network) = update(false)
        }
        val registered = runCatching { manager?.registerDefaultNetworkCallback(callback, main) }.isSuccess
        onDispose { if (registered) manager?.unregisterNetworkCallback(callback) }
    }
    return state
}

private class LiveGrid(private val context: Application, private val outlets: Outlets) : Grid {
    override fun vpn() = context.vpnConnected()

    override suspend fun read(config: Map<Role, Access>, rooms: Map<String, String>, probeStream: Boolean,
                              onHost: (Host) -> Unit) =
        Station.read(config, if (rooms.isEmpty()) null else ({ outlets.read(rooms) }), probeStream, onHost)

    // A write is never abandoned halfway, so it has no outer time limit.
    override suspend fun switch(ids: Map<String, String>, room: String, on: Boolean) =
        withContext(Dispatchers.IO) { outlets.switch(ids, room, on) }

    override suspend fun send(access: Access, host: Host, action: String, room: String) =
        Station.send(access, host, action, room)
}
