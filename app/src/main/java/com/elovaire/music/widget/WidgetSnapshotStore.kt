package elovaire.music.droidbeauty.app.widget

import android.content.Context
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal interface WidgetSnapshotStore {
    suspend fun readLatest(): WidgetPlaybackSnapshot?
    suspend fun writeIfChanged(snapshot: WidgetPlaybackSnapshot): Boolean
    suspend fun clear()
}

internal class AtomicWidgetSnapshotStore private constructor(
    private val atomicFile: AtomicFile,
    private val ioDispatcher: CoroutineDispatcher,
) : WidgetSnapshotStore {
    constructor(
        context: Context,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : this(
        AtomicFile(File(context.applicationContext.noBackupFilesDir, SNAPSHOT_FILE_NAME)),
        ioDispatcher,
    )

    internal constructor(
        file: File,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : this(AtomicFile(file), ioDispatcher)

    override suspend fun readLatest(): WidgetPlaybackSnapshot? = withContext(ioDispatcher) {
        mutex.withLock { loadLocked() }
    }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun writeIfChanged(snapshot: WidgetPlaybackSnapshot): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            require(snapshot.isValid()) { "Invalid widget snapshot" }
            val current = loadLocked()
            if (current?.hasSameWidgetContent(snapshot) == true) return@withLock false
            require(snapshot.contentRevision > (current?.contentRevision ?: 0L) ||
                current?.contentRevision == Long.MAX_VALUE && snapshot.contentRevision == 1L) {
                "Widget snapshot revision must increase when widget-visible content changes."
            }

            atomicFile.baseFile.parentFile?.let { parent ->
                check(parent.isDirectory || parent.mkdirs()) { "Unable to create widget snapshot directory." }
            }
            val output = atomicFile.startWrite()
            try {
                output.write(WidgetPlaybackSnapshotCodec.encode(snapshot))
                output.flush()
                atomicFile.finishWrite(output)
                true
            } catch (failure: Throwable) {
                atomicFile.failWrite(output)
                throw failure
            }
        }
    }

    override suspend fun clear() = withContext(ioDispatcher) {
        mutex.withLock {
            atomicFile.delete()
        }
    }

    private fun loadLocked(): WidgetPlaybackSnapshot? = try {
        atomicFile.openRead().use { input ->
            val size = input.channel.size()
            if (size !in 1L..WidgetPlaybackSnapshotCodec.MAX_FILE_BYTES.toLong()) return null
            val bytes = ByteArray(size.toInt())
            DataInputStream(input).readFully(bytes)
            WidgetPlaybackSnapshotCodec.decode(bytes)
        }
    } catch (_: IOException) {
        null
    }

    private companion object {
        // Glance and the playback observer construct separate handles to the same AtomicFile.
        val mutex = Mutex()
        const val SNAPSHOT_FILE_NAME = "widget-playback-state.bin"
    }
}

private fun WidgetPlaybackSnapshot.isValid(): Boolean {
    val limit = WidgetPlaybackSnapshot.MAX_TEXT_LENGTH
    return schemaVersion == WidgetPlaybackSnapshot.CURRENT_SCHEMA_VERSION &&
        contentRevision > 0 && currentSongId != 0L && capturedAtElapsedRealtimeMs >= 0 &&
        (durationMs ?: 0L) >= 0 && (artworkIdentity == null || artworkIdentity.songId == currentSongId) &&
        title.length <= limit && artist.length <= limit && (album?.length ?: 0) <= limit &&
        (artworkUri?.length ?: 0) <= limit && (mediaUri?.length ?: 0) <= limit
}

internal object WidgetPlaybackSnapshotCodec {
    const val MAX_FILE_BYTES = 64 * 1024
    private const val MAGIC = 0x454C5753

    fun encode(snapshot: WidgetPlaybackSnapshot): ByteArray {
        val bytes = ByteArrayOutputStream(128 + snapshot.title.length + snapshot.artist.length)
        DataOutputStream(bytes).use { output ->
            output.writeInt(MAGIC)
            output.writeInt(snapshot.schemaVersion)
            output.writeLong(snapshot.contentRevision)
            output.writeBoolean(snapshot.currentSongId != null)
            snapshot.currentSongId?.let(output::writeLong)
            output.writeUTF(snapshot.title)
            output.writeUTF(snapshot.artist)
            output.writeBoolean(snapshot.album != null)
            snapshot.album?.let(output::writeUTF)
            output.writeBoolean(snapshot.artworkIdentity != null)
            snapshot.artworkIdentity?.let { identity ->
                output.writeLong(identity.songId)
                output.writeLong(identity.mediaRevisionSeconds)
            }
            output.writeBoolean(snapshot.isPlaying)
            output.writeBoolean(snapshot.transportShowsPause)
            output.writeByte(snapshot.repeatMode.ordinal)
            output.writeBoolean(snapshot.shuffleEnabled)
            output.writeBoolean(snapshot.durationMs != null)
            snapshot.durationMs?.let(output::writeLong)
            output.writeLong(snapshot.capturedAtElapsedRealtimeMs)
            output.writeBoolean(snapshot.artworkUri != null)
            snapshot.artworkUri?.let(output::writeUTF)
            output.writeBoolean(snapshot.mediaUri != null)
            snapshot.mediaUri?.let(output::writeUTF)
        }
        return bytes.toByteArray()
    }

    private fun DataInputStream.readFlag(): Boolean = when (readUnsignedByte()) {
        0 -> false
        1 -> true
        else -> throw IOException("Invalid widget state flag")
    }

    fun decode(bytes: ByteArray?): WidgetPlaybackSnapshot? {
        if (bytes == null || bytes.size > MAX_FILE_BYTES) return null
        return try {
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                if (input.readInt() != MAGIC) return null
                val schemaVersion = input.readInt()
                if (schemaVersion != WidgetPlaybackSnapshot.CURRENT_SCHEMA_VERSION) return null
                val revision = input.readLong()
                val songId = if (input.readFlag()) input.readLong() else null
                val title = input.readUTF()
                val artist = input.readUTF()
                val album = if (input.readFlag()) input.readUTF() else null
                val artwork = if (input.readFlag()) {
                    WidgetArtworkIdentity(input.readLong(), input.readLong())
                } else {
                    null
                }
                val isPlaying = input.readFlag()
                val transportShowsPause = input.readFlag()
                val repeatMode = WidgetRepeatMode.entries.getOrNull(input.readUnsignedByte()) ?: return null
                val shuffleEnabled = input.readFlag()
                val durationMs = if (input.readFlag()) input.readLong() else null
                val capturedAt = input.readLong()
                val artworkUri = if (input.readFlag()) input.readUTF() else null
                val mediaUri = if (input.readFlag()) input.readUTF() else null
                if (input.available() != 0) return null
                WidgetPlaybackSnapshot(
                    schemaVersion = schemaVersion,
                    contentRevision = revision,
                    currentSongId = songId,
                    title = title,
                    artist = artist,
                    album = album,
                    artworkIdentity = artwork,
                    isPlaying = isPlaying,
                    transportShowsPause = transportShowsPause,
                    repeatMode = repeatMode,
                    shuffleEnabled = shuffleEnabled,
                    durationMs = durationMs,
                    capturedAtElapsedRealtimeMs = capturedAt,
                    artworkUri = artworkUri,
                    mediaUri = mediaUri,
                ).takeIf { it.isValid() }
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
