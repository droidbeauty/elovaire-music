package elovaire.music.droidbeauty.app.data.library.network

import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkConnectivityReducerTest {
    @Test
    fun generationChangesOnlyForMeaningfulSignals() {
        val available = NetworkConnectivitySignal(
            networkAvailable = true,
            networkBlocked = false,
            localNetworkAccessAllowed = true,
        )
        val same = NetworkConnectivityReducer.reduce(NetworkConnectivityState(), available)
        val unchanged = NetworkConnectivityReducer.reduce(same, available)
        val blocked = NetworkConnectivityReducer.reduce(
            unchanged,
            available.copy(networkBlocked = true),
        )

        assertEquals(1L, same.generation)
        assertEquals(same, unchanged)
        assertEquals(2L, blocked.generation)
    }

    @Test
    fun defaultNetworkReplacementChangesGenerationWithoutAvailabilityLoss() {
        val first = NetworkConnectivityReducer.reduce(
            NetworkConnectivityState(),
            NetworkConnectivitySignal(true, false, true, defaultNetworkHandle = 1L),
        )
        val second = NetworkConnectivityReducer.reduce(
            first,
            NetworkConnectivitySignal(true, false, true, defaultNetworkHandle = 2L),
        )
        assertEquals(first.generation + 1L, second.generation)
        assertEquals(true, second.networkAvailable)
    }

    @Test
    fun initialNetworkDetailsDoNotCauseRepeatedInvalidation() {
        val available = NetworkConnectivitySignal(true, false, true, 1L,
            transportKnown = false, routesKnown = false)
        val first = NetworkConnectivityReducer.reduce(NetworkConnectivityState(), available)
        val capabilities = NetworkConnectivityReducer.reduce(first, available.copy(transportMask = 2, transportKnown = true))
        val links = NetworkConnectivityReducer.reduce(capabilities,
            available.copy(transportMask = 2, transportKnown = true, routes = setOf("route"), routesKnown = true))
        assertEquals(1L, first.generation)
        assertEquals(first.generation, capabilities.generation)
        assertEquals(first.generation, links.generation)
        val changed = NetworkConnectivityReducer.reduce(links,
            available.copy(transportMask = 2, transportKnown = true, routes = setOf("new-route"), routesKnown = true))
        assertEquals(2L, changed.generation)
    }

    @Test
    fun routeAndTransportChangesInvalidateConnectionsButDuplicatesDoNot() {
        val signal = NetworkConnectivitySignal(true, false, true, 1L, 1, setOf("route-a"))
        val first = NetworkConnectivityReducer.reduce(NetworkConnectivityState(), signal)
        assertEquals(first, NetworkConnectivityReducer.reduce(first, signal))
        val routeChanged = NetworkConnectivityReducer.reduce(first, signal.copy(routes = setOf("route-b")))
        val transportChanged = NetworkConnectivityReducer.reduce(routeChanged, signal.copy(routes = setOf("route-b"), transportMask = 2))
        assertEquals(first.generation + 1, routeChanged.generation)
        assertEquals(routeChanged.generation + 1, transportChanged.generation)
    }

    @Test
    fun permissionRevocationIsDistinctFromTransportLoss() {
        val state = NetworkConnectivityState(
            networkAvailable = true,
            localNetworkAccessAllowed = true,
        )
        val revoked = NetworkConnectivityReducer.reduce(
            state,
            NetworkConnectivitySignal(
                networkAvailable = true,
                networkBlocked = false,
                localNetworkAccessAllowed = false,
            ),
        )

        assertEquals(1L, revoked.generation)
        assertEquals(false, revoked.localNetworkAccessAllowed)
        assertEquals(true, revoked.networkAvailable)
    }

    @Test
    fun delayedConnectivityCallbacksCannotRollBackTheRegistryGeneration() {
        assertEquals(true, shouldApplyNetworkConnectivityGeneration(4L, 5L))
        assertEquals(false, shouldApplyNetworkConnectivityGeneration(5L, 4L))
        assertEquals(false, shouldApplyNetworkConnectivityGeneration(5L, 5L))
    }
}
