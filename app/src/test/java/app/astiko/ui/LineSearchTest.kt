package app.astiko.ui

import app.astiko.data.model.Line
import app.astiko.data.model.Provider
import org.junit.Assert.assertEquals
import org.junit.Test

class LineSearchTest {
    private val first = Line(Provider.OASA, "1", "Α2", "ΣΥΝΤΑΓΜΑ")
    private val second = Line(Provider.OASA, "2", "3Ά", "Πειραιάς")
    private val third = Line(Provider.OASA, "3", "01", "Πλατεία Συντάγματος")
    private val lines = listOf(first, second, third)

    @Test
    fun matchesAccentedAndPlainNamesInOriginalOrder() {
        assertEquals(listOf(first, third), filterLines(lines, " Σύνταγμα "))
        assertEquals(listOf(first, third), filterLines(lines, "ΣΥΝΤΑΓΜΑ"))
        assertEquals(listOf(second), filterLines(lines, "πειραιασ"))
    }

    @Test
    fun normalizesLineNumbersWithoutTransliteration() {
        assertEquals(listOf(second), filterLines(lines, "3α"))
        assertEquals(listOf(first), filterLines(lines, "ά2"))
        assertEquals(emptyList<Line>(), filterLines(lines, "A2"))
        assertEquals(lines, filterLines(lines, "  "))
    }
}
