package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadDao
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Removes only unreferenced files with names created by the offline file store. */
internal class OfflineFileReconciler(
    private val dao: OfflineDownloadDao,
    private val directory: File,
    private val files: OfflineMediaFileStore = OfflineMediaFileStore(directory),
) {
    suspend fun reconcile(): Boolean {
        if (!Files.exists(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) return true
        check(Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) { "Offline storage directory is unavailable" }
        var retry = false
        val batch = mutableListOf<Pair<String, String>>()
        suspend fun reconcileBatch() {
            if (batch.isEmpty()) return
            OfflineItemCoordination.withStorage {
                val referenced = dao.referencedOfflineFiles(
                    batch.map { "${it.first}.partial" }, batch.map { "${it.first}.media" },
                ).mapTo(mutableSetOf()) { it.substringBeforeLast('.') }
                for ((id, suffix) in batch) {
                    currentCoroutineContext().ensureActive()
                    if (id in referenced) continue
                    val name = id + suffix
                    if (suffix == ".partial") {
                        files.discardStage(name)
                    } else {
                        val permit = files.deleteLease(name)
                        if (permit == null) retry = true else permit.use { files.discardMedia(name) }
                    }
                }
            }
            batch.clear()
        }
        Files.newDirectoryStream(directory.toPath()).use { entries ->
            for (entry in entries) {
                currentCoroutineContext().ensureActive()
                val name = entry.fileName.toString()
                val suffix = when {
                    name.endsWith(".partial") -> ".partial"
                    name.endsWith(".media") -> ".media"
                    else -> continue
                }
                val id = name.removeSuffix(suffix)
                if (runCatching { UUID.fromString(id).toString() != id }.getOrDefault(true)) continue
                if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) continue
                batch += id to suffix
                if (batch.size == 64) reconcileBatch()
            }
        }
        reconcileBatch()
        return !retry
    }
}
