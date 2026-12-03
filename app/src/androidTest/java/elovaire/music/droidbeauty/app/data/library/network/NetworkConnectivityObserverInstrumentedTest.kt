package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkConnectivityObserverInstrumentedTest {
    @Test
    fun initialCallbacksEstablishOneGeneration() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = checkNotNull(manager.activeNetwork)
        val capabilities = checkNotNull(manager.getNetworkCapabilities(network))
        val links = checkNotNull(manager.getLinkProperties(network))
        val generations = mutableListOf<Long>()
        val observer = NetworkConnectivityObserver(context, { true }) { generations += it.generation }
        val lifecycle = NetworkConnectivityObserver::class.java.getDeclaredField("lifecycle").apply { isAccessible = true }
            .get(observer) as AtomicBoolean
        val callback = NetworkConnectivityObserver::class.java.getDeclaredField("callback").apply { isAccessible = true }
            .get(observer) as ConnectivityManager.NetworkCallback
        try {
            lifecycle.set(true)
            callback.onAvailable(network)
            callback.onCapabilitiesChanged(network, capabilities)
            callback.onLinkPropertiesChanged(network, links)
            assertEquals(listOf(1L), generations.distinct())
            assertEquals(true, observer.currentState().transportKnown)
            assertEquals(true, observer.currentState().routesKnown)
        } finally {
            observer.close()
        }
    }
}
