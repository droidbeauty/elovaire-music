package elovaire.music.droidbeauty.app.data.playback

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import elovaire.music.droidbeauty.app.ElovaireApp
import elovaire.music.droidbeauty.app.BuildConfig
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.core.getParcelableExtraCompat
import elovaire.music.droidbeauty.app.core.safePrivacyFailureMessage
import elovaire.music.droidbeauty.app.core.security.IntegrityDecision
import elovaire.music.droidbeauty.app.data.playback.library.MediaLibraryControllerPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class ElovaireMediaLibraryService : MediaLibraryService() {
    private val mainHandler by lazy(LazyThreadSafetyMode.NONE) { Handler(mainLooper) }
    private var removeForegroundNotificationOnDestroy = true
    private val mediaButtonStateCheck = Runnable {
        val app = application as ElovaireApp
        val player = app.integrityCoordinator.ifAllowed { app.container.playbackPlayer } ?: return@Runnable
        if (!player.playWhenReady && !isPlaybackOngoing) {
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as ElovaireApp
        app.integrityScope.launch { app.integrityCoordinator.ensureEvaluated() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as ElovaireApp
        if (!app.integrityCoordinator.allowsAccess()) {
            app.integrityScope.launch { app.integrityCoordinator.ensureEvaluated() }
            foregroundRequests.invalidate(intent?.getLongExtra(EXTRA_REQUEST_GENERATION, 0L) ?: 0L)
            // A foreground start can already be in flight when access is revoked. Satisfy
            // the platform deadline with an app-owned notification before stopping;
            // never display a notification supplied by an untrusted intent here.
            removeForegroundNotificationOnDestroy = true
            try {
                PlaybackNotificationController.ensureNotificationChannel(this)
                val notification = NotificationCompat.Builder(this, PlaybackNotificationController.NOTIFICATION_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_lucide_disc_3)
                    .setContentTitle(getString(R.string.app_name))
                    .build()
                ServiceCompat.startForeground(
                    this, DEFAULT_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: SecurityException) {
                logForegroundFailure("Unable to finish rejected foreground start", failure)
            } catch (failure: IllegalStateException) {
                logForegroundFailure("Unable to finish rejected foreground start", failure)
            } catch (failure: IllegalArgumentException) {
                logForegroundFailure("Unable to finish rejected foreground start", failure)
            } finally {
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }
        val result = super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> {
                removeForegroundNotificationOnDestroy = true
                val notification = intent.getParcelableExtraCompat<Notification>(EXTRA_NOTIFICATION)
                val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, DEFAULT_NOTIFICATION_ID)
                if (notification == null) {
                    foregroundRequests.invalidate(intent.getLongExtra(EXTRA_REQUEST_GENERATION, 0L))
                    if (!foregroundRequests.hasActiveRequest()) stopSelf(startId)
                } else if (!foregroundRequests.isCurrentStart(
                        notificationId,
                        intent.getLongExtra(EXTRA_REQUEST_GENERATION, 0L),
                    )
                ) {
                    if (!foregroundRequests.hasActiveRequest()) stopSelf(startId)
                } else {
                    runCatching {
                        ServiceCompat.startForeground(
                            this,
                            notificationId,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                        )
                    }.onSuccess {
                        foregroundRequests.completeStart(
                            notificationId,
                            intent.getLongExtra(EXTRA_REQUEST_GENERATION, 0L),
                        )
                    }.onFailure { throwable ->
                        foregroundRequests.invalidate(
                            intent.getLongExtra(EXTRA_REQUEST_GENERATION, 0L),
                        )
                        logForegroundFailure("Unable to promote media library service", throwable)
                        if (!foregroundRequests.hasActiveRequest()) stopSelf(startId)
                    }
                }
            }

            ACTION_DEMOTE -> {
                if (foregroundRequests.isCurrentDemotion(intent.getLongExtra(EXTRA_REQUEST_GENERATION, 0L))) {
                    removeForegroundNotificationOnDestroy = false
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelf(startId)
                }
            }

            Intent.ACTION_MEDIA_BUTTON -> {
                mainHandler.removeCallbacks(mediaButtonStateCheck)
                mainHandler.post(mediaButtonStateCheck)
            }
        }
        return result
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        (application as ElovaireApp).discardPendingPlaybackSession()
        if (removeForegroundNotificationOnDestroy) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        foregroundRequests.serviceDestroyed()
        super.onDestroy()
    }

    /**
     * The app's custom notification controller is the only foreground owner. Keeping Media3's
     * default provider disabled prevents this session-only service from creating a second
     * notification or foreground-service lifecycle.
     */
    override fun onUpdateNotification(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ) = Unit

    override fun onGetSession(
        controllerInfo: MediaSession.ControllerInfo,
    ): MediaLibrarySession? {
        if (!MediaLibraryControllerPolicy.allows(controllerInfo)) return null
        val app = application as ElovaireApp
        val decision = app.integrityCoordinator.decision.value
        if (decision == IntegrityDecision.Checking) return sessionWhileChecking(app)
        if (decision != IntegrityDecision.Allowed) return null
        return app.integrityCoordinator.ifAllowed {
            app.container.also { it.startPlayback() }.playbackRuntime.mediaLibrarySession
        } ?: if (app.integrityCoordinator.decision.value == IntegrityDecision.Checking) sessionWhileChecking(app) else null
    }

    private fun sessionWhileChecking(app: ElovaireApp): MediaLibrarySession {
        app.integrityScope.launch { app.integrityCoordinator.ensureEvaluated() }
        return app.existingContainer()?.playbackRuntime?.mediaLibrarySession
            ?: app.inertPlaybackSession().mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        if (!(application as ElovaireApp).integrityCoordinator.allowsAccess()) {
            stopSelf()
            super.onTaskRemoved(rootIntent)
            return
        }
        val app = application as ElovaireApp
        val playbackManager = app.integrityCoordinator.ifAllowed {
            app.container.also { it.startPlayback() }.playbackRuntime
        }
        if (playbackManager == null || !playbackManager.state.value.transportShowsPause) {
            stopSelf()
            super.onTaskRemoved(rootIntent)
        }
    }

    companion object {
        private const val ACTION_START = "elovaire.music.droidbeauty.app.action.PLAYBACK_SERVICE_START"
        private const val ACTION_DEMOTE = "elovaire.music.droidbeauty.app.action.PLAYBACK_SERVICE_DEMOTE"
        private const val EXTRA_NOTIFICATION = "elovaire.music.droidbeauty.app.extra.PLAYBACK_NOTIFICATION"
        private const val EXTRA_NOTIFICATION_ID = "elovaire.music.droidbeauty.app.extra.PLAYBACK_NOTIFICATION_ID"
        private const val EXTRA_REQUEST_GENERATION = "elovaire.music.droidbeauty.app.extra.PLAYBACK_REQUEST_GENERATION"
        private const val DEFAULT_NOTIFICATION_ID = 4101

        private val foregroundRequests = PlaybackForegroundRequests()

        fun start(
            context: Context,
            notificationId: Int,
            notification: Notification,
        ) {
            val generation = foregroundRequests.requestStart(notificationId) ?: return
            val intent = Intent(context, ElovaireMediaLibraryService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                putExtra(EXTRA_NOTIFICATION, notification)
                putExtra(EXTRA_REQUEST_GENERATION, generation)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { throwable ->
                foregroundRequests.startDispatchFailed(generation)
                logForegroundFailure("Unable to start media library foreground service", throwable)
            }
        }

        fun stop(context: Context) {
            foregroundRequests.cancel()
            context.stopService(Intent(context, ElovaireMediaLibraryService::class.java))
        }

        fun demote(context: Context) {
            val generation = foregroundRequests.requestDemotion() ?: return
            val intent = Intent(context, ElovaireMediaLibraryService::class.java).apply {
                action = ACTION_DEMOTE
                putExtra(EXTRA_REQUEST_GENERATION, generation)
            }
            runCatching { context.startService(intent) }
                .onFailure { throwable ->
                    runCatching {
                        foregroundRequests.demotionDispatchFailed(generation) {
                            context.stopService(Intent(context, ElovaireMediaLibraryService::class.java))
                        }
                    }.onFailure { logForegroundFailure("Unable to stop media library service", it) }
                    logForegroundFailure("Unable to demote media library foreground service", throwable)
                }
        }

        private fun logForegroundFailure(message: String, throwable: Throwable) {
            if (throwable is CancellationException || throwable !is Exception) throw throwable
            if (BuildConfig.DEBUG) Log.w(TAG, safePrivacyFailureMessage(message, throwable))
        }

        private const val TAG = "MediaLibraryService"
    }
}

internal class PlaybackForegroundRequests {
    private var generation = 0L
    private var pendingId: Int? = null
    private var runningId: Int? = null
    private var demotingId: Int? = null

    @Synchronized
    fun requestStart(notificationId: Int): Long? {
        if (pendingId == notificationId || (pendingId == null && runningId == notificationId)) return null
        generation += 1L
        demotingId = null
        pendingId = notificationId
        return generation
    }

    @Synchronized
    fun requestDemotion(): Long? {
        if (runningId == null && pendingId == null) return null
        generation += 1L
        demotingId = runningId
        pendingId = null
        runningId = null
        return generation
    }

    @Synchronized
    fun isCurrentStart(notificationId: Int, requestGeneration: Long): Boolean =
        requestGeneration == generation && (pendingId == notificationId || runningId == notificationId)

    @Synchronized
    fun isCurrentDemotion(requestGeneration: Long): Boolean =
        requestGeneration != 0L && requestGeneration == generation && pendingId == null && runningId == null

    @Synchronized
    fun completeStart(notificationId: Int, requestGeneration: Long) {
        if (generation == requestGeneration && pendingId == notificationId) {
            pendingId = null
            runningId = notificationId
        }
    }

    @Synchronized
    fun startDispatchFailed(requestGeneration: Long) {
        if (generation == requestGeneration) pendingId = null
    }

    @Synchronized
    fun demotionDispatchFailed(requestGeneration: Long, stopService: () -> Unit) {
        if (generation == requestGeneration) {
            try {
                stopService()
                runningId = null
            } catch (failure: RuntimeException) {
                runningId = demotingId
                throw failure
            } finally {
                demotingId = null
            }
        }
    }

    @Synchronized
    fun invalidate(requestGeneration: Long) {
        if (generation == requestGeneration && pendingId != null) {
            pendingId = null
            runningId = null
        }
    }

    @Synchronized
    fun hasActiveRequest(): Boolean = pendingId != null || runningId != null

    @Synchronized
    fun cancel() {
        generation += 1L
        pendingId = null
        runningId = null
        demotingId = null
    }

    @Synchronized
    fun serviceDestroyed() {
        runningId = null
        demotingId = null
    }
}
