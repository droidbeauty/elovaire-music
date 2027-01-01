package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.core.runBestEffort
import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class NetworkSourceMutationOutcome(
    val probeResult: NetworkProbeResult,
    val refreshRequired: Boolean,
)

internal interface NetworkSourceMutationBackend {
    suspend fun save(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
    ): NetworkSourceMutationOutcome

    suspend fun remove(source: NetworkLibrarySource)
}

/** Applies one already-serialized source mutation while preserving journal ordering. */
internal class NetworkSourceCoordinator(
    private val sourceStore: NetworkLibrarySourceStore,
    private val credentialStoreProvider: () -> NetworkCredentialStore,
    private val registryProvider: () -> NetworkFileSystemRegistry,
    private val inventoryStore: NetworkInventoryStore,
    private val mutationJournal: NetworkSourceMutationJournal,
    private val beginCacheMutation: ((String) -> Closeable)? = null,
    private val reconcileOfflineOwnership: (suspend (String, NetworkLibrarySource?) -> Unit)? = null,
    private val purgeServerArtwork: (suspend (String) -> Unit)? = null,
) : NetworkSourceMutationBackend {
    private val mutationMutex = Mutex()

    override suspend fun save(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
    ): NetworkSourceMutationOutcome {
        val saved = mutationMutex.withLock {
            OfflineItemCoordination.withSource(source.id) { saveLocked(source, credentials) }
        }
        return NetworkSourceMutationOutcome(
            probeResult = networkOperationResult(
                attempt = { registryProvider().probeBlocking(saved.source, saved.credentials) },
                onFailure = { failure ->
                    NetworkProbeResult(
                        availability = failure.remoteIoFailureKind().toNetworkAvailability(),
                        message = failure::class.simpleName,
                    )
                },
            ),
            refreshRequired = saved.refreshRequired,
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun saveLocked(
        source: NetworkLibrarySource,
        credentials: NetworkCredentials,
    ): PersistedNetworkSourceSave {
        val credentialStore = credentialStoreProvider()
        val previousSource = sourceStore.sources.value.firstOrNull { it.id == source.id }
        val previousResult = credentialStore.read(
            sourceId = source.id,
            key = previousSource?.credentialKey ?: source.credentialKey,
        )
        val previous = when (previousResult) {
            NetworkCredentialReadResult.Missing -> null
            is NetworkCredentialReadResult.Available -> previousResult.credentials.also {
                credentialStore.migrateIfNeeded(source.id, previousSource?.credentialKey ?: source.credentialKey, previousResult)
            }
            NetworkCredentialReadResult.KeyUnavailable,
            is NetworkCredentialReadResult.Corrupt,
            -> if (credentials.password.isBlank() && credentials.privateKey.isNullOrBlank() && credentials.apiKey.isNullOrBlank()) {
                throw IllegalStateException("Stored network credentials are unavailable; enter the password again")
            } else {
                null
            }
        }
        val normalizedInput = sourceStore.normalized(source)
        requireSafeCredentialReuse(previousSource, normalizedInput, credentials, previous)
        val effectiveCredentials = retainedNetworkCredentials(credentials, previous)
        requireApprovedSftpHost(normalizedInput)
        val credentialKey = if (shouldRotateCredentialKey(
                previousSource = previousSource,
                requestedKey = normalizedInput.credentialKey,
                previousCredentials = previous,
                newCredentials = effectiveCredentials,
            )
        ) {
            sourceStore.newCredentialKey()
        } else {
            normalizedInput.credentialKey
        }
        val normalized = normalizedInput.copy(
            username = effectiveCredentials.username.trim(),
            credentialKey = credentialKey,
        )
        check(!hasCredentialKeyConflict(sourceStore.sources.value, normalized)) {
            "Credential key is already assigned to another network source"
        }
        val changed = previousSource != normalized || previous != effectiveCredentials
        return (if (changed) beginCacheMutation?.invoke(source.id) else null).use {
            mutationJournal.prepareSave(
                sourceId = normalized.id,
                previousCredentialKey = previousSource?.credentialKey,
                newCredentialKey = normalized.credentialKey,
                previousLocationFingerprint = previousSource?.let(NetworkSourceIdentity::locationFingerprint),
                newLocationFingerprint = NetworkSourceIdentity.locationFingerprint(normalized),
                newConfigurationFingerprint = NetworkSourceIdentity.configurationFingerprint(normalized),
            )
            credentialStore.put(normalized.id, normalized.credentialKey, effectiveCredentials)
            mutationJournal.markPhase(normalized.id, NetworkSourceMutationPhase.CredentialPersisted)
            try {
                sourceStore.upsert(normalized)
            } catch (cancelled: CancellationException) {
                // The source may already be durable when withContext resumes into a cancelled
                // caller. Leave the marker and credentials for recovery to reconcile.
                throw cancelled
            } catch (failure: RuntimeException) {
                val rollbackComplete = runCatching {
                    if (previous != null && previousSource?.credentialKey == normalized.credentialKey) {
                        credentialStore.put(normalized.id, normalized.credentialKey, previous)
                    } else if (sourceStore.sources.value.none {
                        it.id != normalized.id && it.credentialKey == normalized.credentialKey
                    }) {
                        credentialStore.remove(normalized.credentialKey)
                    }
                }.isSuccess
                if (rollbackComplete) {
                    runBestEffort { mutationJournal.clear(normalized.id) }
                }
                throw failure
            }
            mutationJournal.markPhase(normalized.id, NetworkSourceMutationPhase.SourcePersisted)
            if (previousSource != null && previousSource.credentialKey != normalized.credentialKey) {
                unreferencedCredentialKeys(sourceStore.sources.value, listOf(previousSource.credentialKey))
                    .forEach(credentialStore::remove)
            }
            mutationJournal.markPhase(normalized.id, NetworkSourceMutationPhase.CredentialsCleaned)
            if (previousSource != null && previousSource.copy(name = normalized.name, enabled = normalized.enabled) != normalized) {
                inventoryStore.remove(source.id)
            }
            if (previousSource != null && (serverInventoryScope(previousSource) != serverInventoryScope(normalized) ||
                    previous != effectiveCredentials)) {
                purgeServerArtwork?.invoke(source.id)
            }
            mutationJournal.markPhase(normalized.id, NetworkSourceMutationPhase.InventoryInvalidated)
            if (previousSource != normalized || previous != effectiveCredentials) {
                registryProvider().invalidate(source.id)
            }
            mutationJournal.markPhase(normalized.id, NetworkSourceMutationPhase.RuntimeInvalidated)
            reconcileOfflineOwnership?.invoke(normalized.id, normalized)
            mutationJournal.clear(normalized.id)
            PersistedNetworkSourceSave(
                source = normalized,
                credentials = effectiveCredentials,
                refreshRequired = changed,
            )
        }
    }

    override suspend fun remove(source: NetworkLibrarySource) = mutationMutex.withLock {
        OfflineItemCoordination.withSource(source.id) { removeLocked(source) }
    }

    private suspend fun removeLocked(source: NetworkLibrarySource) {
        beginCacheMutation?.invoke(source.id).use {
            val currentSource = sourceStore.sources.value.firstOrNull { it.id == source.id }
            mutationJournal.prepareRemove(currentSource ?: source)
            registryProvider().invalidate(source.id)
            mutationJournal.markPhase(source.id, NetworkSourceMutationPhase.RuntimeInvalidated)
            sourceStore.remove(source.id)
            try {
                purgeServerArtwork?.invoke(source.id)
            } finally {
                // Close the window in which an in-flight artwork load saw the source before removal.
                registryProvider().invalidate(source.id)
            }
            mutationJournal.markPhase(source.id, NetworkSourceMutationPhase.SourceRemoved)
            inventoryStore.remove(source.id)
            mutationJournal.markPhase(source.id, NetworkSourceMutationPhase.InventoryRemoved)
            val keys = listOfNotNull(source.credentialKey, currentSource?.credentialKey)
            unreferencedCredentialKeys(sourceStore.sources.value, keys).forEach(credentialStoreProvider()::remove)
            reconcileOfflineOwnership?.invoke(source.id, null)
            mutationJournal.clear(source.id)
        }
    }
}

private fun requireApprovedSftpHost(source: NetworkLibrarySource) {
    if (source.protocol != NetworkLibraryProtocol.Sftp) return
    val endpoint = SftpEndpoint.parse(source.server)
    require(source.sftpTrustEndpoint == endpoint.identity &&
        source.sftpHostKeyFingerprint?.let(SftpHostTrust::isValidFingerprint) == true) {
        "SFTP host key approval is required for this server"
    }
}

private data class PersistedNetworkSourceSave(
    val source: NetworkLibrarySource,
    val credentials: NetworkCredentials,
    val refreshRequired: Boolean,
)

internal fun requireSafeCredentialReuse(
    previousSource: NetworkLibrarySource?,
    requestedSource: NetworkLibrarySource,
    requested: NetworkCredentials,
    previous: NetworkCredentials?,
) {
    if (previousSource == null || previous == null || requested.password.isNotBlank() ||
        !requested.privateKey.isNullOrBlank() || !requested.apiKey.isNullOrBlank()
    ) return
    val structuredProtocols = setOf(NetworkLibraryProtocol.Sftp, NetworkLibraryProtocol.OpenSubsonic, NetworkLibraryProtocol.Jellyfin)
    if (previousSource.protocol !in structuredProtocols && requestedSource.protocol !in structuredProtocols) return
    require(previousSource.protocol == requestedSource.protocol &&
        previousSource.server == requestedSource.server &&
        previousSource.username == requested.username.trim().ifBlank { previous.username.trim() }) {
        "Stored credentials cannot be reused for a different server or account"
    }
}

internal fun retainedNetworkCredentials(requested: NetworkCredentials, previous: NetworkCredentials?): NetworkCredentials =
    if (requested.password.isBlank() && requested.privateKey.isNullOrBlank() && requested.apiKey.isNullOrBlank() && previous != null) {
        previous.copy(
            username = requested.username.ifBlank { previous.username },
            domain = requested.domain ?: previous.domain,
        )
    } else {
        requested
    }

internal fun hasCredentialKeyConflict(
    sources: List<NetworkLibrarySource>,
    candidate: NetworkLibrarySource,
): Boolean = sources.any { it.id != candidate.id && it.credentialKey == candidate.credentialKey }

internal fun unreferencedCredentialKeys(sources: List<NetworkLibrarySource>, keys: List<String>): List<String> {
    val referenced = sources.mapTo(hashSetOf(), NetworkLibrarySource::credentialKey)
    return keys.distinct().filterNot(referenced::contains)
}

internal fun shouldRotateCredentialKey(
    previousSource: NetworkLibrarySource?,
    requestedKey: String,
    previousCredentials: NetworkCredentials?,
    newCredentials: NetworkCredentials,
): Boolean = previousSource != null &&
    previousSource.credentialKey == requestedKey &&
    previousCredentials != newCredentials
