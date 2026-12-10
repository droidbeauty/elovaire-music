package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import elovaire.music.droidbeauty.app.core.hasLocalNetworkPermission
import elovaire.music.droidbeauty.app.core.hostAddressesCompat
import elovaire.music.droidbeauty.app.core.resolveServiceCompat
import java.io.Closeable
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.ArrayDeque
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

internal data class DiscoveredNetworkService(val name: String, val server: String)

/** A short-lived, user-initiated discovery session. No credentials are sent to advertisements. */
internal class NetworkServiceDiscovery(context: Context) {
    private val appContext = context.applicationContext

    @OptIn(ExperimentalCoroutinesApi::class)
    fun discover(protocol: NetworkLibraryProtocol): Flow<List<DiscoveredNetworkService>> =
        if (protocol == NetworkLibraryProtocol.Jellyfin) discoverJellyfinServices(appContext) else discoverNsd(protocol)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun discoverNsd(protocol: NetworkLibraryProtocol): Flow<List<DiscoveredNetworkService>> = callbackFlow {
        if (!appContext.hasLocalNetworkPermission()) throw NetworkLocalNetworkPermissionException()
        val manager = appContext.getSystemService(NsdManager::class.java)
            ?: throw IOException("Network service discovery is unavailable")
        val serviceType = discoveryServiceType(protocol)
        val multicast = acquireDiscoveryMulticastLock(appContext)
        val lock = Any()
        val pending = ArrayDeque<Triple<String, Long, NsdServiceInfo>>()
        val found = mutableMapOf<String, Long>()
        val resolved = linkedMapOf<String, DiscoveredNetworkService>()
        var discoverySequence = 0L
        var active = true
        var resolving: NsdManager.ResolveListener? = null

        fun publish() { trySend(resolved.values.distinctBy(DiscoveredNetworkService::server).sortedBy { it.name.lowercase(Locale.ROOT) }) }
        fun resolveNext() {
            if (!active || resolving != null) return
            while (pending.isNotEmpty()) {
                val (id, generation, info) = pending.removeFirst()
                if (found[id] != generation) continue
                val listener = object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        synchronized(lock) { resolving = null; resolveNext() }
                    }
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        synchronized(lock) {
                            resolving = null
                            if (active && found[id] == generation) {
                                discoveredNetworkService(protocol, serviceInfo)?.let { resolved[id] = it; publish() }
                            }
                            resolveNext()
                        }
                    }
                }
                resolving = listener
                val startedOrClosed = resolveNetworkDiscovery(
                    start = { manager.resolveServiceCompat(info, listener) },
                    close = { failure -> resolving = null; close(failure) },
                )
                if (startedOrClosed) return
                resolving = null
            }
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                close(if (errorCode == NsdManager.FAILURE_PERMISSION_DENIED) NetworkLocalNetworkPermissionException()
                    else IOException("Network service discovery failed"))
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                synchronized(lock) {
                    if (!isExpectedDiscoveryService(serviceType, serviceInfo.serviceType)) return
                    val id = discoveryServiceKey(serviceInfo) ?: return
                    if (!active || found.size >= MAX_SERVICES || pending.size >= MAX_SERVICES || id in found) return
                    val generation = ++discoverySequence
                    found[id] = generation
                    pending.addLast(Triple(id, generation, serviceInfo))
                    resolveNext()
                }
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                synchronized(lock) {
                    if (!isExpectedDiscoveryService(serviceType, serviceInfo.serviceType)) return
                    val id = discoveryServiceKey(serviceInfo) ?: return
                    found.remove(id)
                    if (resolved.remove(id) != null) publish()
                }
            }
        }
        startDiscovery(manager, serviceType, listener, multicast)
        awaitClose {
            synchronized(lock) {
                active = false
                pending.clear()
                stopResolution(manager, resolving)
                resolving = null
            }
            stopDiscovery(manager, listener, multicast)
        }
    }

    private companion object { const val MAX_SERVICES = 64 }
}

private fun discoveryServiceType(protocol: NetworkLibraryProtocol): String = when (protocol) {
    NetworkLibraryProtocol.Smb -> "_smb._tcp."
    NetworkLibraryProtocol.WebDav -> "_webdavs._tcp."
    NetworkLibraryProtocol.Sftp -> "_sftp-ssh._tcp."
            NetworkLibraryProtocol.OpenSubsonic -> "_subsonic._tcp."
            NetworkLibraryProtocol.Jellyfin ->
        throw IOException("Discovery is unavailable for this protocol")
}

private fun acquireDiscoveryMulticastLock(context: Context): WifiManager.MulticastLock? {
    val wifi = if (Build.VERSION.SDK_INT <= 33) context.getSystemService(WifiManager::class.java) else null
    return try {
        wifi?.createMulticastLock("elovaire-server-discovery")?.apply {
            setReferenceCounted(false)
            acquire()
        }
    } catch (failure: SecurityException) {
        throw IOException("Network service discovery is unavailable", failure)
    }
}

private fun canonicalDiscoveryType(type: String): String =
    type.trimEnd('.').lowercase(Locale.ROOT).removeSuffix(".local")

