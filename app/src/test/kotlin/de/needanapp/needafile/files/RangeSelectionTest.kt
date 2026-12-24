package de.needanapp.needafile.files

import de.needanapp.needafile.core.FileEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class RangeSelectionTest {
    private val order = "abcdefgh".map { FileEntry("/x/$it") }

    private fun range(item: Char, anchor: Char?, selected: String, shown: List<FileEntry> = order) =
        rangeTo(FileEntry("/x/$item"), anchor?.let { "/x/$it" }, selected.mapTo(HashSet()) { "/x/$it" }, shown).joinToString("") { it.name }

    @Test
    fun withNothingSelectedOnlyTheEntryItself() = assertEquals("c", range('c', null, ""))

    @Test
    fun everythingInBetweenJoinsDownAndUp() {
        assertEquals("bcdef", range('f', 'b', "b"))
        assertEquals("bcdef", range('b', 'f', "f"))
    }

    @Test
    fun startsAtTheOneSelectedLast() = assertEquals("cdefg", range('c', 'g', "bg"))

    @Test
    fun theClosestStandsInForAnAnchorNoLongerSelected() = assertEquals("fgh", range('h', 'd', "af"))

    @Test
    fun theClosestStandsInForAnAnchorNotShown() = assertEquals("cde", range('e', 'a', "ac", order.drop(1)))

    @Test
    fun aSelectedEntryAddsNothing() = assertEquals("e", range('e', 'b', "be"))

    @Test
    fun aFolderStandsForItsContent() {
        val folder = FileEntry("/x/dir", isDirectory = true)
        val others = listOf(FileEntry("/x/dir2.txt"), FileEntry("/x/a"))
        val nested = listOf(FileEntry("/x/dir/1"), FileEntry("/x/dir/sub/2"), FileEntry("/x/dir/sub", isDirectory = true))
        assertEquals(listOf(folder) + others, (listOf(folder) + nested + others).withoutNested())
        assertEquals(others, others.withoutNested())
        val remote = FileEntry("sftp://1/dir", isDirectory = true)
        assertEquals(listOf(remote), listOf(FileEntry("sftp://1/dir/a"), remote).withoutNested())
    }
}
