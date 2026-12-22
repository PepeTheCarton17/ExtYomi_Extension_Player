package eu.kanade.tachiyomi.util.devicesync

import eu.kanade.tachiyomi.ui.library.SeriesGrouping
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DeviceSyncSettingsTest {

    @Test
    fun `legacy remote series grouping is ignored`() {
        assertNull(sanitizeRemoteSeriesGrouping(listOf("1:Saga", "2:Saga")))
    }

    @Test
    fun `mixed remote series grouping keeps stable entries only`() {
        val stable = SeriesGrouping.encode(10L, "/one", "Saga")
        assertEquals(
            listOf(stable),
            sanitizeRemoteSeriesGrouping(listOf("2:Saga", stable)),
        )
    }

    @Test
    fun `stable and empty remote series groupings pass through`() {
        val stable = SeriesGrouping.encode(10L, "/one", "Saga")
        assertEquals(listOf(stable), sanitizeRemoteSeriesGrouping(listOf(stable)))
        assertEquals(emptyList<String>(), sanitizeRemoteSeriesGrouping(emptyList()))
    }
}
