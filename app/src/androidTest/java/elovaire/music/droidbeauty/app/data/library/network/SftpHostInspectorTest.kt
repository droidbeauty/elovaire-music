package elovaire.music.droidbeauty.app.data.library.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SftpHostInspectorTest {
    @Test fun changingTheSourceInvalidatesAnInFlightHostInspection() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = UUID.randomUUID().toString()
        val source = NetworkLibrarySource(id, "Server", NetworkLibraryProtocol.Sftp,
            "nas.example", "Music", "user", "fixture-$id")
        val sources = NetworkLibrarySourceStore(context)
        val registry = NetworkFileSystemRegistry(sources, NetworkCredentialStore(context), emptyMap())
        val started = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        try {
            sources.upsert(source)
            val inspector = SftpHostInspector(registry) {
                started.countDown()
                check(proceed.await(5, TimeUnit.SECONDS))
                "SHA256:" + "A".repeat(43)
            }
            val result = async(Dispatchers.IO) { runCatching { inspector.inspect(id, source.server) } }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            sources.upsert(source.copy(server = "other.example"))
            proceed.countDown()
            assertTrue(result.await().exceptionOrNull() is NetworkScanSupersededException)
        } finally {
            proceed.countDown()
            registry.release()
            sources.remove(id)
        }
    }
}
