package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import elovaire.music.droidbeauty.app.core.hasLocalNetworkPermission
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.ArrayDeque
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

internal data class DiscoveredNetworkService(val name: String, val server: String)

/** A short-lived, user-initiated discovery session. No credentials are sent to advertisements. */
internal class NetworkServiceDiscovery(context: Context) {
    private val appContext = context.applicationContext

    @OptIn(ExperimentalCoroutinesApi::class)
    @Suppress("DEPRECATION")
    fun discover(protocol: NetworkLibraryProtocol): Flow<List<DiscoveredNetworkService>> = callbackFlow {
        if (!appContext.hasLocalNetworkPermission()) throw NetworkLocalNetworkPermissionException()
        val manager = appContext.getSystemService(NsdManager::class.java)
            ?: throw IOException("Network service discovery is unavailable")
        val serviceType = when (protocol) {
            NetworkLibraryProtocol.Smb -> "_smb._tcp."
            NetworkLibraryProtocol.WebDav -> "_webdavs._tcp."
            NetworkLibraryProtocol.Sftp -> "_sftp-ssh._tcp."
            NetworkLibraryProtocol.OpenSubsonic, NetworkLibraryProtocol.Jellyfin ->
                throw IOException("Discovery is unavailable for this protocol")
        }
        val wifi = if (Build.VERSION.SDK_INT <= 33) appContext.getSystemService(WifiManager::class.java) else null
        val multicast = try {
            wifi?.createMulticastLock("elovaire-server-discovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (failure: SecurityException) {
            throw IOException("Network service discovery is unavailable", failure)
        }
        val lock = Any()
        val pending = ArrayDeque<Triple<String, Long, NsdServiceInfo>>()
        val found = mutableMapOf<String, Long>()
        val resolved = linkedMapOf<String, DiscoveredNetworkService>()
        var discoverySequence = 0L
        var active = true
        var resolving: NsdManager.ResolveListener? = null

        fun key(info: NsdServiceInfo): String? {
            val name = info.serviceName?.takeIf { it.isNotBlank() && it.length <= 255 && it.none(Char::isUnsafeDiscoveryCharacter) } ?: return null
            val type = info.serviceType?.takeIf { it.isNotBlank() && it.length <= 255 && it.none(Char::isISOControl) } ?: return null
            return "${name.lowercase(Locale.ROOT)}|${type.lowercase(Locale.ROOT).trimEnd('.')}"
        }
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
                try {
                    manager.resolveService(info, listener)
                    return
                } catch (_: IllegalArgumentException) {
                    resolving = null
                } catch (_: SecurityException) {
                    resolving = null
                    close(NetworkLocalNetworkPermissionException())
                    return
                } catch (failure: RuntimeException) {
                    resolving = null
                    close(IOException("Network service resolution failed", failure))
                    return
                }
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
                    val id = key(serviceInfo) ?: return
                    if (!active || found.size >= MAX_SERVICES || pending.size >= MAX_SERVICES || id in found) return
                    val generation = ++discoverySequence
                    found[id] = generation
                    pending.addLast(Triple(id, generation, serviceInfo))
                    resolveNext()
                }
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                synchronized(lock) {
                    val id = key(serviceInfo) ?: return
                    found.remove(id)
                    if (resolved.remove(id) != null) publish()
                }
            }
        }
        try {
            manager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (failure: SecurityException) {
            multicast?.release()
            throw NetworkLocalNetworkPermissionException()
        } catch (failure: RuntimeException) {
            multicast?.release()
            throw IOException("Network service discovery could not start", failure)
        }
        awaitClose {
            synchronized(lock) {
                active = false
                pending.clear()
                if (Build.VERSION.SDK_INT >= 34) resolving?.let {
                    try { manager.stopServiceResolution(it) } catch (_: IllegalArgumentException) { }
                    catch (_: IllegalStateException) { } catch (_: SecurityException) { }
                }
                resolving = null
            }
            try { manager.stopServiceDiscovery(listener) } catch (_: IllegalArgumentException) { }
            catch (_: IllegalStateException) { } catch (_: SecurityException) { }
            try { multicast?.release() } catch (_: IllegalStateException) { } catch (_: SecurityException) { }
        }
    }

    private companion object { const val MAX_SERVICES = 64 }
}

@Suppress("DEPRECATION")
internal fun discoveredNetworkService(protocol: NetworkLibraryProtocol, info: NsdServiceInfo): DiscoveredNetworkService? {
    val name = info.serviceName?.trim()?.takeIf { it.isNotEmpty() && it.length <= 255 && it.none(Char::isUnsafeDiscoveryCharacter) } ?: return null
    val port = info.port.takeIf { it in 1..65535 } ?: return null
    val addresses = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses else listOfNotNull(info.host)
    val address = addresses.firstOrNull { it is Inet4Address && it.isUsableDiscoveryAddress() }
        ?: addresses.firstOrNull { it is Inet6Address && !it.isLinkLocalAddress && it.isUsableDiscoveryAddress() }
        ?: return null
    val ip = address.hostAddress?.substringBefore('%') ?: return null
    val host = if (address is Inet6Address) "[$ip]" else ip
    val server = when (protocol) {
        NetworkLibraryProtocol.Smb -> if (port == 445) host else "$host:$port"
        NetworkLibraryProtocol.Sftp -> if (port == 22) host else "$host:$port"
        NetworkLibraryProtocol.WebDav -> {
            val hostname = if (Build.VERSION.SDK_INT >= 36) info.hostname?.trimEnd('.') else null
            val safeName = hostname?.takeIf { DNS_HOSTNAME.matches(it) }?.let { "$it.local" }
            val endpoint = safeName ?: host
            if (port == 443) "https://$endpoint" else "https://$endpoint:$port"
        }
        NetworkLibraryProtocol.OpenSubsonic, NetworkLibraryProtocol.Jellyfin -> return null
    }
    return DiscoveredNetworkService(name, server)
}

private fun InetAddress.isUsableDiscoveryAddress(): Boolean = !isAnyLocalAddress && !isMulticastAddress
private fun Char.isUnsafeDiscoveryCharacter(): Boolean = isISOControl() || this in '\u202a'..'\u202e' ||
    this in '\u2066'..'\u2069' || this == '\u200e' || this == '\u200f' || this == '\u061c'
private val DNS_HOSTNAME = Regex("[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*")
