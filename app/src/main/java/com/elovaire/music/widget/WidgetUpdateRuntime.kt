package elovaire.music.droidbeauty.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.GlanceId
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.core.AppClock
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnosticRecorder
import elovaire.music.droidbeauty.app.core.backend.BackendDiagnostics
import elovaire.music.droidbeauty.app.data.playback.PlaybackReader
import elovaire.music.droidbeauty.app.domain.model.AppLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal interface WidgetProviderUpdater {
    suspend fun activeInstanceCount(): Int
    suspend fun updateAll()
}

// Isolate provider and storage failures without consuming cancellation or fatal errors.
private inline fun <T> BackendDiagnosticRecorder.widgetOperation(owner: String, operation: () -> T): Result<T> =
    runCatching(operation).onFailure { failure ->
        if (failure is CancellationException || failure !is Exception) throw failure
        recordWorkerFailure(owner, failure)
    }

internal suspend fun updateWidgetProviders(
    providers: List<WidgetProviderUpdater>,
    diagnostics: BackendDiagnosticRecorder,
    owner: String,
) {
    providers.forEach { provider ->
        diagnostics.widgetOperation(owner) { provider.updateAll() }
    }
}

internal class GlanceWidgetProviderUpdater(
    context: Context,
    private val widget: GlanceAppWidget,
    receiver: Class<out GlanceAppWidgetReceiver>,
) : WidgetProviderUpdater {
    private val applicationContext = context.applicationContext
    private val manager = GlanceAppWidgetManager(applicationContext)
    private val appWidgetManager = AppWidgetManager.getInstance(applicationContext)
    private val component = ComponentName(applicationContext, receiver)

    override suspend fun activeInstanceCount(): Int = withContext(Dispatchers.IO) {
        glanceIds().size
    }

    override suspend fun updateAll() {
        for (glanceId in glanceIds()) {
            BackendDiagnostics.widgetOperation("widget-instance-update") {
                widget.update(applicationContext, glanceId)
            }
        }
    }

    private suspend fun glanceIds(): List<GlanceId> = withContext(Dispatchers.IO) {
        appWidgetManager.getAppWidgetIds(component).asSequence().mapNotNull { appWidgetId ->
            try {
                manager.getGlanceIdBy(appWidgetId)
            } catch (_: IllegalArgumentException) {
                null // The host removed the widget between the two queries
            }
        }.toList()
    }
}

internal object WidgetProviderRegistry {
    fun productionProviders(context: Context): List<WidgetProviderUpdater> = listOf(
        GlanceWidgetProviderUpdater(context, CompactWidget(), CompactWidgetReceiver::class.java),
        GlanceWidgetProviderUpdater(context, ClassicWidget(), ClassicWidgetReceiver::class.java),
        GlanceWidgetProviderUpdater(context, CoverWidget(), CoverWidgetReceiver::class.java),
        GlanceWidgetProviderUpdater(context, StudioWidget(), StudioWidgetReceiver::class.java),
        GlanceWidgetProviderUpdater(context, ControlsWidget(), ControlsWidgetReceiver::class.java),
    )
}

