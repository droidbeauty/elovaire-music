package elovaire.music.droidbeauty.app.data.library.network

import kotlinx.coroutines.Dispatchers

/** Checks public server extensions without sending account credentials. */
internal class OpenSubsonicCapabilitySelector(
    private val registry: NetworkFileSystemRegistry,
    private val clientFactory: (String) -> OpenSubsonicClient = { server -> OpenSubsonicClient(server, "capability-check", "") },
    private val apiKeyClientFactory: (String, String) -> OpenSubsonicClient = { server, key ->
        OpenSubsonicClient(server, "", "", apiKey = key)
    },
) {
    suspend fun supportsApiKey(server: String): Boolean = inspect {
        clientFactory(server).use { it.supportsApiKeyAuthentication() }
    }

    suspend fun resolveApiKeyAccount(sourceId: String, server: String, key: String, expectedUsername: String): String =
        inspect(sourceId) {
            val account = try {
                apiKeyClientFactory(server, key).use { it.apiKeyAccount() }
            } catch (_: IllegalArgumentException) {
                throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "Invalid OpenSubsonic API key")
            }
            if (expectedUsername.isNotBlank() && expectedUsername != account) {
                throw NetworkRemoteIoException(RemoteIoFailureKind.Authentication, "OpenSubsonic account does not match")
            }
            account
        }

    private suspend fun <T> inspect(sourceId: String? = null, block: () -> T): T = registry.withServerListingPermit {
        registry.requireListingAccess()
        val generation = registry.networkGeneration()
        val source = sourceId?.let(registry::source)
        val sourceGeneration = sourceId?.let(registry::sourceGeneration)
        val credentialGeneration = source?.let(registry::credentialGeneration)
        val result = runInterruptibleNetworkWork(Dispatchers.IO, block)
        registry.requireListingAccess()
        if (registry.networkGeneration() != generation) throw NetworkScanSupersededException()
        if (sourceId != null) {
            if (registry.source(sourceId) != source || registry.sourceGeneration(sourceId) != sourceGeneration) {
                throw NetworkScanSupersededException()
            }
            if (source != null && registry.credentialGeneration(source) != credentialGeneration) {
                throw NetworkScanSupersededException()
            }
        }
        result
    }
}
