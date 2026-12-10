package elovaire.music.droidbeauty.app.data.library.network

import kotlinx.coroutines.Dispatchers

internal data class SftpHostInspection(val endpoint: String, val fingerprint: String)

internal class SftpHostInspector(
    private val registry: NetworkFileSystemRegistry,
    private val inspectHost: (SftpEndpoint) -> String = SftpHostTrust::inspect,
) {
    suspend fun inspect(sourceId: String, server: String): SftpHostInspection = registry.withServerListingPermit {
        registry.requireListingAccess()
        val generation = registry.networkGeneration()
        val source = registry.source(sourceId)
        val sourceGeneration = registry.sourceGeneration(sourceId)
        val credentialGeneration = source?.let(registry::credentialGeneration)
        val result = runInterruptibleNetworkWork(Dispatchers.IO) {
            val endpoint = SftpEndpoint.parse(server)
            SftpHostInspection(endpoint.identity, inspectHost(endpoint))
        }
        registry.requireListingAccess()
        if (registry.networkGeneration() != generation || registry.source(sourceId) != source ||
            registry.sourceGeneration(sourceId) != sourceGeneration ||
            (source != null && registry.credentialGeneration(source) != credentialGeneration)
        ) throw NetworkScanSupersededException()
        result
    }
}