internal fun isExpectedDiscoveryService(expected: String, actual: String?): Boolean =
    actual != null && canonicalDiscoveryType(actual) == canonicalDiscoveryType(expected)

internal fun discoveryServiceKey(info: NsdServiceInfo): String? {
    val name = info.serviceName?.takeIf { it.isNotBlank() && it.length <= 255 && it.none(Char::isUnsafeDiscoveryCharacter) } ?: return null
    val type = info.serviceType?.takeIf { it.isNotBlank() && it.length <= 255 && it.none(Char::isISOControl) } ?: return null
    return "${name.lowercase(Locale.ROOT)}|${canonicalDiscoveryType(type)}"
}

private fun startDiscovery(
    manager: NsdManager,
    serviceType: String,
    listener: NsdManager.DiscoveryListener,
    multicast: WifiManager.MulticastLock?,
) {
    startNetworkDiscovery(
        start = { manager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener) },
        cleanup = { multicast?.release() },
    )
}

internal fun startNetworkDiscovery(start: () -> Unit, cleanup: () -> Unit) {
    var started = false
    Closeable { if (!started) cleanup() }.use {
        networkOperationResult(
            attempt = { start(); started = true },
            onFailure = { failure ->
                when (failure) {
                    is SecurityException -> throw NetworkLocalNetworkPermissionException().apply { addSuppressed(failure) }
                    is RuntimeException -> throw IOException("Network service discovery could not start", failure)
                    else -> throw failure
                }
            },
        )
    }
}

internal fun resolveNetworkDiscovery(start: () -> Unit, close: (Throwable) -> Unit): Boolean = try {
    networkOperationResult(
        attempt = { start(); true },
        onFailure = { failure ->
            when (failure) {
                is IllegalArgumentException -> false
                is SecurityException -> { close(NetworkLocalNetworkPermissionException()); true }
                is RuntimeException -> { close(IOException("Network service resolution failed", failure)); true }
                else -> throw failure
            }
        },
    )
} catch (cancelled: CancellationException) {
    close(cancelled)
    true
}

private fun stopResolution(manager: NsdManager, listener: NsdManager.ResolveListener?) {
    if (Build.VERSION.SDK_INT >= 34) listener?.let {
        try { manager.stopServiceResolution(it) } catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { } catch (_: SecurityException) { }
    }
}

private fun stopDiscovery(manager: NsdManager, listener: NsdManager.DiscoveryListener, multicast: WifiManager.MulticastLock?) {
    try { manager.stopServiceDiscovery(listener) } catch (_: IllegalArgumentException) { }
    catch (_: IllegalStateException) { } catch (_: SecurityException) { }
    try { multicast?.release() } catch (_: IllegalStateException) { } catch (_: SecurityException) { }
}

internal fun discoveredNetworkService(protocol: NetworkLibraryProtocol, info: NsdServiceInfo): DiscoveredNetworkService? {
    val name = info.serviceName?.trim()?.takeIf { it.isNotEmpty() && it.length <= 255 && it.none(Char::isUnsafeDiscoveryCharacter) } ?: return null
    val port = info.port.takeIf { it in 1..65535 } ?: return null
    val addresses = info.hostAddressesCompat()
    val address = addresses.firstOrNull { it is Inet4Address && it.isUsableDiscoveryAddress() }
        ?: addresses.firstOrNull { it is Inet6Address && !it.isLinkLocalAddress && it.isUsableDiscoveryAddress() }
        ?: return null
    val ip = address.hostAddress?.substringBefore('%') ?: return null
    val host = if (address is Inet6Address) "[$ip]" else ip
    val server = when (protocol) {
        NetworkLibraryProtocol.Smb -> if (port == 445) host else "$host:$port"
        NetworkLibraryProtocol.Sftp -> if (port == 22) host else "$host:$port"
        NetworkLibraryProtocol.WebDav, NetworkLibraryProtocol.OpenSubsonic -> {
            if (protocol == NetworkLibraryProtocol.OpenSubsonic &&
                info.attributes["scheme"]?.toString(Charsets.UTF_8)?.lowercase(Locale.ROOT) != "https"
            ) return null
            val hostname = if (Build.VERSION.SDK_INT >= 36) info.hostname?.trimEnd('.') else null
            val safeName = hostname?.takeIf { DNS_HOSTNAME.matches(it) }?.let { "$it.local" }
            val endpoint = safeName ?: host
            if (port == 443) "https://$endpoint" else "https://$endpoint:$port"
        }
        NetworkLibraryProtocol.Jellyfin -> return null
    }
    return DiscoveredNetworkService(name, server)
}

private fun InetAddress.isUsableDiscoveryAddress(): Boolean = !isAnyLocalAddress && !isLoopbackAddress && !isMulticastAddress
private fun Char.isUnsafeDiscoveryCharacter(): Boolean = isISOControl() || this in '\u202a'..'\u202e' ||
    this in '\u2066'..'\u2069' || this == '\u200e' || this == '\u200f' || this == '\u061c'
private val DNS_HOSTNAME = Regex("[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*")
