package elovaire.music.droidbeauty.app.data.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@UnstableApi
class NetworkVerifiedSpanInstrumentedTest {
    private inline fun withFixture(size: Int = 64, block: (File, ByteArray, NetworkCacheIntegrity) -> Unit) {
        val root = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "verified-span-${UUID.randomUUID()}")
        assertTrue(root.mkdir())
        try {
            val bytes = ByteArray(size) { (it * 31).toByte() }
            val file = File(root, "span.exo").apply { writeBytes(bytes) }
            val integrity = NetworkCacheIntegrity(root, File(root, "digests"))
            val pending = NetworkCacheIntegrity.PendingDigest("fixture", 0, bytes.size.toLong(), MessageDigest.getInstance("SHA-256").digest(bytes))
            integrity.withPending(pending) { integrity.onSpanAdded(CacheSpan("fixture", 0, bytes.size.toLong(), 0, file)) }
            block(file, bytes, integrity)
        } finally { assertTrue(root.deleteRecursively()) }
    }
    @Test fun modificationAfterVerificationCannotChangeDeliveredBytes() = withFixture { file, expected, integrity ->
        val source = VerifiedCacheFileDataSource(integrity)
        val events = mutableListOf<String>()
        source.addTransferListener(object : TransferListener {
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) { events.add("initializing") }
            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) { events.add("start"); file.writeBytes(ByteArray(expected.size) { 9 }) }
            override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) { events.add("bytes:$bytesTransferred") }
            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) { events.add("end") }
        })
        try {
            assertEquals(expected.size.toLong(), source.open(DataSpec(Uri.fromFile(file))))
            val result = ByteArray(expected.size)
            assertEquals(expected.size, source.read(result, 0, result.size))
            assertArrayEquals(expected, result)
            assertEquals(C.RESULT_END_OF_INPUT, source.read(result, 0, 1))
            assertEquals(0, source.read(result, 0, 0))
            assertEquals(Uri.fromFile(file), source.uri)
        } finally { source.close(); source.close() }
        assertNull(source.uri)
        assertEquals(listOf("initializing", "start", "bytes:${expected.size}", "end"), events)
    }
    @Test fun boundedRangesAndEarlyEofMatchDatasourceContract() = withFixture { file, expected, integrity ->
        val source = VerifiedCacheFileDataSource(integrity)
        try {
            val spec = DataSpec.Builder().setUri(Uri.fromFile(file)).setPosition(7).setLength(9).build()
            assertEquals(9L, source.open(spec))
            val actual = ByteArray(9)
            assertEquals(9, source.read(actual, 0, actual.size))
            assertArrayEquals(expected.copyOfRange(7, 16), actual)
            assertEquals(C.RESULT_END_OF_INPUT, source.read(actual, 0, 1))
        } finally { source.close() }
        try {
            val spec = DataSpec.Builder().setUri(Uri.fromFile(file)).setPosition(60).setLength(8).build()
            assertEquals(8L, source.open(spec))
            val actual = ByteArray(8)
            assertEquals(4, source.read(actual, 0, actual.size))
            assertThrows(Cache.CacheException::class.java) { source.read(actual, 0, actual.size) }
        } finally { source.close() }
    }
    @Test fun corruptOrOversizedSpansFailClosed() {
        withFixture { file, _, integrity ->
            file.writeBytes(ByteArray(64) { 3 })
            val source = VerifiedCacheFileDataSource(integrity)
            try { assertThrows(Cache.CacheException::class.java) { source.open(DataSpec(Uri.fromFile(file))) } } finally { source.close() }
        }
        withFixture(2 * 1024 * 1024 + 1) { file, _, integrity ->
            val source = VerifiedCacheFileDataSource(integrity)
            try { assertThrows(Cache.CacheException::class.java) { source.open(DataSpec(Uri.fromFile(file))) } } finally { source.close() }
        }
    }
    @Test fun concurrentOpenRejectsChangedContentWithoutAffectingVerifiedReader() = withFixture { file, expected, integrity ->
        val first = VerifiedCacheFileDataSource(integrity)
        val second = VerifiedCacheFileDataSource(integrity)
        try {
            first.open(DataSpec(Uri.fromFile(file)))
            file.writeBytes(ByteArray(expected.size) { 7 })
            assertThrows(Cache.CacheException::class.java) { second.open(DataSpec(Uri.fromFile(file))) }
            val actual = ByteArray(expected.size)
            assertEquals(expected.size, first.read(actual, 0, actual.size))
            assertArrayEquals(expected, actual)
        } finally { first.close(); second.close() }
    }
    @Test fun replacementDuringOpenNeverReturnsUnverifiedBytes() = withFixture { file, expected, integrity ->
        val replacement = File(file.parentFile, "replacement").apply { writeBytes(ByteArray(expected.size) { 9 }) }
        val source = VerifiedCacheFileDataSource(integrity)
        source.addTransferListener(object : TransferListener {
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
                Files.move(replacement.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            }
            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) = Unit
            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        })
        try {
            try { source.open(DataSpec(Uri.fromFile(file))) } catch (_: Cache.CacheException) { return@withFixture }
            val actual = ByteArray(expected.size)
            assertEquals(expected.size, source.read(actual, 0, actual.size))
            assertArrayEquals(expected, actual)
        } finally { source.close() }
    }

    @Test fun overlappingFullSpansKeepIndependentVerifiedBytes() = withFixture(2 * 1024 * 1024) { file, expected, integrity ->
        val opened = java.util.concurrent.CountDownLatch(3)
        val releaseReaders = java.util.concurrent.CountDownLatch(1)
        val executor = java.util.concurrent.Executors.newFixedThreadPool(3)
        try {
            val tasks = List(3) {
                executor.submit<Boolean> {
                    val source = VerifiedCacheFileDataSource(integrity)
                    try {
                        source.open(DataSpec(Uri.fromFile(file)))
                        opened.countDown()
                        check(releaseReaders.await(10, java.util.concurrent.TimeUnit.SECONDS))
                        val actual = ByteArray(expected.size)
                        var offset = 0
                        while (offset < actual.size) offset += source.read(actual, offset, actual.size - offset)
                        actual.contentEquals(expected)
                    } finally { source.close() }
                }
            }
            assertTrue(opened.await(10, java.util.concurrent.TimeUnit.SECONDS))
            releaseReaders.countDown()
            tasks.forEach { assertTrue(it.get(10, java.util.concurrent.TimeUnit.SECONDS)) }
        } finally {
            releaseReaders.countDown()
            executor.shutdownNow()
            assertTrue(executor.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS))
        }
    }

}
