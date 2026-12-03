package elovaire.music.droidbeauty.app.data.library.network

import android.util.Log
import elovaire.music.droidbeauty.app.core.safePrivacyFailureMessage
import elovaire.music.droidbeauty.app.data.library.LibraryNetworkController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.update

/** Owns network mutation results, probe state, connectivity service lifetime, and release. */
internal class NetworkLibraryBackend(
    private val optionalScope: CoroutineScope,
    private val sourceStore: NetworkLibrarySourceStore,
    private val registryProvider: () -> NetworkFileSystemRegistry,
    coordinator: NetworkSourceMutationBackend,
    private val library: LibraryNetworkController,
    private val ioDispatcher: CoroutineDispatcher,
    private val recoverNetworkEdits: suspend () -> Unit = {},
) : Closeable {
    private val released = AtomicBoolean(false)
    private val servicesLock = Any()
    private var servicesStarted = false
    private var servicesJob: Job? = null
    private val _probeResults = MutableStateFlow<Map<String, NetworkProbeResult>>(emptyMap())
    val sources: StateFlow<List<NetworkLibrarySource>> = sourceStore.sources
    val probeResults: StateFlow<Map<String, NetworkProbeResult>> = _probeResults.asStateFlow()
    private val mutationRuntime = NetworkSourceMutationRuntime(
        scope = optionalScope,
        coordinator = coordinator,
        onResult = ::handleMutationResult,
        ioDispatcher = ioDispatcher,
    )

    fun recordProbe(sourceId: String, result: NetworkProbeResult) {
        if (released.get()) return
        _probeResults.update { it + (sourceId to result) }
    }

    fun save(source: NetworkLibrarySource, credentials: NetworkCredentials) {
        if (released.get()) return
        start()
        mutationRuntime.save(source, credentials)
    }

    fun remove(source: NetworkLibrarySource) {
        if (released.get()) return
        mutationRuntime.remove(source)
    }

    @Suppress("TooGenericExceptionCaught")
    fun start() {
        if (released.get() || sources.value.none(NetworkLibrarySource::enabled)) return
        synchronized(servicesLock) {
            if (released.get() || servicesStarted) return
            servicesStarted = true
            servicesJob = optionalScope.launch(ioDispatcher) {
                try {
                    val registry = registryProvider()
                    registry.start()
                    recoverNetworkEditsOnChanges(registry.recoveryGeneration, recoverNetworkEdits,
                        onRecovered = { generation ->
                            if (generation > 0L) withContext(Dispatchers.Main.immediate) {
                                if (!released.get()) library.onNetworkRecovery(
                                    sourceStore.sources.value.filter(NetworkLibrarySource::enabled)
                                        .mapTo(linkedSetOf(), NetworkLibrarySource::id),
                                )
                            }
                        }, onFailure = { failure ->
                            Log.w(TAG, safePrivacyFailureMessage("Network edit recovery will retry when connectivity changes.", failure))
                        })
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: SecurityException) {
                    resetAfterStartFailure(failure)
                } catch (failure: IllegalArgumentException) {
                    resetAfterStartFailure(failure)
                } catch (failure: IllegalStateException) {
                    resetAfterStartFailure(failure)
                } catch (failure: RuntimeException) {
                    resetAfterStartFailure(failure)
                }
            }
        }
    }

    override fun close() {
        if (!released.compareAndSet(false, true)) return
        mutationRuntime.release()
        synchronized(servicesLock) {
            servicesJob?.cancel()
            servicesJob = null
            servicesStarted = false
        }
    }

    private fun handleMutationResult(result: NetworkSourceMutationResult) {
        if (released.get()) return
        when (result) {
            is NetworkSourceMutationResult.Checking -> {
                recordProbe(result.sourceId, NetworkProbeResult(NetworkAvailability.Checking))
            }
            is NetworkSourceMutationResult.Saved -> {
                recordProbe(result.sourceId, result.probeResult)
                start()
                refreshLibrary(
                    sourceId = result.sourceId,
                    forceRefresh = result.refreshRequired,
                )
            }
            is NetworkSourceMutationResult.Removed -> {
                _probeResults.update { it - result.sourceId }
                start()
                refreshLibrary(sourceId = result.sourceId, forceRefresh = true)
            }
            is NetworkSourceMutationResult.Failed -> {
                recordProbe(
                    result.sourceId,
                    NetworkProbeResult(NetworkAvailability.Unavailable, result.failureType),
                )
            }
        }
    }

    private fun resetAfterStartFailure(failure: RuntimeException) {
        synchronized(servicesLock) {
            servicesStarted = false
            servicesJob = null
        }
        Log.w(TAG, safePrivacyFailureMessage("Network services could not start; retrying later.", failure))
    }

    private fun refreshLibrary(sourceId: String, forceRefresh: Boolean) {
        library.unblockNetworkSource(sourceId)
        library.setNetworkSources(
            sources = sourceStore.sources.value,
            enrichMetadata = false,
            showLoadingIndicator = true,
            forceRefreshSourceIds = if (forceRefresh) setOf(sourceId) else emptySet(),
        )
    }

    private companion object {
        const val TAG = "NetworkLibraryBackend"
    }
}

internal suspend fun recoverNetworkEditsOnChanges(
    generations: Flow<Long>,
    recover: suspend () -> Unit,
    onRecovered: suspend (Long) -> Unit = {},
    onFailure: (RuntimeException) -> Unit,
) {
    generations.collect { generation ->
        try {
            recover()
            onRecovered(generation)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: RuntimeException) {
            onFailure(failure)
        }
    }
}
