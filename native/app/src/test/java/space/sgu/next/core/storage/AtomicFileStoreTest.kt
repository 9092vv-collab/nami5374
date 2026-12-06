package space.sgu.next.core.storage

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AtomicFileStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun concurrentWritesProduceValidFileWithoutTempLeaks() = runTest {
        val dir = tempFolder.newFolder("atomic")
        val target = File(dir, "state.json")

        val jobs = (1..30).map { i ->
            async {
                AtomicFileStore.writeTextAtomic(target, """{"seq":$i,"payload":"value-$i"}""")
            }
        }
        jobs.awaitAll()

        val text = AtomicFileStore.readTextOrNull(target)
        val parsed = JsonCodec.parseObjectOrNull(text)
        assertTrue("Final file must remain valid JSON", parsed != null)
        assertTrue("No temporary files should remain", dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
        assertEquals(1, dir.listFiles().orEmpty().size)
    }
}
