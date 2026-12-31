package elovaire.music.droidbeauty.app.data.mutation

import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import elovaire.music.droidbeauty.app.core.backend.NoOpBackendEventSink
import elovaire.music.droidbeauty.app.data.library.db.ElovaireDatabase
import elovaire.music.droidbeauty.app.data.library.network.NetworkResourceUri
import elovaire.music.droidbeauty.app.domain.kernel.MediaMutationStatus
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.quality.deleteTestOwnedRows
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MediaFileMutationRecoveryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver
    private val databaseName = "media-file-mutation-recovery-test.db"
    private lateinit var database: ElovaireDatabase
    private val journals = mutableListOf<MediaMutationJournal>()
    private val insertedUris = mutableListOf<Uri>()
    private val backups = mutableListOf<File>()

    @Before
    fun setUp() {
        context.deleteDatabase(databaseName)
        openDatabase()
    }

    @After
    fun tearDown() {
        journals.forEach(MediaMutationJournal::close)
        database.close()
        context.deleteDatabase(databaseName)
        backups.forEach(File::delete)
        resolver.deleteTestOwnedRows(insertedUris, "media mutation recovery")
    }

    @Test
    fun networkRecoveryKeepsBothCopiesUntilTemporaryIsResolved() = runBlocking {
        val journal = journal()
        val backup = File.createTempFile("network-backup-", ".mp3", context.cacheDir).apply { writeText("original") }
        val replacement = File.createTempFile("network-replacement-", ".mp3", context.cacheDir).apply { writeText("replacement") }
        backups += backup
        backups += replacement
        val id = journal.create(MediaMutationOperation(type = MediaMutationType.TagEdit,
            uri = NetworkResourceUri.create("source", "Music/song.mp3")))
        listOf(MediaMutationStatus.PreflightPassed, MediaMutationStatus.TempWritten, MediaMutationStatus.TempVerified)
            .forEach { journal.mark(id, it) }
        journal.retainBackup(id, backup, replacement, "source-fingerprint")
        journal.recordNetworkTemporary(id, "Music/.elovaire-edit.tmp")
        val saved = checkNotNull(database.mediaMutationDao().mutation(id))
        assertEquals(replacement.absolutePath, saved.recoveryReplacementPath)
        assertEquals("source-fingerprint", saved.recoveryNetworkSourceFingerprint)
        assertEquals("Music/.elovaire-edit.tmp", saved.recoveryNetworkTemporaryPath)
        assertThrows(IllegalStateException::class.java) { runBlocking { journal.clearBackup(id, backup) } }
        journal.close()
        val reopened = journal()
        val localRecovery = reopened.recoverIncomplete() as MediaMutationRecoveryResult.Success
        assertEquals(0, localRecovery.remainingCount)
        assertEquals(id, database.mediaMutationDao().recoverableNetworkMutations(1).single().mutationId)
        assertEquals("Music/.elovaire-edit.tmp", database.mediaMutationDao().mutation(id)?.recoveryNetworkTemporaryPath)
        reopened.resolveNetworkTemporary(id, "Music/.elovaire-edit.tmp")
        reopened.clearBackup(id, backup)
        val cleared = checkNotNull(database.mediaMutationDao().mutation(id))
        assertNull(cleared.recoveryBackupPath)
        assertNull(cleared.recoveryReplacementPath)
        assertNull(cleared.recoveryNetworkSourceFingerprint)
        assertTrue(database.mediaMutationDao().recoverableNetworkMutations(1).isEmpty())
    }

    @Test
    fun interruptedInPlaceWriteRetainsBackupAndRecoversAfterReopen() = runBlocking {
        val song = fixtureSong()
        val original = read(song.uri)
        val journal = journal()
        val faults = MediaMutationFaultInjector { phase ->
            if (phase == MediaMutationTransactionPhase.OriginalCommitted) {
                resolver.openOutputStream(song.uri, "rwt")!!.use { it.write(0) }
                throw InterruptedWrite()
            }
        }
        val transaction = VerifiedMediaFileMutationTransaction(
            MediaFileMutationRunner(context, "media-recovery-test", faults), journal, faults,
        )
        assertThrows(InterruptedWrite::class.java) {
            runBlocking {
                transaction.execute(
                    song, operation(song),
                    mutateWorkingCopy = { it.appendBytes(byteArrayOf(1, 2, 3)) },
                    verifyWorkingCopy = {},
                )
            }
        }
        val pending = database.mediaMutationDao().recoverableLocalMutations(10).single()
        val backup = File(checkNotNull(pending.recoveryBackupPath)).also(backups::add)
        assertEquals(MediaMutationStatus.TempVerified.name, pending.status)
        assertArrayEquals(original, backup.readBytes())
        assertEquals(1, read(song.uri).size)
        val maintenanceResult = journal().recoverIncomplete() as MediaMutationRecoveryResult.Success
        assertEquals(0, maintenanceResult.recoveredCount)
        assertEquals(1, maintenanceResult.remainingCount)

        journals.forEach(MediaMutationJournal::close)
        database.close()
        openDatabase()
        val failingRecovery = journal(MediaMutationFaultInjector { phase ->
            if (phase == MediaMutationTransactionPhase.OriginalOverwrite) throw IOException("Provider unavailable")
        })
        assertTrue(failingRecovery.recoverIncomplete() is MediaMutationRecoveryResult.Failure)
        assertArrayEquals(original, backup.readBytes())
        assertEquals(backup.path, database.mediaMutationDao().mutation(pending.mutationId)?.recoveryBackupPath)

        // A failed rollback is terminal for the edit, but its recovery material must stay discoverable.
        database.mediaMutationDao().upsertMutation(pending.copy(status = MediaMutationStatus.Failed.name, updatedAtMs = 0))
        assertEquals(0, database.persistenceMaintenanceDao().deleteTerminalMutationsBefore(Long.MAX_VALUE))
        assertEquals(1, database.mediaMutationDao().recoverableLocalMutationCount())
        val recovery = journal()
        assertEquals(1, (recovery.recoverIncomplete() as MediaMutationRecoveryResult.Success).recoveredCount)
        assertArrayEquals(original, read(song.uri))
        assertNull(database.mediaMutationDao().mutation(pending.mutationId)?.recoveryBackupPath)
        assertEquals(MediaMutationStatus.Cancelled.name, database.mediaMutationDao().mutation(pending.mutationId)?.status)
        assertFalse(backup.exists())
        assertEquals(0, (recovery.recoverIncomplete() as MediaMutationRecoveryResult.Success).recoveredCount)
    }

    @Test
    fun verifiedWriteSurvivesRecoveryWithoutRestoringOldBytes() = runBlocking {
        val song = fixtureSong()
        val runner = MediaFileMutationRunner(context)
        val backup = runner.copySongToTemp(song, "backup").also(backups::add)
        val replacement = read(song.uri) + byteArrayOf(1, 2, 3)
        val journal = journal()
        val id = journal.create(operation(song))
        listOf(MediaMutationStatus.PreflightPassed, MediaMutationStatus.TempWritten, MediaMutationStatus.TempVerified)
            .forEach { journal.mark(id, it) }
        journal.retainBackup(id, backup)
        resolver.openOutputStream(song.uri, "rwt")!!.use { it.write(replacement) }
        journal.mark(id, MediaMutationStatus.Committed)
        journal.mark(id, MediaMutationStatus.PersistedVerified)
        journal.close()
        database.close()
        openDatabase()

        assertEquals(1, (journal().recoverIncomplete() as MediaMutationRecoveryResult.Success).recoveredCount)
        assertArrayEquals(replacement, read(song.uri))
        assertEquals(MediaMutationStatus.Completed.name, database.mediaMutationDao().mutation(id)?.status)
        assertNull(database.mediaMutationDao().mutation(id)?.recoveryBackupPath)
        assertFalse(backup.exists())
    }

    @Test
    fun successfulTransactionClearsRecoveryMaterial() = runBlocking {
        val song = fixtureSong()
        val journal = journal()
        val runner = MediaFileMutationRunner(context, "media-recovery-test")
        val result = VerifiedMediaFileMutationTransaction(runner, journal, NoOpMediaMutationFaultInjector).execute(
            song, operation(song),
            mutateWorkingCopy = { it.appendBytes(byteArrayOf(1, 2, 3)) },
            verifyWorkingCopy = {},
        )
        assertTrue(result is VerifiedMediaFileMutationResult.Success)
        val id = (result as VerifiedMediaFileMutationResult.Success).mutationId!!
        assertEquals(MediaMutationStatus.Completed.name, database.mediaMutationDao().mutation(id)?.status)
        assertNull(database.mediaMutationDao().mutation(id)?.recoveryBackupPath)
        assertEquals(0, database.mediaMutationDao().recoverableLocalMutationCount())
    }

    @Test
    fun rejectedRetryPreservesActiveMutationAndItsRecoveryBackup() = runBlocking {
        val song = fixtureSong()
        val runner = MediaFileMutationRunner(context)
        val backup = runner.copySongToTemp(song, "backup").also(backups::add)
        val journal = journal()
        val id = journal.create(operation(song))
        listOf(MediaMutationStatus.PreflightPassed, MediaMutationStatus.TempWritten, MediaMutationStatus.TempVerified)
            .forEach { journal.mark(id, it) }
        journal.retainBackup(id, backup)

        val result = VerifiedMediaFileMutationTransaction(runner, journal, NoOpMediaMutationFaultInjector).execute(
            song, operation(song), mutationId = id,
            mutateWorkingCopy = {}, verifyWorkingCopy = {},
        )

        assertTrue(result is VerifiedMediaFileMutationResult.Failure)
        val pending = checkNotNull(database.mediaMutationDao().mutation(id))
        assertEquals(MediaMutationStatus.TempVerified.name, pending.status)
        assertEquals(backup.absolutePath, pending.recoveryBackupPath)
        assertTrue(backup.exists())
        journal.close()
        assertEquals(1, (journal().recoverIncomplete() as MediaMutationRecoveryResult.Success).recoveredCount)
        assertFalse(backup.exists())
    }

    @Test
    fun cleanupCannotClearAnotherBackupsJournalEntry() = runBlocking {
        val song = fixtureSong()
        val runner = MediaFileMutationRunner(context)
        val backup = runner.copySongToTemp(song, "backup").also(backups::add)
        val other = runner.copySongToTemp(song, "other").also(backups::add)
        val journal = journal()
        val id = journal.create(operation(song))
        listOf(MediaMutationStatus.PreflightPassed, MediaMutationStatus.TempWritten, MediaMutationStatus.TempVerified)
            .forEach { journal.mark(id, it) }
        journal.retainBackup(id, backup)

        journal.clearBackup(id, other)
        assertEquals(backup.absolutePath, database.mediaMutationDao().mutation(id)?.recoveryBackupPath)
        journal.clearBackup(id, backup)
        assertNull(database.mediaMutationDao().mutation(id)?.recoveryBackupPath)
    }

    @Test
    fun failureBeforeWriteCallbackStillRestoresTruncatedProviderFile() = runBlocking {
        val song = fixtureSong()
        val original = read(song.uri)
        var injected = false
        val faults = MediaMutationFaultInjector { phase ->
            if (phase == MediaMutationTransactionPhase.OriginalOverwrite && !injected) {
                injected = true
                resolver.openOutputStream(song.uri, "rwt")!!.use { it.write(0) }
                throw IOException("Provider failed after truncation")
            }
        }
        val result = VerifiedMediaFileMutationTransaction(
            MediaFileMutationRunner(context, "media-recovery-test", faults), journal(), faults,
        ).execute(
            song, operation(song), mutateWorkingCopy = {}, verifyWorkingCopy = {},
        )
        assertTrue(result is VerifiedMediaFileMutationResult.Failure)
        assertFalse((result as VerifiedMediaFileMutationResult.Failure).rollbackFailed)
        assertArrayEquals(original, read(song.uri))
        assertEquals(0, database.mediaMutationDao().recoverableLocalMutationCount())
    }

    @Test
    fun interruptedRollbackOfVerifiedWriteRemainsRecoverable() = runBlocking {
        val song = fixtureSong()
        val original = read(song.uri)
        val backup = MediaFileMutationRunner(context).copySongToTemp(song, "backup").also(backups::add)
        val journal = journal()
        val id = journal.create(operation(song))
        listOf(MediaMutationStatus.PreflightPassed, MediaMutationStatus.TempWritten, MediaMutationStatus.TempVerified)
            .forEach { journal.mark(id, it) }
        journal.retainBackup(id, backup)
        journal.mark(id, MediaMutationStatus.Committed)
        journal.mark(id, MediaMutationStatus.PersistedVerified)
        journal.prepareRollback(id)
        resolver.openOutputStream(song.uri, "rwt")!!.use { it.write(0) }
        journal.close()
        database.close()
        openDatabase()

        assertEquals(1, (journal().recoverIncomplete() as MediaMutationRecoveryResult.Success).recoveredCount)
        assertArrayEquals(original, read(song.uri))
        assertFalse(backup.exists())
    }

    @Test
    fun permissionRetryRestoresPendingBackupBeforeReadingNewWorkingCopy() = runBlocking {
        val song = fixtureSong()
        val original = read(song.uri)
        val runner = MediaFileMutationRunner(context)
        val backup = runner.copySongToTemp(song, "backup").also(backups::add)
        val journal = journal()
        val id = journal.create(operation(song))
        listOf(MediaMutationStatus.PreflightPassed, MediaMutationStatus.TempWritten, MediaMutationStatus.TempVerified)
            .forEach { journal.mark(id, it) }
        journal.retainBackup(id, backup)
        resolver.openOutputStream(song.uri, "rwt")!!.use { it.write(0) }
        journal.mark(id, MediaMutationStatus.NeedsPermission)
        journal.create(operation(song).copy(mutationId = id))
        journal.mark(id, MediaMutationStatus.PermissionGranted)

        val result = VerifiedMediaFileMutationTransaction(runner, journal, NoOpMediaMutationFaultInjector).execute(
            song, operation(song), mutationId = id,
            mutateWorkingCopy = { assertArrayEquals(original, it.readBytes()) },
            verifyWorkingCopy = {},
        )
        assertTrue(result is VerifiedMediaFileMutationResult.Success)
        assertArrayEquals(original, read(song.uri))
        assertFalse(backup.exists())
        assertEquals(0, database.mediaMutationDao().recoverableLocalMutationCount())
    }

    @Test
    fun unchangedOriginalDoesNotNeedWriteAccessForRecovery() = runBlocking {
        val song = fixtureSong()
        val backup = MediaFileMutationRunner(context).copySongToTemp(song, "backup").also(backups::add)
        val journal = journal()
        val id = journal.create(operation(song))
        listOf(MediaMutationStatus.PreflightPassed, MediaMutationStatus.TempWritten, MediaMutationStatus.TempVerified)
            .forEach { journal.mark(id, it) }
        journal.retainBackup(id, backup)
        journal.close()

        val recovery = journal(MediaMutationFaultInjector { phase ->
            if (phase == MediaMutationTransactionPhase.OriginalOverwrite) throw SecurityException("Write access expired")
        })
        assertEquals(1, (recovery.recoverIncomplete() as MediaMutationRecoveryResult.Success).recoveredCount)
        assertEquals(0, database.mediaMutationDao().recoverableLocalMutationCount())
        assertFalse(backup.exists())
    }

    @Test
    fun directFileChangedDuringSiblingCopyIsNotOverwrittenOrRolledBack() = runBlocking {
        val file = File.createTempFile("staging", ".mp3", context.cacheDir)
        try {
            file.writeText("original")
            val song = fixtureSong().copy(uri = Uri.fromFile(file), fileName = file.name)
            var copies = 0
            val faults = MediaMutationFaultInjector { phase ->
                if (phase == MediaMutationTransactionPhase.WorkingCopyCopied && ++copies == 2) {
                    file.writeText("external")
                }
            }
            val result = VerifiedMediaFileMutationTransaction(
                MediaFileMutationRunner(context, faultInjector = faults), journal(), faults,
            ).execute(song, operation(song), mutateWorkingCopy = { it.writeText("modified") }, verifyWorkingCopy = {})
            assertTrue(result is VerifiedMediaFileMutationResult.Failure)
            assertEquals(2, copies)
            assertEquals("external", file.readText())
            assertEquals(0, database.mediaMutationDao().recoverableLocalMutationCount())
        } finally {
            file.delete()
        }
    }

    @Test
    fun concurrentExternalEditSurvivesWorkingCopyVerification() = runBlocking {
        val song = fixtureSong()
        val changed = read(song.uri).apply { this[lastIndex] = (last() + 1).toByte() }
        val result = VerifiedMediaFileMutationTransaction(
            MediaFileMutationRunner(context), journal(), NoOpMediaMutationFaultInjector,
        ).execute(song, operation(song), mutateWorkingCopy = { it.appendBytes(byteArrayOf(7)) },
            verifyWorkingCopy = { resolver.openOutputStream(song.uri, "rwt")!!.use { it.write(changed) } })
        assertTrue(result is VerifiedMediaFileMutationResult.Failure)
        assertArrayEquals(changed, read(song.uri))
        assertEquals(0, database.mediaMutationDao().recoverableLocalMutationCount())
    }

    @Test
    fun permissionRetryCannotAttachBackupToADifferentSong() = runBlocking {
        val journal = journal()
        val id = journal.create(operation(fixtureSong()))
        val other = fixtureSong()
        val original = read(other.uri)
        val result = VerifiedMediaFileMutationTransaction(
            MediaFileMutationRunner(context), journal, NoOpMediaMutationFaultInjector,
        ).execute(other, operation(other), mutationId = id,
            mutateWorkingCopy = { it.appendBytes(byteArrayOf(8)) }, verifyWorkingCopy = {})
        assertTrue(result is VerifiedMediaFileMutationResult.Failure)
        assertArrayEquals(original, read(other.uri))
        assertEquals(MediaMutationStatus.Created.name, database.mediaMutationDao().mutation(id)?.status)
    }

    @Test
    fun unavailableBackupDoesNotBlockRecoveryOfOtherSongs() = runBlocking {
        val owner = journal()
        val runner = MediaFileMutationRunner(context)
        val missing = fixtureSong()
        val healthy = fixtureSong()
        val original = read(healthy.uri)
        suspend fun stage(song: Song): File {
            val id = owner.create(operation(song))
            listOf(MediaMutationStatus.PreflightPassed, MediaMutationStatus.TempWritten, MediaMutationStatus.TempVerified)
                .forEach { owner.mark(id, it) }
            val file = runner.copySongToTemp(song, "backup").also(backups::add)
            owner.retainBackup(id, file)
            return file
        }
        val inaccessible = stage(missing)
        val saved = inaccessible.readBytes()
        check(inaccessible.delete())
        stage(healthy)
        resolver.openOutputStream(healthy.uri, "rwt")!!.use { it.write(0) }
        owner.close()
        val recovery = journal()
        assertTrue(recovery.recoverIncomplete() is MediaMutationRecoveryResult.Failure)
        assertArrayEquals(original, read(healthy.uri))
        assertEquals(1, database.mediaMutationDao().recoverableLocalMutationCount())
        inaccessible.writeBytes(saved)
        assertEquals(1, (recovery.recoverIncomplete() as MediaMutationRecoveryResult.Success).recoveredCount)
    }

    private fun openDatabase() {
        database = Room.databaseBuilder(context, ElovaireDatabase::class.java, databaseName).build()
    }

    private fun journal(faults: MediaMutationFaultInjector = NoOpMediaMutationFaultInjector) = MediaMutationJournal(
        database.mediaMutationDao(),
        backendEventSink = NoOpBackendEventSink,
        recoveryRunner = MediaFileMutationRunner(context, faultInjector = faults),
    ).also(journals::add)

    private fun read(uri: Uri): ByteArray = resolver.openInputStream(uri)!!.use { it.readBytes() }

    private fun operation(song: Song) = MediaMutationOperation(
        type = MediaMutationType.TagEdit, songId = song.id, uri = song.uri,
    )

    private fun fixtureSong(): Song {
        val name = "elovaire-recovery-${System.nanoTime()}.mp3"
        val uri = checkNotNull(resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/ElovaireWriteTest")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }))
        insertedUris += uri
        resolver.openOutputStream(uri)!!.use { output ->
            instrumentation.context.assets.open("media-metadata/write-fixture.mp3").use { it.copyTo(output) }
        }
        return Song(
            id = 1, title = "Recovery test", isExplicit = false, artist = "Test", album = "Test",
            releaseYear = null, genre = "", audioFormat = "MP3", audioQuality = null, fileName = name,
            albumId = 1, durationMs = 500, trackNumber = 1, discNumber = 1, dateAddedSeconds = 0,
            uri = uri, artUri = null,
        )
    }

    private class InterruptedWrite : Error("Simulated process interruption")
}

class AtomicMediaFileReplacementTest {
    @Test
    fun atomicReplacementSupportsLongMultibyteFileNames() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "edit").toFile()
        try {
            val target = directory.resolve("音".repeat(82) + ".mp3").apply { writeText("original") }
            val source = directory.resolve("source.mp3").apply { writeText("replacement") }
            MediaFileMutationRunner(context).overwriteOriginal(Uri.fromFile(target), source)
            assertArrayEquals(source.readBytes(), target.readBytes())
            assertEquals(2, directory.listFiles()!!.size)
        } finally {
            directory.deleteRecursively()
        }
    }
}
