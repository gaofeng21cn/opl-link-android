package cn.onepersonlab.opl.link.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

internal class NetworkObserver(context: Context, private val onChanged: () -> Unit) : Closeable {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val closed = AtomicBoolean(false)
    private var currentNetwork: Network? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (closed.get() || network == currentNetwork) return
            currentNetwork = network
            onChanged()
        }

        override fun onLost(network: Network) {
            if (!closed.get() && currentNetwork == network) currentNetwork = null
        }
    }

    private val registered = if (manager == null) false else try {
        // Ignore the initial callback when it confirms the default network already in use.
        currentNetwork = manager.activeNetwork
        manager.registerDefaultNetworkCallback(callback)
        true
    } catch (_: SecurityException) {
        false
    }

    override fun close() {
        if (closed.compareAndSet(false, true) && registered) {
            runCatching { manager?.unregisterNetworkCallback(callback) }
        }
    }
}
