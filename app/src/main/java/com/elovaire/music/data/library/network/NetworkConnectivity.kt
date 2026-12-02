package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.LinkProperties
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

internal data class NetworkConnectivitySignal(
    val networkAvailable: Boolean,
    val networkBlocked: Boolean,
    val localNetworkAccessAllowed: Boolean,
    val defaultNetworkHandle: Long? = null,
    val transportMask: Int = 0,
    val routes: Set<String> = emptySet(),
    val transportKnown: Boolean = true,
    val routesKnown: Boolean = true,
)

internal data class NetworkConnectivityState(
    val networkAvailable: Boolean = false,
    val networkBlocked: Boolean = false,
    val localNetworkAccessAllowed: Boolean = true,
    val generation: Long = 0L,
    val defaultNetworkHandle: Long? = null,
    val transportMask: Int = 0,
    val routes: Set<String> = emptySet(),
    val transportKnown: Boolean = false,
    val routesKnown: Boolean = false,
)

internal object NetworkConnectivityReducer {
    fun reduce(
        current: NetworkConnectivityState,
        signal: NetworkConnectivitySignal,
    ): NetworkConnectivityState {
        val meaningfulChange = current.networkAvailable != signal.networkAvailable ||
            current.networkBlocked != signal.networkBlocked ||
            current.localNetworkAccessAllowed != signal.localNetworkAccessAllowed ||
            current.defaultNetworkHandle != signal.defaultNetworkHandle ||
            (current.transportKnown && signal.transportKnown && current.transportMask != signal.transportMask) ||
            (current.routesKnown && signal.routesKnown && current.routes != signal.routes)
        return NetworkConnectivityState(
            networkAvailable = signal.networkAvailable,
            networkBlocked = signal.networkBlocked,
            localNetworkAccessAllowed = signal.localNetworkAccessAllowed,
            generation = current.generation + if (meaningfulChange) 1L else 0L,
            defaultNetworkHandle = signal.defaultNetworkHandle,
            transportMask = signal.transportMask,
            routes = signal.routes,
            transportKnown = signal.transportKnown,
            routesKnown = signal.routesKnown,
        )
    }
}

internal class NetworkConnectivityObserver(
    context: Context,
    private val localNetworkAccessAllowed: () -> Boolean,
    private val onStateChanged: (NetworkConnectivityState) -> Unit,
) : Closeable {
    private val connectivityManager = context.applicationContext
        .getSystemService(ConnectivityManager::class.java)
    private val lifecycle = AtomicBoolean(false)
    private val lock = Any()
    private var defaultNetwork: Network? = null
    private var defaultNetworkBlocked = false
    private var transportMask = 0
    private var routes: Set<String> = emptySet()
    private var transportKnown = false
    private var routesKnown = false
    @Volatile
    private var state = NetworkConnectivityState()
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (!lifecycle.get()) return
            synchronized(lock) {
                if (defaultNetwork != network) {
                    defaultNetwork = network
                    defaultNetworkBlocked = false
                    transportMask = 0
                    routes = emptySet()
                    transportKnown = false
                    routesKnown = false
                }
            }
            publish()
        }

        override fun onLost(network: Network) {
            if (!lifecycle.get()) return
            synchronized(lock) {
                if (defaultNetwork == network) {
                    defaultNetwork = null
                    defaultNetworkBlocked = false
                    transportMask = 0
                    routes = emptySet()
                    transportKnown = false
                    routesKnown = false
                }
            }
            publish()
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (!lifecycle.get()) return
            synchronized(lock) {
                if (defaultNetwork == network) {
                    transportKnown = true
                    transportMask = listOf(
                        NetworkCapabilities.TRANSPORT_WIFI,
                        NetworkCapabilities.TRANSPORT_CELLULAR,
                        NetworkCapabilities.TRANSPORT_ETHERNET,
                        NetworkCapabilities.TRANSPORT_VPN,
                    ).fold(0) { mask, transport ->
                        if (capabilities.hasTransport(transport)) mask or (1 shl transport) else mask
                    }
                }
            }
            publish()
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            if (!lifecycle.get()) return
            synchronized(lock) {
                if (defaultNetwork == network) {
                    routesKnown = true
                    routes = linkProperties.routes.map { it.toString() }.toSet()
                }
            }
            publish()
        }

        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
            if (!lifecycle.get()) return
            synchronized(lock) {
                if (defaultNetwork == network) defaultNetworkBlocked = blocked
            }
            publish()
        }
    }

    @Suppress("SwallowedException")
    fun start() {
        if (!lifecycle.compareAndSet(false, true)) return
        try {
            connectivityManager?.registerDefaultNetworkCallback(callback)
            publish()
        } catch (failure: SecurityException) {
            lifecycle.set(false)
        } catch (failure: IllegalArgumentException) {
            lifecycle.set(false)
        }
    }

    fun syncPermission() {
        if (lifecycle.get()) publish()
    }

    fun currentState(): NetworkConnectivityState = state

    override fun close() {
        if (!lifecycle.compareAndSet(true, false)) return
        try {
            connectivityManager?.unregisterNetworkCallback(callback)
        } catch (_: IllegalArgumentException) {
            // The callback may already have been removed by the platform.
        } catch (_: SecurityException) {
            // Release must still clear local state if permission changed mid-lifecycle.
        }
        synchronized(lock) {
            defaultNetwork = null
            defaultNetworkBlocked = false
            transportMask = 0
            routes = emptySet()
            transportKnown = false
            routesKnown = false
        }
    }

    private fun publish() {
        val updated = synchronized(lock) {
            if (!lifecycle.get()) return
            val signal = NetworkConnectivitySignal(
                networkAvailable = defaultNetwork != null,
                networkBlocked = defaultNetworkBlocked,
                defaultNetworkHandle = defaultNetwork?.networkHandle,
                transportMask = transportMask,
                routes = routes,
                transportKnown = transportKnown,
                routesKnown = routesKnown,
                localNetworkAccessAllowed = localNetworkAccessAllowed(),
            )
            val next = NetworkConnectivityReducer.reduce(state, signal)
            if (next == state) return@synchronized null
            state = next
            next
        }
        updated?.let(onStateChanged)
    }
}
