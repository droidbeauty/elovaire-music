package elovaire.music.droidbeauty.app.data.lyrics

import elovaire.music.droidbeauty.app.platform.readWithProgress

import android.content.ContentResolver
import android.content.Context
import elovaire.music.droidbeauty.app.data.audio.AudioTagIO
import elovaire.music.droidbeauty.app.data.library.queryMediaStoreFilePath
import elovaire.music.droidbeauty.app.domain.model.Song
import elovaire.music.droidbeauty.app.platform.readBytesBounded
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.jaudiotagger.tag.FieldKey

internal class LocalLyricsResolver(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val contentResolver: ContentResolver = context.applicationContext.contentResolver

    suspend fun resolve(song: Song): LocalLyricsMatch? {
        val embedded = try {
            readEmbeddedLyrics(song)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        return embedded ?: readSidecarLyrics(song)
    }

    private suspend fun readEmbeddedLyrics(song: Song): LocalLyricsMatch? {
        val input = contentResolver.openInputStream(song.uri) ?: return null
        val specializedMatch = BufferedInputStream(input, EMBEDDED_TAG_BUFFER_BYTES).use { source ->
            source.mark(4)
            val header = source.readBytesCompat(4)
            source.reset()
            when {
                header.startsWithAscii("ID3") -> readId3Lyrics(source)
                header.startsWithAscii("fLaC") -> readFlacLyrics(source)
                else -> return readGenericEmbeddedLyrics(song, source)
            }
        }
        return specializedMatch ?: readGenericEmbeddedLyrics(song)
    }

    private suspend fun readGenericEmbeddedLyrics(song: Song, input: BufferedInputStream? = null): LocalLyricsMatch? {
        val extension = lyricsTemporaryFileExtension(song.fileName)
        val direct = if (song.uri.scheme == ContentResolver.SCHEME_FILE) {
            resolveSongFile(song)?.takeIf { it.isFile && it.canRead() && it.extension.equals(extension, ignoreCase = true) }
        } else null
        val file = direct ?: File.createTempFile("lyrics-${song.id}-", ".$extension", appContext.cacheDir)
        return try {
            if (direct == null && !copyAudioToTemporaryFile(song, file, input)) return null
            currentCoroutineContext().ensureActive()
            val rawLyrics = AudioTagIO.read(file)
                ?.getFirst(FieldKey.LYRICS)
                .orEmpty()
                .canonicalEmbeddedLyricsText()
            parseLrcOrPlain(rawLyrics)
                ?.takeIf { it.lines.isNotEmpty() }
                ?.let(::LocalLyricsMatch)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } finally {
            if (direct == null) file.delete()
        }
    }

    private suspend fun copyAudioToTemporaryFile(song: Song, target: File, opened: BufferedInputStream?): Boolean {
        val input = opened ?: contentResolver.openInputStream(song.uri) ?: return false
        input.use { source ->
            target.outputStream().use { output ->
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    var read = source.read(buffer)
                    if (read == 0) {
                        val singleByte = source.read()
                        if (singleByte < 0) break
                        buffer[0] = singleByte.toByte()
                        read = 1
                    }
                    if (read < 0) break
                    total += read
                    check(total <= MAX_TEMP_COPY_BYTES) { "Audio input is too large." }
                    output.write(buffer, 0, read)
                }
            }
        }
        return true
    }

    private fun readId3Lyrics(input: BufferedInputStream): LocalLyricsMatch? {
        val header = input.readBytesCompat(10)
        if (header.size < 10 || !header.copyOfRange(0, 3).startsWithAscii("ID3")) {
            return null
        }
        val majorVersion = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        val tagSize = synchsafeInt(header, 6)
        if (tagSize <= 0 || tagSize > MAX_EMBEDDED_TAG_BYTES) {
            return null
        }
        val tagData = input.readBytesCompat(tagSize)
        if (tagData.size < tagSize) return null
        val unsynchronized = flags and ID3_UNSYNCHRONIZATION_FLAG != 0
        // v2.4 sizes include stuffing bytes. Earlier tags must be decoded before walking frames.
        val limit = if (majorVersion < 4 && unsynchronized) {
            removeId3Unsynchronization(tagData, 0, tagSize)
        } else tagSize
        val start = when {
            flags and ID3_EXTENDED_HEADER_FLAG == 0 -> 0
            majorVersion == 3 && limit >= 10 -> {
                // In v2.3 the size excludes the size field itself.
                val size = ByteBuffer.wrap(tagData).int
                if (size !in 6..(limit - 4)) return null
                size + 4
            }
            majorVersion == 4 -> synchsafeInt(tagData, 0).takeIf { it in 6..limit } ?: return null
            else -> return null
        }
        return parseId3Frames(tagData, majorVersion, start, limit, unsynchronized)
    }

    private fun parseId3Frames(
        tagData: ByteArray,
        majorVersion: Int,
        start: Int,
        limit: Int,
        unsynchronized: Boolean,
    ): LocalLyricsMatch? {
        var position = start
        val headerSize = if (majorVersion == 2) 6 else 10
        var syncedLines: MutableList<LyricsLine>? = mutableListOf()
        val plainLyrics = mutableListOf<String>()

        while (position + headerSize <= limit) {
            val (frameId, frameSize, nextPosition) = parseId3FrameHeader(tagData, position, majorVersion) ?: break
            if (frameId.isBlank() || frameSize <= 0 || frameSize > limit - nextPosition) break
            position = nextPosition + frameSize
            val synced = frameId == "SYLT" || frameId == "SLT"
            if (synced && syncedLines == null) continue
            if (!synced && frameId != "USLT" && frameId != "ULT") continue

            val payload = id3LyricsPayload(tagData, majorVersion, nextPosition, position, unsynchronized) ?: continue
            if (synced) {
                val lines = syncedLines ?: continue
                val frame = parseSyltFrame(payload)
                if (frame.size > MAX_LYRICS_LINES - lines.size) syncedLines = null else lines.addAll(frame)
            } else {
                parseUsltFrame(payload)?.let(plainLyrics::add)
            }
        }

        syncedLines?.let(::parseTimedPayload)?.validatedForPlayback()?.let { payload ->
            return LocalLyricsMatch(payload)
        }
        parseLrcOrPlain(
            raw = plainLyrics.joinToString("\n"),
        )?.let { payload ->
            return LocalLyricsMatch(payload)
        }
        return null
    }

    private fun id3LyricsPayload(
        tagData: ByteArray,
        majorVersion: Int,
        nextPosition: Int,
        position: Int,
        unsynchronized: Boolean,
    ): ByteArray? {
        var payloadStart = nextPosition
        var end = position
        if (majorVersion == 3) {
            val format = tagData[nextPosition - 1].toInt()
            if (format and 0xC0 != 0) return null // Compressed or encrypted.
            if (format and 0x20 != 0) payloadStart++ // Group identifier.
        } else if (majorVersion == 4) {
            val format = tagData[nextPosition - 1].toInt()
            if (format and 0x0C != 0) return null // Compressed or encrypted.
            if (unsynchronized || format and 0x02 != 0) {
                end = removeId3Unsynchronization(tagData, nextPosition, position)
            }
            if (format and 0x40 != 0) payloadStart++ // Group identifier.
            if (format and 0x01 != 0) payloadStart += 4 // Data length indicator.
        }
        if (payloadStart >= end) return null
        return tagData.copyOfRange(payloadStart, end)
    }

    private fun parseId3FrameHeader(
        tagData: ByteArray,
        position: Int,
        majorVersion: Int,
    ): Triple<String, Int, Int>? {
        return when (majorVersion) {
            2 -> {
                val frameId = String(tagData, position, 3, Charsets.ISO_8859_1)
                val size = ((tagData[position + 3].toInt() and 0xFF) shl 16) or
                    ((tagData[position + 4].toInt() and 0xFF) shl 8) or
                    (tagData[position + 5].toInt() and 0xFF)
                Triple(frameId, size, position + 6)
            }
            3 -> {
                val frameId = String(tagData, position, 4, Charsets.ISO_8859_1)
                val size = ByteBuffer.wrap(tagData, position + 4, 4).int
                Triple(frameId, size, position + 10)
            }
            4 -> {
                val frameId = String(tagData, position, 4, Charsets.ISO_8859_1)
                val size = synchsafeInt(tagData, position + 4)
                Triple(frameId, size, position + 10)
            }
            else -> null
        }
    }

    private fun parseUsltFrame(frameData: ByteArray): String? {
        if (frameData.size < 5) return null
        val encoding = frameData[0].toInt() and 0xFF
        val descriptorEnd = findEncodedTerminator(frameData, 4, encoding)
        val lyricsStart = descriptorEnd + terminatorLengthForEncoding(encoding)
        if (lyricsStart !in 0..frameData.size) return null
        return decodeTextPayload(frameData.copyOfRange(lyricsStart, frameData.size), encoding)
            ?.removeBom()
            ?.takeIf { it.isNotBlank() }
    }

    private fun parseSyltFrame(frameData: ByteArray): List<LyricsLine> {
        if (frameData.size < 7) return emptyList()
        val encoding = frameData[0].toInt() and 0xFF
        val timestampFormat = frameData[4].toInt() and 0xFF
        if (timestampFormat != ID3_TIMESTAMP_MILLISECONDS) return emptyList()

        val encodedDescriptorEnd = findEncodedTerminator(frameData, 6, encoding)
        val payloadStarts = buildList {
            add(encodedDescriptorEnd + terminatorLengthForEncoding(encoding))
            if (encoding == ID3_UTF16 || encoding == ID3_UTF16_BE) {
                findSingleByteTerminator(frameData, 6)
                    .takeIf { it >= 0 }
                    ?.plus(1)
                    ?.let(::add)
            }
        }.distinct()
        var bestLines = emptyList<LyricsLine>()
        payloadStarts.forEach { start ->
            val lines = parseSyltPayload(frameData, start, encoding)
            if (lines.size > bestLines.size) bestLines = lines
        }
        return bestLines
    }

    private fun parseSyltPayload(
        frameData: ByteArray,
        start: Int,
        encoding: Int,
    ): List<LyricsLine> {
        var position = start
        val lines = mutableListOf<LyricsLine>()
        val timestamps = ByteBuffer.wrap(frameData)
        while (position < frameData.size) {
            val textEnd = findEncodedTerminator(frameData, position, encoding)
            val timestampStart = textEnd + terminatorLengthForEncoding(encoding)
            if (timestampStart + 4 > frameData.size) return emptyList()
            // Reject oversized input before copying it or invoking the markup parser.
            if (textEnd - position > MAX_LYRIC_LINE_CHARACTERS * 4) return emptyList()
            val raw = decodeTextPayload(frameData.copyOfRange(position, textEnd), encoding)
            if (raw != null && raw.length > MAX_LYRIC_LINE_CHARACTERS) return emptyList()
            val text = raw?.let(::sanitizeLyricLine)
            val timestamp = timestamps.getInt(timestampStart).toLong() and UInt.MAX_VALUE.toLong()
            if (text != null) {
                // One excess line signals overflow without building the rest of the frame.
                lines += LyricsLine(
                    text = text,
                    startTimeMs = timestamp,
                )
                if (lines.size > MAX_LYRICS_LINES) break
            }
            position = timestampStart + 4
        }
        return lines
    }

    private fun findSingleByteTerminator(
        bytes: ByteArray,
        startIndex: Int,
    ): Int {
        for (index in startIndex until bytes.size) {
            if (bytes[index] == 0.toByte()) return index
        }
        return -1
    }

    private suspend fun readFlacLyrics(input: BufferedInputStream): LocalLyricsMatch? {
        val magic = input.readBytesCompat(4)
        if (magic.size < 4 || !magic.startsWithAscii("fLaC")) return null

        val discardBuffer = ByteArray(8 * 1024)
        val header = ByteArray(4)
        var isLastBlock = false
        var blocks = 0
        var remainingBytes = MAX_TEMP_COPY_BYTES
        while (!isLastBlock) {
            currentCoroutineContext().ensureActive()
            if (++blocks > MAX_FLAC_METADATA_BLOCKS) throw IOException("Too many FLAC metadata blocks")
            var offset = 0
            while (offset < header.size) {
                val read = input.readWithProgress(header, offset, header.size - offset)
                if (read < 0) return null
                offset += read
            }
            isLastBlock = (header[0].toInt() and 0x80) != 0
            val blockType = header[0].toInt() and 0x7F
            val blockSize = ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)
            remainingBytes -= header.size + blockSize
            if (remainingBytes < 0L) throw IOException("FLAC metadata exceeds the audio read budget")
            if (blockType != FLAC_BLOCK_VORBIS_COMMENT || blockSize > MAX_VORBIS_COMMENT_BYTES) {
                if (!input.discardExactly(blockSize, discardBuffer)) break
                continue
            }
            val blockData = input.readBytesCompat(blockSize)
            if (blockData.size < blockSize) break
            parseFlacVorbisLyrics(blockData)?.let { return it }
        }
        return null
    }

    private fun parseFlacVorbisLyrics(blockData: ByteArray): LocalLyricsMatch? {
        val buffer = ByteBuffer.wrap(blockData).order(ByteOrder.LITTLE_ENDIAN)
        if (buffer.remaining() < 8) return null
        val vendorLength = buffer.int
        if (vendorLength !in 0..buffer.remaining()) return null
        buffer.position(buffer.position() + vendorLength)
        if (buffer.remaining() < 4) return null
        val commentCount = buffer.int.coerceAtLeast(0)
        var syncedPayload: LyricsPayload? = null
        var plainPayload: LyricsPayload? = null

        val count = boundedVorbisCommentCount(commentCount, buffer.remaining())
        for (index in 0 until count) {
            if (buffer.remaining() < 4) break
            val commentLength = buffer.int
            if (commentLength !in 0..buffer.remaining()) break
            val start = buffer.position()
            val end = start + commentLength
            buffer.position(end)
            var separator = start
            while (separator < end && blockData[separator] != '='.code.toByte()) separator++
            if (separator == start || separator == end) continue
            val key = String(blockData, start, separator - start, Charsets.UTF_8)
                .uppercase(Locale.US)
                .replace(" ", "")
                .replace("_", "")
            if (key in FLAC_LYRICS_KEYS) {
                parseLrcOrPlain(String(blockData, separator + 1, end - separator - 1, Charsets.UTF_8))?.let { payload ->
                    if (payload.isSynced) syncedPayload = payload else plainPayload = payload
                }
            }
        }

        return syncedPayload?.let(::LocalLyricsMatch) ?: plainPayload?.let(::LocalLyricsMatch)
    }

    private fun readSidecarLyrics(song: Song): LocalLyricsMatch? {
        val localFile = resolveSongFile(song) ?: return null
        val parent = localFile.parentFile ?: return null
        if (!parent.isDirectory) return null

        val baseNames = lyricsSidecarBaseNames(
            localFileName = localFile.nameWithoutExtension,
            songFileName = song.fileName,
            title = song.title,
        )

        baseNames.forEach { baseName ->
            val lrcFile = File(parent, "$baseName.lrc")
            if (lrcFile.isFile) {
                parseLrcOrPlain(
                    raw = readTextFile(lrcFile).orEmpty(),
                )?.takeIf { it.lines.isNotEmpty() }?.let { payload ->
                    return LocalLyricsMatch(payload)
                }
            }
            val txtFile = File(parent, "$baseName.txt")
            if (txtFile.isFile) {
                parseLrcOrPlain(
                    raw = readTextFile(txtFile).orEmpty(),
                )?.takeIf { !it.isSynced && it.lines.isNotEmpty() }?.let { payload ->
                    return LocalLyricsMatch(payload)
                }
            }
        }

        return null
    }

    private fun resolveSongFile(song: Song): File? {
        val resolvedPath = contentResolver.queryMediaStoreFilePath(appContext, song.uri)
        return resolvedPath?.let(::File)?.takeIf(File::exists)
    }

    private fun parseTimedPayload(lines: List<LyricsLine>): LyricsPayload? {
        val validLines = lines
            .filter { !it.text.isBlank() && it.startTimeMs != null }
            .sortedBy { it.startTimeMs }
        if (validLines.isEmpty()) return null
        val nextDistinctStarts = arrayOfNulls<Long>(validLines.size)
        var nextDistinctStart: Long? = null
        var currentStart: Long? = null
        var currentGroupNext: Long? = null
        for (index in validLines.indices.reversed()) {
            val start = validLines[index].startTimeMs
            if (start != currentStart) {
                currentGroupNext = nextDistinctStart
                nextDistinctStart = start
                currentStart = start
            }
            nextDistinctStarts[index] = currentGroupNext
        }
        return LyricsPayload(
            lines = validLines.mapIndexed { index, line ->
                line.copy(
                    index = index,
                    endTimeMs = nextDistinctStarts[index],
                )
            },
            isSynced = true,
        )
    }

    private fun readTextFile(file: File): String? {
        val bytes = try {
            file.takeIf { it.length() in 1..MAX_SIDECAR_FILE_BYTES }?.let { sidecar ->
                FileInputStream(sidecar).use { input ->
                    input.readBytesBounded(MAX_SIDECAR_FILE_BYTES.toInt())
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        return decodeBestEffortText(bytes)
    }

    private fun decodeTextPayload(bytes: ByteArray, encoding: Int): String? {
        if (bytes.isEmpty()) return null
        return when (encoding) {
            0 -> bytes.toString(Charsets.ISO_8859_1)
            1 -> decodeUtf16(bytes)
            2 -> bytes.toString(Charsets.UTF_16BE)
            3 -> bytes.toString(Charsets.UTF_8)
            else -> bytes.toString(Charsets.UTF_8)
        }.removeBom()
    }

    private fun decodeUtf16(bytes: ByteArray): String {
        return when {
            bytes.startsWith(byteArrayOf(0xFF.toByte(), 0xFE.toByte())) -> bytes.copyOfRange(2, bytes.size).toString(Charsets.UTF_16LE)
            bytes.startsWith(byteArrayOf(0xFE.toByte(), 0xFF.toByte())) -> bytes.copyOfRange(2, bytes.size).toString(Charsets.UTF_16BE)
            else -> bytes.toString(Charsets.UTF_16)
        }
    }

    private fun findEncodedTerminator(
        bytes: ByteArray,
        startIndex: Int,
        encoding: Int,
    ): Int {
        val delimiterLength = terminatorLengthForEncoding(encoding)
        var index = startIndex
        while (index + delimiterLength <= bytes.size) {
            val terminated = if (delimiterLength == 1) {
                bytes[index] == 0.toByte()
            } else {
                bytes[index] == 0.toByte() && bytes.getOrNull(index + 1) == 0.toByte()
            }
            if (terminated) return index
            index += delimiterLength
        }
        return bytes.size
    }

    private fun terminatorLengthForEncoding(encoding: Int): Int {
        return when (encoding) {
            1, 2 -> 2
            else -> 1
        }
    }

    private fun synchsafeInt(bytes: ByteArray, offset: Int): Int {
        if (offset + 4 > bytes.size) return 0
        return ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)
    }

    private fun removeId3Unsynchronization(data: ByteArray, start: Int, end: Int): Int {
        var read = start
        var write = start
        while (read < end) {
            val current = data[read++]
            data[write++] = current
            if (current == 0xFF.toByte() && read < end && data[read] == 0.toByte()) read++
        }
        return write
    }

    private fun ByteArray.startsWith(other: ByteArray): Boolean {
        if (size < other.size) return false
        return other.indices.all { index -> this[index] == other[index] }
    }

    private fun ByteArray.startsWithAscii(prefix: String): Boolean {
        if (size < prefix.length) return false
        return prefix.indices.all { index -> this[index].toInt().toChar() == prefix[index] }
    }

    private fun java.io.InputStream.readBytesCompat(byteCount: Int): ByteArray {
        if (byteCount <= 0) return ByteArray(0)
        val buffer = ByteArray(byteCount)
        var offset = 0
        while (offset < byteCount) {
            val readCount = readWithProgress(buffer, offset, byteCount - offset)
            if (readCount < 0) break
            offset += readCount
        }
        return if (offset == buffer.size) buffer else buffer.copyOf(offset)
    }

    // Content providers can return pipes that cannot seek past image or padding blocks.
    private suspend fun java.io.InputStream.discardExactly(byteCount: Int, buffer: ByteArray): Boolean {
        var remaining = byteCount
        val context = currentCoroutineContext()
        while (remaining > 0) {
            context.ensureActive()
            val read = readWithProgress(buffer, 0, minOf(buffer.size, remaining))
            if (read < 0) return false
            remaining -= read
        }
        return true
    }

    private fun String.removeBom(): String = removePrefix("\uFEFF")

    private companion object {
        const val EMBEDDED_TAG_BUFFER_BYTES = 64 * 1024
        const val MAX_EMBEDDED_TAG_BYTES = 1_500_000
        const val MAX_SIDECAR_FILE_BYTES = 256 * 1024L
        const val MAX_VORBIS_COMMENT_BYTES = 1_000_000
        const val MAX_TEMP_COPY_BYTES = 512L * 1024L * 1024L
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val MAX_FLAC_METADATA_BLOCKS = 4096
        const val FLAC_BLOCK_VORBIS_COMMENT = 4
        const val ID3_EXTENDED_HEADER_FLAG = 0x40
        const val ID3_UNSYNCHRONIZATION_FLAG = 0x80
        const val ID3_UTF16 = 1
        const val ID3_UTF16_BE = 2
        const val ID3_TIMESTAMP_MILLISECONDS = 0x02
        val FLAC_LYRICS_KEYS = setOf("SYNCEDLYRICS", "LRC", "LYRICSTIMED", "LYRICS", "UNSYNCEDLYRICS", "UNSYNCEDTEXT", "TEXT")
    }
}

internal fun lyricsSidecarBaseNames(
    localFileName: String,
    songFileName: String,
    title: String,
): List<String> = linkedSetOf(
    localFileName,
    sanitizeLyricsSidecarFileStem(songFileName.substringBeforeLast('.', songFileName)),
    sanitizeLyricsSidecarTitleStem(title),
).filter { it.isNotBlank() && it != "." && it != ".." }

internal fun lyricsTemporaryFileExtension(fileName: String): String {
    val extension = fileName.substringAfterLast('.', "")
    return extension.takeIf { value ->
        value.length in 1..16 && value.all(Char::isLetterOrDigit)
    } ?: "tmp"
}

private fun sanitizeLyricsSidecarFileStem(value: String): String =
    value.replace("/", "").replace("\\", "").trim()

private fun sanitizeLyricsSidecarTitleStem(value: String): String =
    value.replace(INVALID_SIDECAR_FILE_NAME_REGEX, "").trim()

private val INVALID_SIDECAR_FILE_NAME_REGEX = Regex("""[\\/:*?"<>|]""")

internal fun boundedVorbisCommentCount(declaredCount: Int, remainingBytes: Int): Int {
    if (declaredCount <= 0 || remainingBytes < 4) return 0
    return minOf(declaredCount, MAX_VORBIS_COMMENT_COUNT, remainingBytes / 4)
}

private const val MAX_VORBIS_COMMENT_COUNT = 10_000
