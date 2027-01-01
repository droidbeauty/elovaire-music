package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.data.library.db.OfflineMediaEntity

/** Durable opaque keys exclude source generations, passwords, validators, URLs and remote paths. */
internal object OfflineMediaIdentity {
    fun sourceScope(source: NetworkLibrarySource): String = source.offlineScope

    internal fun computeSourceScope(source: NetworkLibrarySource): String = networkFieldFingerprint(
        "offline-source-v1", source.id, NetworkSourceIdentity.locationFingerprint(source),
        source.username, source.credentialKey,
    )

    fun itemKey(source: NetworkLibrarySource, path: String): String = networkFieldFingerprint(
        "offline-item-v1", sourceScope(source), validatedPath(path),
    )

    fun itemKey(source: NetworkLibrarySource, resource: NetworkResourceReference): String = when (resource) {
        is NetworkResourceReference.FilePath -> itemKey(source, resource.path)
        is NetworkResourceReference.ServerItem -> networkFieldFingerprint("offline-server-item-v1", sourceScope(source), validatedItem(resource.itemId))
    }

    fun revisionKey(identity: NetworkReadIdentity, path: String): String {
        val scope = sourceScope(identity.source)
        val relativePath = validatedPath(path)
        return when (val revision = identity.revision) {
            is NetworkWebDavRevision -> networkFieldFingerprint(
                "offline-original-v1", scope, relativePath, "webdav", revision.resourceUrl.orEmpty(),
                revision.etag, revision.totalLength.toString(),
            )
            is NetworkSmbRevision -> networkFieldFingerprint(
                "offline-original-v1", scope, relativePath, "smb", revision.fileId.toString(),
                revision.creationTime.toString(), revision.writeTime.toString(), revision.changeTime.toString(),
                revision.totalLength.toString(),
            )
            is NetworkServerRevision -> throw IllegalArgumentException("Server items require a server item identity")
        }
    }

    fun revisionKey(identity: NetworkReadIdentity, resource: NetworkResourceReference): String = when (resource) {
        is NetworkResourceReference.FilePath -> revisionKey(identity, resource.path)
        is NetworkResourceReference.ServerItem -> {
            val revision = identity.revision as? NetworkServerRevision
                ?: throw IllegalArgumentException("Server item revision is unavailable")
            require(revision.itemId == resource.itemId)
            networkFieldFingerprint("offline-server-original-v1", sourceScope(identity.source), validatedItem(resource.itemId),
                revision.representation, revision.etag, revision.totalLength.toString())
        }
    }

    fun resource(media: OfflineMediaEntity): NetworkResourceReference {
        val item = media.serverItemId
        return if (item != null) {
            require(media.relativePath.isEmpty())
            NetworkResourceReference.ServerItem(validatedItem(item))
        } else {
            NetworkResourceReference.FilePath(validatedPath(media.relativePath))
        }
    }

    private fun validatedPath(path: String): String =
        NetworkPathPolicy.validateRelativePath(path)?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("Invalid offline media path")

    private fun validatedItem(itemId: String): String = itemId.takeIf {
        it.isNotBlank() && it.length <= 2048 && it.none(Char::isISOControl)
    } ?: throw IllegalArgumentException("Invalid offline server item")
}
