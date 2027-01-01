package elovaire.music.droidbeauty.app.data.library.network

import java.io.FilterInputStream
import java.io.InputStream

/** Prevents an obsolete source, credential, or network generation from publishing more bytes. */
internal class NetworkGenerationGuardInputStream(
    input: InputStream,
    private val failure: () -> NetworkRemoteIoException = { networkSourceChangedFailure() },
    private val isCurrent: () -> Boolean,
) : FilterInputStream(input) {
    private var terminalFailure: NetworkRemoteIoException? = null

    override fun read(): Int {
        checkCurrent()
        val result = `in`.read()
        checkCurrent()
        return result
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        checkCurrent()
        val result = `in`.read(buffer, offset, length)
        checkCurrent()
        return result
    }

    override fun skip(count: Long): Long {
        checkCurrent()
        val result = `in`.skip(count)
        checkCurrent()
        return result
    }

    override fun available(): Int {
        checkCurrent()
        val result = `in`.available()
        checkCurrent()
        return result
    }

    override fun reset() {
        checkCurrent()
        `in`.reset()
        checkCurrent()
    }

    private fun checkCurrent() {
        terminalFailure?.let { throw it }
        if (!isCurrent()) throw failure().also { terminalFailure = it }
    }
}
