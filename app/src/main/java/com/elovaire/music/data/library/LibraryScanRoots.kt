package elovaire.music.droidbeauty.app.data.library

import java.io.File

internal class LibraryScanRoots(
    selections: List<LibraryFolderSelection> = listOf(LibraryFolderSelectionResolver.defaultMusicFolder()),
) {
    @Volatile private var selectedFolders: List<LibraryFolderSelection> = LibraryFolderSelectionResolver.normalize(selections)
    private var cachedFilterFingerprintVersion: Int? = null
    private var cachedFilterFingerprint: String? = null

    @Synchronized
    fun setSelections(selections: List<LibraryFolderSelection>): Boolean {
        val normalized = LibraryFolderSelectionResolver.normalize(selections)
        if (selectedFolders == normalized) return false
        selectedFolders = normalized
        cachedFilterFingerprintVersion = null
        cachedFilterFingerprint = null
        return true
    }

    fun selections(): List<LibraryFolderSelection> = selectedFolders

    @Synchronized
    fun filterFingerprint(version: Int): String {
        if (cachedFilterFingerprintVersion == version) {
            return requireNotNull(cachedFilterFingerprint)
        }
        return buildString {
            fun field(value: String) {
                append(value.length).append(':').append(value)
            }
            field(version.toString())
            selectedFolders.forEach { selection ->
                field(selection.uri?.toString().orEmpty())
                field(selection.path.takeUnless(LibraryFolderSelectionResolver::isUriBackedPath).orEmpty())
                append(if (selection.isDefaultMusicFolder) '1' else '0')
            }
        }.also {
            cachedFilterFingerprintVersion = version
            cachedFilterFingerprint = it
        }
    }

    fun accessibleFileRoots(): List<File> {
        return LibraryFolderSelectionResolver.accessibleFileRoots(selectedFolders)
    }

    fun directFileRoots(): List<File> {
        return LibraryFolderSelectionResolver.accessibleFileRoots(
            selectedFolders.filter { it.uri == null },
        )
    }

    /**
     * MediaScanner repair is only useful for path-backed custom roots. The default Music source
     * is already represented by the authoritative MediaStore query, and SAF trees have their own
     * provider traversal; neither should trigger a recursive filesystem walk when folders change.
     */
    fun requiresMediaIndexRepair(): Boolean {
        return selectedFolders.any { it.uri == null && !it.isDefaultMusicFolder }
    }

    fun relativeRoots(): Set<String> {
        return LibraryFolderSelectionResolver.relativeRoots(selectedFolders)
    }

    /**
     * MediaStore can safely restrict results when every selected folder is a shared-storage path.
     * The default Music root and SAF trees keep their existing provider behavior.
     */
    fun mediaStoreQueryRelativeRoots(): Set<String>? {
        val folders = selectedFolders
        if (folders.isEmpty()) return emptySet()
        // Every root must be representable, otherwise a partial SQL filter loses rows.
        // Leave headroom for generation bindings under the legacy 999-parameter limit.
        val roots = linkedSetOf<String>()
        for (folder in folders) {
            if (folder.uri != null || folder.isDefaultMusicFolder) return null
            roots += LibraryFolderSelectionResolver.sharedStorageRelativePath(folder.path) ?: return null
            if (roots.size > 330) return null
        }
        return roots
    }

    fun normalizedFileRootPaths(): Set<String> {
        return accessibleFileRoots()
            .map { normalizeAbsolutePath(it.absolutePath) }
            .toSet()
    }

    fun explicitCustomFileRootPaths(): Set<String> {
        return selectedFolders
            .filterNot(LibraryFolderSelection::isDefaultMusicFolder)
            .mapNotNull { selection ->
                selection.path
                    .takeIf { it.isNotBlank() && !LibraryFolderSelectionResolver.isUriBackedPath(it) }
                    ?.let(::normalizeAbsolutePath)
            }
            .toSet()
    }

    fun explicitCustomRelativeRoots(): Set<String> {
        return LibraryFolderSelectionResolver.relativeRoots(
            selectedFolders.filterNot(LibraryFolderSelection::isDefaultMusicFolder),
        )
    }

    fun safTreeSelections(): List<LibraryFolderSelection> {
        return selectedFolders.filter { it.uri != null }
    }

    fun hasSafSelections(): Boolean = selectedFolders.any { it.uri != null }

    fun canIncludeUnscopedMediaStoreRows(): Boolean =
        selectedFolders.singleOrNull()?.let {
            it.uri == null && it.isDefaultMusicFolder
        } == true

    private fun normalizeAbsolutePath(path: String): String {
        return normalizeLibraryAbsolutePath(path).orEmpty()
    }
}

internal fun normalizeLibraryAbsolutePath(path: String): String? = path
    .trim()
    .replace('\\', '/')
    .trimEnd('/')
    .takeIf(String::isNotBlank)

internal fun normalizeLibraryRelativePath(path: String?): String? = path
    ?.trim()
    ?.replace('\\', '/')
    ?.trim('/')
    ?.takeIf(String::isNotBlank)
