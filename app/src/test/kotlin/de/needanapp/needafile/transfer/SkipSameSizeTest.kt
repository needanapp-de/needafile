package de.needanapp.needafile.transfer

import de.needanapp.needafile.remote.BrowserFile
import de.needanapp.needafile.remote.RemoteFileSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Copying and moving with files left out because the target has them in the same size already. */
class SkipSameSizeTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var source: File
    private lateinit var target: File

    private val album get() = File(source, "album")

    @Before
    fun fill() {
        source = folder.newFolder("source")
        target = folder.newFolder("target")
        write(source, "album/same.jpg", "1234")
        write(source, "album/changed.jpg", "12345")
        write(source, "album/new.jpg", "123")
        write(source, "album/deep/same.jpg", "12")
        write(source, "single.txt", "123456")
        write(target, "album/same.jpg", "abcd")
        write(target, "album/changed.jpg", "ab")
        write(target, "album/deep/same.jpg", "ab")
    }

    private fun write(root: File, path: String, text: String) = File(root, path).apply { parentFile!!.mkdirs() }.writeText(text)

    private fun read(root: File, path: String) = File(root, path).readText()

    private fun list(path: String) = File(path).listFiles().orEmpty().map { it.toBrowserFile() }

    private fun compare(vararg items: File) = TransferComparison.compare(
        items.map { it.toBrowserFile() },
        target.path,
        ::list,
        { folder -> { name -> File(folder, name).takeIf { it.exists() }?.toBrowserFile() } },
    )

    private val control = object : TransferControl {
        override fun checkpoint() = Unit
        override fun shouldWaitFor(error: Throwable) = false
        override fun awaitRetry(problem: Throwable?, outageStart: Long) = Unit
        override fun onRunning() = Unit
    }

    @Test
    fun comparisonCountsEachAnswer() {
        val comparison = compare(album, File(source, "single.txt"))
        assertEquals(FileAmount(2, 6), comparison.same)
        assertEquals(FileAmount(1, 5), comparison.changed)
        assertEquals(FileAmount(2, 9), comparison.added)
        assertEquals(FileAmount(3, 14), comparison.copied(ConflictChoice.DIFFERENT_SIZE))
        assertEquals(FileAmount(5, 20), comparison.copied(ConflictChoice.OVERWRITE))
        assertEquals(FileAmount(1, 6), comparison.copied(ConflictChoice.SKIP))
        assertFalse(comparison.hasNewFolders)
    }

    @Test
    fun unknownSizeIsNeverTheSame() {
        listOf(-1L, 0L).forEach { size ->
            val item = BrowserFile("a.gz", "/a.gz", false, size, 0)
            val comparison = TransferComparison.compare(listOf(item), "/", { emptyList() }, { _ -> { _ -> item } })
            assertEquals(1, comparison.changed.files)
            assertFalse("/a.gz" in comparison.skipped)
        }
    }

    @Test
    fun skippedFilesKnowTheirFolders() {
        val skipped = SkippedFiles(setOf("/a/b/c.txt"))
        assertTrue(skipped.isIn("/a"))
        assertTrue(skipped.isIn("/a/b/"))
        assertFalse(skipped.isIn("/a/bc"))
        assertFalse(skipped.isIn("/a/b/c.txt"))
    }

    @Test
    fun copyLeavesSameSizeAlone() {
        LocalCopier.run(listOf(album), target, compare(album).skipped, isMove = false, control) {}
        assertEquals("abcd", read(target, "album/same.jpg"))
        assertEquals("ab", read(target, "album/deep/same.jpg"))
        assertEquals("12345", read(target, "album/changed.jpg"))
        assertEquals("123", read(target, "album/new.jpg"))
        assertEquals(4, album.walk().count { it.isFile })
    }

    private fun checkMoved() {
        assertEquals("abcd", read(target, "album/same.jpg"))
        assertEquals("12345", read(target, "album/changed.jpg"))
        assertEquals("123", read(target, "album/new.jpg"))
        assertEquals(setOf("same.jpg", "deep/same.jpg"), album.walk().filter { it.isFile }.map { it.relativeTo(album).invariantSeparatorsPath }.toSet())
    }

    @Test
    fun moveLeavesSkippedFilesAtTheSource() {
        LocalCopier.run(listOf(album), target, compare(album).skipped, isMove = true, control) {}
        checkMoved()
    }

    @Test
    fun deletingAfterMoveKeepsSkippedFiles() {
        LocalCopier.deleteMoved(album, compare(album).skipped)
        assertEquals(2, album.walk().count { it.isFile })
        LocalCopier.deleteMoved(album, SkippedFiles.NONE)
        assertFalse(album.exists())
    }

    @Test
    fun moveOnServerLeavesSkippedFilesAtTheSource() {
        // a server uses "/" throughout, whatever the computer of the test does
        val root = folder.root
        val server = FolderFileSystem(root)
        val items = server.listFiles("/source").filter { it.name == "album" }
        val comparison = TransferComparison.compare(items, "/target", server::listFiles, { path -> server.listFiles(path).associateBy { it.name }::get })
        ServerMove.run(server, items, "/target", comparison.skipped, { false }) {}
        checkMoved()
    }

    /** A server whose files lie in the folder [root]. */
    private class FolderFileSystem(private val root: File) : RemoteFileSystem {
        private fun file(path: String) = File(root, path)

        override fun testConnection() = Unit
        override fun listFiles(path: String) = file(path).listFiles().orEmpty().map { it.toBrowserFile().copy(path = "$path/${it.name}") }
        override fun download(items: List<BrowserFile>, targetDir: File, skipped: SkippedFiles, isCancelled: () -> Boolean, onProgress: (TransferProgress) -> Unit) = throw UnsupportedOperationException()
        override fun upload(items: List<File>, targetDir: String, skipped: SkippedFiles, isCancelled: () -> Boolean, onProgress: (TransferProgress) -> Unit) = throw UnsupportedOperationException()
        override fun delete(paths: List<String>, onDeleted: (String) -> Unit) = paths.forEach { check(file(it).deleteRecursively()) }
        override fun move(path: String, newPath: String) = check(!file(newPath).exists() && file(path).renameTo(file(newPath)))
        override fun createFolder(parentPath: String, name: String) = throw UnsupportedOperationException()
        override fun close() = Unit
    }
}
