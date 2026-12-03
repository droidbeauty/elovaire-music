package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.InetAddress
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkServiceDiscoveryInstrumentedTest {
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
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.Smb, info("Bad\nname", "192.0.2.10", 445)))
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.Smb, info("Bad\u202ename", "192.0.2.10", 445)))
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.Smb, info("Server", "224.0.0.1", 445)))
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.Smb, info("Server", "192.0.2.10", 0)))
        assertNull(discoveredNetworkService(NetworkLibraryProtocol.WebDav, info("Server", "fe80::1", 443)))
    }

    @Test fun discoversAndStopsARealNsdAdvertisement(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("codexNsdFixture") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = context.getSystemService(NsdManager::class.java)
        for ((protocol, serviceType, port) in listOf(
            Triple(NetworkLibraryProtocol.Smb, "_smb._tcp.", 1445),
            Triple(NetworkLibraryProtocol.WebDav, "_webdavs._tcp.", 1443),
        )) {
            val name = "Elovaire-Fixture-${UUID.randomUUID()}"
            val registered = CompletableDeferred<Unit>()
            val registration = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) { registered.complete(Unit) }
                override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) { registered.completeExceptionally(IllegalStateException("registration $error")) }
                override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
                override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
            }
            val info = NsdServiceInfo().apply { serviceName = name; this.serviceType = serviceType; this.port = port }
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
                        (protocol != NetworkLibraryProtocol.WebDav || it.server.startsWith("https://")) })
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
}
