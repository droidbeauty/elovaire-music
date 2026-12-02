package elovaire.music.droidbeauty.app.data.library.network

/** Durable opaque keys exclude source generations, passwords, validators, URLs and remote paths. */
internal object OfflineMediaIdentity {
    fun sourceScope(source: NetworkLibrarySource): String = fingerprint(
        "offline-source-v1", source.id, NetworkSourceIdentity.locationFingerprint(source),
        source.username, source.credentialKey,
    )

    fun itemKey(source: NetworkLibrarySource, path: String): String = fingerprint(
        "offline-item-v1", sourceScope(source), validatedPath(path),
    )

    fun revisionKey(identity: NetworkReadIdentity, path: String): String {
        val revisionFields = when (val revision = identity.revision) {
            is NetworkWebDavRevision -> listOf("webdav", revision.resourceUrl.orEmpty(), revision.etag, revision.totalLength.toString())
            is NetworkSmbRevision -> listOf("smb", revision.fileId.toString(), revision.creationTime.toString(),
                revision.writeTime.toString(), revision.changeTime.toString(), revision.totalLength.toString())
        }
        return fingerprint(*(
            listOf("offline-original-v1", sourceScope(identity.source), validatedPath(path)) + revisionFields
        ).toTypedArray())
    }

    private fun validatedPath(path: String): String =
        NetworkPathPolicy.validateRelativePath(path)?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("Invalid offline media path")

    private fun fingerprint(vararg fields: String): String =
        networkFingerprint(fields.joinToString("") { "${it.length}:$it" })
}