internal class WidgetUpdateRuntime(
    private val playbackReader: PlaybackReader,
    private val snapshotStore: WidgetSnapshotStore,
    private val scope: CoroutineScope,
    private val providers: List<WidgetProviderUpdater>,
    private val clock: AppClock = AndroidAppClock,
    private val diagnostics: BackendDiagnosticRecorder = BackendDiagnostics,
    private val language: StateFlow<AppLanguage>? = null,
) {
    private val lock = Any()
    private var closed = false
    private var reconciliationJob: Job? = null
    private var reconciliationPending = false
    private var observationJob: Job? = null
    private var observedProviders: List<WidgetProviderUpdater> = emptyList()

    fun onProviderLifecycleChanged() {
        if (providers.isEmpty()) return
        synchronized(lock) {
            if (closed) return
            if (reconciliationJob?.isActive == true) {
                reconciliationPending = true
                return
            }
            val currentJob = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    diagnostics.widgetOperation("widget-provider-lifecycle") {
                        do {
                            synchronized(lock) { reconciliationPending = false }
                            reconcileInstances()
                        } while (synchronized(lock) { reconciliationPending && !closed })
                    }
                } finally {
                    val completedJob = currentCoroutineContext()[Job]
                    val retry = synchronized(lock) {
                        if (reconciliationJob === completedJob) reconciliationJob = null
                        reconciliationPending && !closed
                    }
                    if (retry) onProviderLifecycleChanged()
                }
            }
            reconciliationJob = currentJob
            currentJob.start()
        }
    }

    fun release() {
        val jobs = synchronized(lock) {
            if (closed) return
            closed = true
            listOfNotNull(reconciliationJob, observationJob).also {
                reconciliationJob = null
                observationJob = null
                observedProviders = emptyList()
            }
        }
        jobs.forEach { job -> job.cancel() }
    }

    private suspend fun reconcileInstances() {
        val activeProviders = providers.filter { provider ->
            diagnostics.widgetOperation("widget-instance-query") {
                provider.activeInstanceCount() > 0
            }.getOrElse { synchronized(lock) { provider in observedProviders } }
        }
        synchronized(lock) {
            if (closed) return
            if (activeProviders != observedProviders) {
                observationJob?.cancel()
                observationJob = null
                observedProviders = activeProviders
            }
            if (activeProviders.isEmpty()) {
                observationJob?.cancel()
                observationJob = null
            } else if (observationJob?.isActive != true) {
                val job = scope.launch(start = CoroutineStart.LAZY) { observePlayback(activeProviders) }
                observationJob = job
                job.start()
            }
        }
    }

    private suspend fun readSnapshot(): WidgetPlaybackSnapshot? =
        diagnostics.widgetOperation("widget-snapshot-read") { snapshotStore.readLatest() }.getOrNull()

    @OptIn(FlowPreview::class)
    private suspend fun observePlayback(activeProviders: List<WidgetProviderUpdater>) {
        var previous = readSnapshot()
        var previousLanguage: AppLanguage? = null
        combine(
            playbackReader.nowPlayingState,
            playbackReader.transportState,
            playbackReader.queueState,
            language ?: flowOf(AppLanguage.English),
            ::PlaybackSample,
        ).debounce(UPDATE_COALESCE_MS).collect { sample ->
            var changed = false
            for (attempt in 0..1) {
                val snapshot = projectWidgetPlaybackSnapshot(
                    nowPlaying = sample.nowPlaying,
                    transport = sample.transport,
                    queue = sample.queue,
                    previous = previous,
                    elapsedRealtimeMs = clock.elapsedTimeMs(),
                )
                if (snapshot === previous) break
                val write = diagnostics.widgetOperation("widget-snapshot-write") {
                    changed = snapshotStore.writeIfChanged(snapshot)
                    previous = if (changed) snapshot else readSnapshot()
                }
                if (write.isSuccess) break
                if (attempt == 0) {
                    delay(UPDATE_COALESCE_MS)
                    previous = readSnapshot()
                }
            }
            val languageChanged = previousLanguage != sample.language
            previousLanguage = sample.language
            if (changed || languageChanged) {
                if (changed) WidgetRenderUpdates.notifyChanged()
                updateWidgetProviders(activeProviders, diagnostics, "widget-provider-update")
            }
        }
    }

    private data class PlaybackSample(
        val nowPlaying: elovaire.music.droidbeauty.app.data.playback.PlaybackNowPlayingState,
        val transport: elovaire.music.droidbeauty.app.data.playback.PlaybackTransportState,
        val queue: elovaire.music.droidbeauty.app.data.playback.PlaybackQueueState,
        val language: AppLanguage,
    )

    private companion object {
        const val UPDATE_COALESCE_MS = 50L
    }
}
