package elovaire.music.droidbeauty.app.data.library.network

import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadDao
import elovaire.music.droidbeauty.app.data.library.db.OfflineDownloadState
import java.io.Closeable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Removal is idempotent and keeps its Room marker until all owned files have been removed. */
internal class OfflineRemovalEngine(
    private val dao: OfflineDownloadDao,
    private val files: OfflineMediaFileStore,
) {
    suspend fun remove(itemKey: String, requestId: String): Boolean = OfflineItemCoordination.withItem(itemKey) {
        OfflineItemCoordination.withOwnership(itemKey) ownership@{
            val download = dao.download(itemKey) ?: return@ownership true
            if (download.requestId != requestId || download.state != OfflineDownloadState.Removing.name || dao.pinCount(itemKey) != 0) {
                return@ownership true
            }
            val mediaName = dao.media(itemKey)?.fileName
            val stageName = download.stageName
            val names = listOfNotNull(mediaName, stageName?.let(files::mediaNameForStage)).distinct()
            val permits = mutableListOf<Closeable>()
            try {
                for (name in names) {
                    val permit = files.deleteLease(name) ?: return@ownership false
                    permits += permit
                }
                // Once deletion begins, finish updating Room before releasing ownership in this process.
                withContext(NonCancellable) {
                    if (stageName != null) files.discardStage(stageName)
                    names.forEach(files::discardMedia)
                    check(dao.deleteUnpinned(itemKey) == 1) { "Offline ownership changed during removal" }
                }
                true
            } finally {
                permits.asReversed().forEach(Closeable::close)
            }
        }
    }
}
