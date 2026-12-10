package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.AndroidCapabilities
import elovaire.music.droidbeauty.app.core.hasLocalNetworkPermission
import java.net.InetAddress
import java.net.DatagramSocket
import java.net.DatagramPacket
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkServiceDiscoveryInstrumentedTest {
    @Test fun jellyfinDiscoveryAcceptsOnlySafeHttpsSuggestions() {
        fun packet(name: String, address: String) = org.json.JSONObject().put("Name", name).put("Address", address)
            .toString().toByteArray()
        assertEquals(DiscoveredNetworkService("Music", "https://music.example:8920/base"),
            parseJellyfinDiscoveryPacket(packet("Music", "https://music.example:8920/base")))
        for (address in listOf("http://music.example", "https://user:pass@music.example", "https://music.example?secret=1",
                "https://127.0.0.2:8920", "https://0.0.0.0", "https://[::1]")) {
            assertNull(parseJellyfinDiscoveryPacket(packet("Music", address)))
        }
        assertNull(parseJellyfinDiscoveryPacket(packet("Bad\u202ename", "https://music.example")))
        assertNull(parseJellyfinDiscoveryPacket(byteArrayOf(0xc3.toByte(), 0x28)))
        assertNull(parseJellyfinDiscoveryPacket(ByteArray(4097)))
    }

    @Test fun discoversJellyfinBroadcastAndStops(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("codexJellyfinDiscovery") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        grantLocalNetworkPermission(context)
        val socket = DatagramSocket(7359).apply { soTimeout = 5000 }
        val server = launch(Dispatchers.IO) {
            val packet = DatagramPacket(ByteArray(256), 256)
            socket.receive(packet)
            assertEquals("Who is JellyfinServer?", packet.data.decodeToString(0, packet.length))
            val payload = """{"Name":"Fixture","Address":"https://music.example:8920"}""".toByteArray()
            socket.send(DatagramPacket(payload, payload.size, packet.address, packet.port))
        }
        try {
            val result = withTimeout(7000) { NetworkServiceDiscovery(context).discover(NetworkLibraryProtocol.Jellyfin).first { it.isNotEmpty() } }
            assertEquals("Fixture", result.single().name)
            server.join()
        } finally {
            socket.close()
            server.cancelAndJoin()
        }
    }

    @Suppress("DEPRECATION")
    @Test fun validatesAndFormatsAdvertisedEndpoints() {
        fun info(name: String, address: String, port: Int) = NsdServiceInfo().apply {
            serviceName = name
            this.port = port
            val host = InetAddress.getByName(address)
            if (Build.VERSION.SDK_INT >= 34) hostAddresses = listOf(host) else setHost(host)
        }
        val valid = info("Music server", "192.0.2.10", 1445)
        assertEquals(DiscoveredNetworkService("Music server", "192.0.2.10:1445"),
            discoveredNetworkService(NetworkLibraryProtocol.Smb, valid))
        assertEquals(DiscoveredNetworkService("Music server", "https://192.0.2.10:1445"),
            discoveredNetworkService(NetworkLibraryProtocol.WebDav, valid))
        assertEquals(DiscoveredNetworkService("Music server", "192.0.2.10:1445"),
            discoveredNetworkService(NetworkLibraryProtocol.Sftp, valid))
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.OpenSubsonic, valid))
        valid.setAttribute("scheme", "https")
        assertEquals(DiscoveredNetworkService("Music server", "https://192.0.2.10:1445"),
            discoveredNetworkService(NetworkLibraryProtocol.OpenSubsonic, valid))
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.Smb, info("Bad\nname", "192.0.2.10", 445)))
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.Smb, info("Bad\u202ename", "192.0.2.10", 445)))
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.Smb, info("Server", "224.0.0.1", 445)))
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.Sftp, info("Server", "127.0.0.1", 22)))
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.OpenSubsonic,
            info("Server", "::1", 443).apply { setAttribute("scheme", "https") }))
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.Smb, info("Server", "192.0.2.10", 0)))
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.WebDav, info("Server", "fe80::1", 443)))
    }

    @Test fun onlyAcceptsTheRequestedServiceType() {
        assertTrue(isExpectedDiscoveryService("_sftp-ssh._tcp.", "_SFTP-SSH._TCP.local."))
        assertTrue(isExpectedDiscoveryService("_subsonic._tcp.", "_subsonic._tcp."))
        assertFalse(isExpectedDiscoveryService("_sftp-ssh._tcp.", "_ssh._tcp."))
        assertFalse(isExpectedDiscoveryService("_subsonic._tcp.", "_http._tcp."))
        assertFalse(isExpectedDiscoveryService("_subsonic._tcp.", null))
        val found = NsdServiceInfo().apply { serviceName = "Server"; serviceType = "_sftp-ssh._tcp." }
        val lost = NsdServiceInfo().apply { serviceName = "server"; serviceType = "_SFTP-SSH._TCP.local." }
        assertEquals(discoveryServiceKey(found), discoveryServiceKey(lost))
    }

    @Test fun discoversAndStopsARealNsdAdvertisement(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("codexNsdFixture") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        grantLocalNetworkPermission(context)
        val manager = context.getSystemService(NsdManager::class.java)
        for ((protocol, serviceType, port) in listOf(
            Triple(NetworkLibraryProtocol.Smb, "_smb._tcp.", 1445),
            Triple(NetworkLibraryProtocol.WebDav, "_webdavs._tcp.", 1443),
            Triple(NetworkLibraryProtocol.Sftp, "_sftp-ssh._tcp.", 2222),
            Triple(NetworkLibraryProtocol.OpenSubsonic, "_subsonic._tcp.", 1444),
        )) {
            val name = "Elovaire-Fixture-${UUID.randomUUID()}"
            val registered = CompletableDeferred<Unit>()
            val registration = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) { registered.complete(Unit) }
                override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) { registered.completeExceptionally(IllegalStateException("registration $error")) }
                override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
                override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
            }
            val info = NsdServiceInfo().apply {
                serviceName = name; this.serviceType = serviceType; this.port = port
                if (protocol == NetworkLibraryProtocol.OpenSubsonic) setAttribute("scheme", "https")
            }
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration)
            var unregistered = false
            try {
                withTimeout(15_000) { registered.await() }
                val results = MutableStateFlow(emptyList<DiscoveredNetworkService>())
                val scan = launch {
                    NetworkServiceDiscovery(context).discover(protocol).collect { results.value = it }
                }
                try {
                    val result = withTimeout(20_000) { results.first { list -> list.any { it.name == name } } }
                    assertEquals(1, result.count { it.name == name && it.server.endsWith(":$port") &&
                        (protocol !in setOf(NetworkLibraryProtocol.WebDav, NetworkLibraryProtocol.OpenSubsonic) || it.server.startsWith("https://")) })
                    manager.unregisterService(registration)
                    unregistered = true
                    withTimeout(20_000) { results.first { list -> list.none { it.name == name } } }
                } finally {
                    scan.cancelAndJoin()
                }
            } finally {
                if (!unregistered) manager.unregisterService(registration)
            }
        }
    }
    private fun grantLocalNetworkPermission(context: Context) {
        if (!context.hasLocalNetworkPermission()) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                context.packageName,
                AndroidCapabilities.LOCAL_NETWORK_PERMISSION,
            )
        }
    }
}
