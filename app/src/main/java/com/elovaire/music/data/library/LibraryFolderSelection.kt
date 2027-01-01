package elovaire.music.droidbeauty.app.data.library

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.core.net.toUri
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

data class LibraryFolderSelection(
    val uri: Uri?,
    val path: String,
    val displayName: String,
    val isDefaultMusicFolder: Boolean = false,
) {
    fun hasPersistedReadPermission(context: Context): Boolean {
        val targetUri = uri ?: return false
        return context.contentResolver.persistedUriPermissions.any { permission ->
            permission.uri == targetUri && permission.isReadPermission
        }
    }

    fun isAvailable(context: Context): Boolean {
        val pathDirectory = path.takeUnless(LibraryFolderSelectionResolver::isUriBackedPath)?.let(::File)
        return when {
            uri != null -> hasPersistedReadPermission(context)
            pathDirectory != null -> pathDirectory.exists() && pathDirectory.isDirectory
            else -> false
        }
    }
}

object LibraryFolderSelectionResolver {
    fun defaultMusicFolder(): LibraryFolderSelection {
        val musicDirectory = MediaFilePathResolver.defaultMusicDirectory()
        return LibraryFolderSelection(
            uri = null,
            path = musicDirectory.absolutePath,
            displayName = Environment.DIRECTORY_MUSIC,
            isDefaultMusicFolder = true,
        )
    }

    fun fromTreeUri(
        context: Context,
        uri: Uri,
    ): LibraryFolderSelection {
        val resolvedPath = resolveTreePath(context, uri).orEmpty()
        return LibraryFolderSelection(
            uri = uri,
            path = resolvedPath.ifBlank { uri.toString() },
            displayName = displayNameFor(uri, resolvedPath),
            isDefaultMusicFolder = false,
        )
    }

    fun normalize(selections: List<LibraryFolderSelection>): List<LibraryFolderSelection> {
        val seenUris = linkedSetOf<String>()
        val seenPaths = linkedSetOf<String>()
        val distinctSelections = selections.mapNotNull { selection ->
            val path = selection.path.trim().replace('\\', '/').trimEnd('/')
            val uri = selection.uri?.toString()?.trim().orEmpty()
            // Authorities are case-insensitive, but document IDs and provider-specific
            // URI payloads are opaque and must retain their exact identity.
            val uriKey = uri.takeIf(String::isNotBlank)?.let(::normalizedUriIdentity)
            val pathKey = path
                .takeIf { uriKey == null && it.isNotBlank() && !isUriBackedPath(it) }
            if (uriKey == null && pathKey == null) return@mapNotNull null
            if (uriKey != null && uriKey in seenUris) return@mapNotNull null
            if (pathKey != null && pathKey in seenPaths) return@mapNotNull null
            uriKey?.let(seenUris::add)
            pathKey?.let(seenPaths::add)
            selection.copy(
                path = path,
                displayName = selection.displayName.trim().ifBlank { path.substringAfterLast('/').ifBlank { "Music" } },
            )
        }
        if (seenPaths.size < 2) return distinctSelections
        // Check only actual ancestor boundaries. A SAF grant never subsumes a file root.
        return distinctSelections.filterNot { candidate ->
            if (candidate.uri != null) return@filterNot false
            val path = candidate.path
            var slash = path.lastIndexOf('/')
            while (slash >= 0) {
                if (path.substring(0, slash) in seenPaths) return@filterNot true
                slash = path.lastIndexOf('/', slash - 1)
            }
            false
        }
    }

    /**
     * A persisted grant is shared by every configuration entry with the same tree URI. The
     * grant may only be released after the last such entry has been removed.
     */
    internal fun isLastUriSelection(
        selection: LibraryFolderSelection,
        selections: Collection<LibraryFolderSelection>,
    ): Boolean {
        val uri = selection.uri ?: return false
        return selections.count { it.uri == uri } == 1
    }

    fun accessibleFileRoots(selections: List<LibraryFolderSelection>): List<File> {
        return selections.asSequence()
            .mapNotNull { selection -> selection.path.takeIf { it.isNotBlank() && !isUriBackedPath(it) }?.let(::File) }
            .filter { it.exists() && it.isDirectory }
            .distinctBy { it.absolutePath }
            .toList()
    }

