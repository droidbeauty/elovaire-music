package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import elovaire.music.droidbeauty.app.core.allowStrictModeDiskReads
import elovaire.music.droidbeauty.app.data.settings.commitChanges
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal class NetworkLibrarySourceStore(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val preferences = allowStrictModeDiskReads {
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    }
    private val mutationLock = Any()
    private val generations = mutableMapOf<String, Long>()
    private var generationSequence = 0L
    private val _sources = MutableStateFlow(allowStrictModeDiskReads(::load))
    val sources: StateFlow<List<NetworkLibrarySource>> = _sources.asStateFlow()

    fun generation(sourceId: String): Long = synchronized(mutationLock) {
        generations[sourceId] ?: 0L
    }

    fun isCurrent(source: NetworkLibrarySource, generation: Long): Boolean = synchronized(mutationLock) {
        (generations[source.id] ?: 0L) == generation && _sources.value.firstOrNull { it.id == source.id } == source
    }

    internal fun normalized(source: NetworkLibrarySource): NetworkLibrarySource = source.copy(
        name = source.name.trim().ifBlank { source.server.trim() },
        server = source.server.trim(),
        shareOrPath = NetworkPathPolicy.normalizeRelativePath(source.shareOrPath),
        username = source.username.trim(),
        credentialKey = source.credentialKey.trim().ifBlank { "network-credential-${source.id}" },
    )

    suspend fun upsert(source: NetworkLibrarySource): NetworkLibrarySource = withContext(ioDispatcher) {
        synchronized(mutationLock) {
            val normalized = normalized(source)
            val previous = _sources.value.firstOrNull { it.id == normalized.id }
            check(
                _sources.value.none { it.id != normalized.id && it.credentialKey == normalized.credentialKey },
            ) { "Credential key is already assigned to another network source" }
            val next = (_sources.value.filterNot { it.id == normalized.id } + normalized)
                .sortedBy { it.name.lowercase() }
            save(next)
            _sources.value = next
            if (previous != normalized) {
                generationSequence += 1L
                generations[normalized.id] = generationSequence
            }
            normalized
        }
    }

    fun create(
        name: String,
        protocol: NetworkLibraryProtocol,
        server: String,
        shareOrPath: String,
        username: String,
    ): NetworkLibrarySource {
        return NetworkLibrarySource(
            id = UUID.randomUUID().toString(),
            name = name,
            protocol = protocol,
            server = server,
            shareOrPath = shareOrPath,
            username = username,
            credentialKey = newCredentialKey(),
        )
    }

    internal fun newCredentialKey(): String = "network-credential-${UUID.randomUUID()}"

    suspend fun remove(sourceId: String) = withContext(ioDispatcher) {
        synchronized(mutationLock) {
            val next = _sources.value.filterNot { it.id == sourceId }
            save(next)
            _sources.value = next
            generations.remove(sourceId)
        }
    }

    private fun load(): List<NetworkLibrarySource> {
        val root = runCatching {
            JSONObject(preferences.getString(KEY_SOURCES, "{}") ?: "{}")
        }.getOrNull() ?: return emptyList()
        if (root.optInt("version", 0) != STORAGE_VERSION) return emptyList()
        val array = root.optJSONArray("sources") ?: return emptyList()
        return buildList {
            repeat(array.length()) { index ->
                val item = array.optJSONObject(index) ?: return@repeat
                val protocol = runCatching {
                    NetworkLibraryProtocol.valueOf(item.optString("protocol"))
                }.getOrNull() ?: return@repeat
                val id = item.optString("id").takeIf(String::isNotBlank) ?: return@repeat
                val server = item.optString("server").trim().takeIf(String::isNotBlank) ?: return@repeat
                add(
                    NetworkLibrarySource(
                        id = id,
                        name = item.optString("name").ifBlank { server },
                        protocol = protocol,
                        server = server,
                        shareOrPath = NetworkPathPolicy.normalizeRelativePath(item.optString("shareOrPath")),
                        username = item.optString("username"),
                        credentialKey = item.optString("credentialKey").ifBlank { "network-credential-$id" },
                        enabled = item.optBoolean("enabled", true),
                        sftpHostKeyFingerprint = item.optString("sftpHostKeyFingerprint").takeIf(String::isNotBlank),
                        sftpTrustEndpoint = item.optString("sftpTrustEndpoint").takeIf(String::isNotBlank),
                        serverLibraryId = item.optString("serverLibraryId").takeIf(String::isNotBlank),
                    ),
                )
            }
        }.sortedBy { it.name.lowercase() }
    }

    private fun save(sources: List<NetworkLibrarySource>) {
        val array = JSONArray()
        sources.forEach { source ->
            array.put(
                JSONObject()
                    .put("id", source.id)
                    .put("name", source.name)
                    .put("protocol", source.protocol.name)
                    .put("server", source.server)
                    .put("shareOrPath", source.shareOrPath)
                    .put("username", source.username)
                    .put("credentialKey", source.credentialKey)
                    .put("enabled", source.enabled)
                    .put("sftpHostKeyFingerprint", source.sftpHostKeyFingerprint)
                    .put("sftpTrustEndpoint", source.sftpTrustEndpoint)
                    .put("serverLibraryId", source.serverLibraryId),
            )
        }
        check(preferences.edit().commitChanges {
            putString(
                KEY_SOURCES,
                JSONObject()
                    .put("version", STORAGE_VERSION)
                    .put("sources", array)
                    .toString(),
            )
        }) { "Unable to persist network library sources" }
    }

    private companion object {
        const val PREFERENCES = "network_library_sources_v1"
        const val KEY_SOURCES = "sources"
        const val STORAGE_VERSION = 1
    }
}
