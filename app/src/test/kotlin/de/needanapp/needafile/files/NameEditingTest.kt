package de.needanapp.needafile.files

import de.needanapp.needafile.files.NameCleanUp.COUNTER
import de.needanapp.needafile.files.NameCleanUp.LOWER_CASE
import de.needanapp.needafile.files.NameCleanUp.SPACES
import de.needanapp.needafile.files.NameCleanUp.UMLAUTS
import de.needanapp.needafile.files.NameCleanUp.UPPER_CASE
import org.junit.Assert.assertEquals
import org.junit.Test

class NameEditingTest {
    private fun clean(base: String, vararg cleanUps: NameCleanUp) = NameCleanUp.apply(base, cleanUps.toSet())

    @Test
    fun splitsNameAndExtension() {
        assertEquals(NameParts("a.b", ".pdf"), NameParts.of("a.b.pdf", isFolder = false))
        assertEquals(NameParts("README", ""), NameParts.of("README", isFolder = false))
        assertEquals(NameParts(".nomedia", ""), NameParts.of(".nomedia", isFolder = false))
        assertEquals(NameParts("Version 1.2", ""), NameParts.of("Version 1.2", isFolder = true))
        assertEquals("a.b.pdf", NameParts.of("a.b.pdf", isFolder = false).full)
    }

    @Test
    fun extensionWithOrWithoutDot() {
        assertEquals(".txt", NameParts.extensionOf("txt"))
        assertEquals(".txt", NameParts.extensionOf(" .txt "))
        assertEquals("", NameParts.extensionOf("."))
    }

    @Test
    fun cleanUpsCombine() {
        assertEquals("rechnung_stadtwerke", clean("Rechnung Stadtwerke (1)", SPACES, COUNTER, LOWER_CASE))
        assertEquals("STRASSE_UEBER", clean("Straße  Über", SPACES, UMLAUTS, UPPER_CASE))
        // an umlaut of two characters
        assertEquals("Mueller", clean("Mu\u0308ller", UMLAUTS))
    }

    @Test
    fun counterIsOnlyTheNumberOfACopy() {
        assertEquals("Bild", clean("Bild (1) (2)", COUNTER))
        assertEquals("Urlaub (2019)", clean("Urlaub (2019)", COUNTER))
        assertEquals("(1) Bild", clean("(1) Bild", COUNTER))
        assertEquals("(1)", clean("(1)", COUNTER))
    }

    @Test
    fun onlyOneCaseAtATime() {
        assertEquals(setOf(SPACES, UPPER_CASE), UPPER_CASE.toggledIn(setOf(SPACES, LOWER_CASE)))
        assertEquals(setOf(SPACES), UPPER_CASE.toggledIn(setOf(SPACES, UPPER_CASE)))
    }

    @Test
    fun insertsWithSeparatorsWhereNeeded() {
        assertEquals(NameInsertion("2026-11-28_Rechnung", "2026-11-28_", 11), insertIntoName("Rechnung", "2026-11-28", 0))
        assertEquals("Rechnung_01", insertIntoName("Rechnung", "01", 99).text)
        assertEquals("Rechnung 01_Strom", insertIntoName("Rechnung Strom", "01", 9).text)
        assertEquals("01", insertIntoName("", "01", 0).text)
    }

    @Test
    fun numberIsTheFirstFreeOne() {
        assertEquals("03", freeNumber { it !in setOf("01", "02") })
        assertEquals("99", freeNumber { false })
    }
}
