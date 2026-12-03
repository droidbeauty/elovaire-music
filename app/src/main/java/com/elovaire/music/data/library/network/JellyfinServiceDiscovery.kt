package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import elovaire.music.droidbeauty.app.core.hasLocalNetworkPermission
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONException
import org.json.JSONObject

/** Discovery data is only a suggestion; the user must still select and authenticate the endpoint. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun discoverJellyfinServices(context: Context): Flow<List<DiscoveredNetworkService>> = callbackFlow {
    if (!context.hasLocalNetworkPermission()) throw NetworkLocalNetworkPermissionException()
    val socket = try { DatagramSocket().apply { broadcast = true; soTimeout = 250 } }
    catch (failure: SecurityException) {
        throw NetworkLocalNetworkPermissionException().apply { addSuppressed(failure) }
    }
    catch (failure: SocketException) { throw IOException("Jellyfin discovery is unavailable", failure) }
    val worker = launch(Dispatchers.IO) {
        try {
            val message = "Who is JellyfinServer?".toByteArray(Charsets.UTF_8)
            socket.send(DatagramPacket(message, message.size, InetAddress.getByName("255.255.255.255"), 7359))
            val found = linkedMapOf<String, DiscoveredNetworkService>()
            val buffer = ByteArray(MAX_DISCOVERY_BYTES + 1)
            while (isActive && found.size < MAX_DISCOVERED_SERVERS) {
                if (!context.hasLocalNetworkPermission()) throw NetworkLocalNetworkPermissionException()
                val packet = DatagramPacket(buffer, buffer.size)
                try { socket.receive(packet) } catch (_: SocketTimeoutException) { continue }
                if (packet.length > MAX_DISCOVERY_BYTES || packet.address.isLoopbackAddress ||
                    packet.address.isAnyLocalAddress || packet.address.isMulticastAddress
                ) continue
                val service = parseJellyfinDiscoveryPacket(packet.data.copyOfRange(packet.offset, packet.offset + packet.length)) ?: continue
                found[service.server] = service
                trySend(found.values.sortedBy { it.name.lowercase() })
            }
        } catch (_: SocketException) {
            if (isActive) close(IOException("Jellyfin discovery stopped"))
        } catch (failure: IOException) {
            close(failure)
        } catch (_: SecurityException) {
            close(NetworkLocalNetworkPermissionException())
        }
    }
    awaitClose { socket.close(); worker.cancel() }
}

internal fun parseJellyfinDiscoveryPacket(bytes: ByteArray): DiscoveredNetworkService? {
    if (bytes.isEmpty() || bytes.size > MAX_DISCOVERY_BYTES) return null
    val text = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) { return null }
    val json = try { JSONObject(text) } catch (_: JSONException) { return null }
    val name = json.optString("Name").trim().takeIf {
        it.isNotEmpty() && it.length <= 255 && it.none { c -> c.isISOControl() || c in '\u202a'..'\u202e' ||
            c in '\u2066'..'\u2069' || c == '\u200e' || c == '\u200f' || c == '\u061c' }
    } ?: return null
    val address = json.optString("Address").takeIf { it.length <= 2048 }?.toHttpUrlOrNull() ?: return null
    if (address.scheme != "https" || address.username.isNotEmpty() || address.password.isNotEmpty()) return null
    if (address.query != null || address.fragment != null || address.host.equals("localhost", true) ||
        isUnsafeDiscoveryHost(address.host)
    ) return null
    return DiscoveredNetworkService(name, address.toString())
}

private fun isUnsafeDiscoveryHost(host: String): Boolean {
    if (!host.contains(':') && host.any { it !in '0'..'9' && it != '.' }) return false
    val address = try { InetAddress.getByName(host) } catch (_: IOException) { return true }
    return address.isLoopbackAddress || address.isAnyLocalAddress || address.isMulticastAddress
}

private const val MAX_DISCOVERY_BYTES = 4096
private const val MAX_DISCOVERED_SERVERS = 64
