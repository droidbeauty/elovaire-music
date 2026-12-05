package elovaire.music.droidbeauty.app.data.library.network

import android.content.ContentResolver
import android.net.Uri
import elovaire.music.droidbeauty.app.platform.readWithProgress
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** Reads a user-selected key once; the document URI and its grant are not persisted. */
internal suspend fun readSftpPrivateKey(resolver: ContentResolver, uri: Uri): String {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw IOException("Invalid SFTP key document")
    return try {
        runInterruptible(Dispatchers.IO) {
            val input = resolver.openInputStream(uri) ?: throw IOException("SFTP key document is unavailable")
            input.use(::readSftpPrivateKey)
        }
    } catch (_: IOException) {
        throw IOException("Unable to read SFTP key document")
    } catch (_: SecurityException) {
        throw IOException("Unable to read SFTP key document")
    }
}

internal fun readSftpPrivateKey(input: InputStream): String {
    val buffer = ByteArray(MAX_SFTP_KEY_BYTES + 1)
    var size = 0
    try {
        while (true) {
            val count = input.readWithProgress(buffer, size, buffer.size - size)
            if (count < 0) break
            size += count
            if (size > MAX_SFTP_KEY_BYTES) throw IOException("SFTP key document is too large")
        }
        val key = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(buffer, 0, size)).toString()
        } catch (_: CharacterCodingException) {
            throw IOException("Invalid SFTP key document")
        }
        val type = sftpPemType(key)
        if (type == null || !type.endsWith("PRIVATE KEY") ||
            !key.trimEnd().endsWith("-----END $type-----") || key.any { it.isISOControl() && it !in "\r\n\t" }) {
            throw IOException("Invalid SFTP key document")
        }
        return key
    } finally {
        buffer.fill(0)
    }
}

// The encrypted credential envelope is capped at 64 KiB; leave room for JSON and account fields.
private const val MAX_SFTP_KEY_BYTES = NetworkCredentialEnvelope.MAX_SIZE / 2
