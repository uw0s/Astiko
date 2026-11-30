package app.astiko.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EtaCountdownTest {
    @Test
    fun countdown_text_returns_minutes() {
        assertEquals(12, etaCountdownMinutes("12′"))
        assertEquals(1, etaCountdownMinutes("1′"))
        assertEquals(120, etaCountdownMinutes("120′"))
    }

    @Test
    fun non_countdown_text_returns_null() {
        assertNull(etaCountdownMinutes("τώρα"))
        assertNull(etaCountdownMinutes("Now"))
        assertNull(etaCountdownMinutes("14:20"))
        assertNull(etaCountdownMinutes("–"))
        assertNull(etaCountdownMinutes(""))
    }
}