    fun relativeRoots(selections: List<LibraryFolderSelection>): Set<String> {
        return selections.mapNotNullTo(linkedSetOf()) { selection ->
            if (selection.uri != null) return@mapNotNullTo null
            sharedStorageRelativePath(selection.path)
        }
    }

    fun normalizedPathKey(path: String): String {
        return path.trim().replace('\\', '/').trimEnd('/')
    }

    internal fun isSameOrChildPath(
        child: String,
        parent: String,
    ): Boolean {
        val normalizedChild = normalizedPathKey(child)
        val normalizedParent = normalizedPathKey(parent)
        return normalizedChild == normalizedParent || normalizedChild.startsWith("$normalizedParent/")
    }

    fun safSyntheticRoot(uri: Uri): String {
        val authority = uri.authority?.lowercase(Locale.ROOT).orEmpty()
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(uri) }
            .getOrNull()
        val identity = if (documentId != null) {
            "$authority\u0000$documentId"
        } else {
            normalizedUriIdentity(uri.toString())
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(identity.toByteArray(StandardCharsets.UTF_8))
        return "saf/${digest.toHexString()}"
    }

    fun isUriBackedPath(path: String): Boolean {
        return path.startsWith("content://", ignoreCase = true)
    }

    private fun normalizedUriIdentity(value: String): String {
        return runCatching {
            val parsed = value.toUri()
            buildString {
                parsed.scheme?.lowercase(Locale.ROOT)?.let {
                    append(it)
                    append(':')
                }
                parsed.authority?.lowercase(Locale.ROOT)?.let {
                    append("//")
                    append(it)
                }
                parsed.encodedPath?.let(::append)
                parsed.encodedQuery?.let {
                    append('?')
                    append(it)
                }
                parsed.encodedFragment?.let {
                    append('#')
                    append(it)
                }
            }.ifBlank { value }
        }.getOrDefault(value)
    }

    private fun resolveTreePath(
        context: Context,
        uri: Uri,
    ): String? {
        // Only ExternalStorageProvider uses volume:relative-path as a filesystem identity.
        if (uri.authority != "com.android.externalstorage.documents") return null
        val treeId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        if (':' !in treeId) return null
        val volume = treeId.substringBefore(':', "")
        val relativePath = treeId.substringAfter(':', "").trim('/')
        val base = when {
            volume.equals("primary", ignoreCase = true) -> MediaFilePathResolver.primarySharedStorageRoot()
            volume.isNotBlank() -> context.getExternalFilesDirs(null)
                .orEmpty()
                .mapNotNull { file ->
                    generateSequence(file) { it.parentFile }
                        .firstOrNull { candidate -> candidate.name.equals(volume, ignoreCase = true) }
                }
                .firstOrNull()
            else -> null
        } ?: return null
        return base.resolveContainedChild(relativePath.ifBlank { "." })?.absolutePath
    }

    private fun displayNameFor(
        uri: Uri,
        resolvedPath: String,
    ): String {
        resolvedPath.substringAfterLast('/').takeIf { it.isNotBlank() }?.let { return it }
        val treeId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
        return treeId.substringAfter(':', treeId)
            .substringAfterLast('/')
            .ifBlank { "Library folder" }
    }

    internal fun sharedStorageRelativePath(path: String): String? {
        val normalizedPath = path.trim().replace('\\', '/').trimEnd('/')
        val prefix = STORAGE_ROOT_REGEX.find("$normalizedPath/") ?: return null
        return normalizedPath.drop(prefix.value.length).trim('/').ifBlank { null }
    }

    private val STORAGE_ROOT_REGEX = Regex("^/(?:storage/emulated/[^/]+|storage/self/primary|storage/[^/]+|mnt/media_rw/[^/]+|sdcard)/")
}

private fun ByteArray.toHexString(): String = buildString(size * 2) {
    for (byte in this@toHexString) {
        append(((byte.toInt() ushr 4) and 0x0f).toString(16))
        append((byte.toInt() and 0x0f).toString(16))
    }
}
