package eu.kanade.tachiyomi.ui.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SeriesGroupingTest {

    @Test
    fun `stable memberships resolve by source and url after restore`() {
        val raw = setOf(
            SeriesGrouping.encode(10L, "/one", "Saga"),
            SeriesGrouping.encode(10L, "/two", "Saga"),
        )
        // On the restored device the same entries have different local ids, and id 1 now belongs
        // to an unrelated anime.
        val entries = listOf(
            SeriesGrouping.EntryIdentity(1L, 10L, "/unrelated"),
            SeriesGrouping.EntryIdentity(5L, 10L, "/one"),
            SeriesGrouping.EntryIdentity(2L, 10L, "/two"),
        )

        assertEquals(
            mapOf(5L to "Saga", 2L to "Saga"),
            SeriesGrouping.resolve(raw, entries),
        )
    }

    @Test
    fun `legacy memberships resolve by local id and migrate to stable identities`() {
        val stable = SeriesGrouping.encode(4L, "/four", "Modern")
        val raw = setOf("7:Old", "99:Missing", stable)
        val identities = listOf(
            SeriesGrouping.EntryIdentity(7L, 3L, "/three"),
            SeriesGrouping.EntryIdentity(8L, 4L, "/four"),
        )

        assertEquals("Old", SeriesGrouping.resolve(raw, identities)[7L])
        assertEquals("Modern", SeriesGrouping.resolve(raw, identities)[8L])

        val migrated = SeriesGrouping.migrateLegacy(raw, identities.associateBy { it.id })
        assertEquals(
            setOf(
                SeriesGrouping.encode(3L, "/three", "Old"),
                stable,
            ),
            migrated,
        )
        assertTrue(migrated.all { SeriesGrouping.isStable(it) })
    }

    @Test
    fun `stable encoding handles colons unicode and empty urls`() {
        val identities = listOf(
            SeriesGrouping.EntryIdentity(1L, -2L, "/show:part?x=a:b"),
            SeriesGrouping.EntryIdentity(2L, 3L, ""),
        )
        val raw = setOf(
            SeriesGrouping.encode(-2L, "/show:part?x=a:b", "Serie: Año nuevo"),
            SeriesGrouping.encode(3L, "", "Vacía"),
        )

        val resolved = SeriesGrouping.resolve(raw, identities)
        assertEquals("Serie: Año nuevo", resolved[1L])
        assertEquals("Vacía", resolved[2L])
    }

    @Test
    fun `stable wins over legacy when both describe the same entry`() {
        val raw = setOf(
            "5:Legacy",
            SeriesGrouping.encode(10L, "/same", "Stable"),
        )
        val entries = listOf(SeriesGrouping.EntryIdentity(5L, 10L, "/same"))

        assertEquals(mapOf(5L to "Stable"), SeriesGrouping.resolve(raw, entries))
    }

    @Test
    fun `assign rename remove and ungroup operate on stable and legacy entries`() {
        val one = SeriesGrouping.EntryIdentity(1L, 10L, "/one")
        val two = SeriesGrouping.EntryIdentity(2L, 10L, "/two")
        val oldRaw = setOf("1:Old", "2:Other")
        val assigned = SeriesGrouping.assign(oldRaw, listOf(one, two), "Saga")
        assertEquals(
            setOf(
                SeriesGrouping.encode(10L, "/one", "Saga"),
                SeriesGrouping.encode(10L, "/two", "Saga"),
            ),
            assigned,
        )
        assertEquals(listOf("Saga"), SeriesGrouping.seriesNames(assigned))

        val renamed = SeriesGrouping.rename(assigned, "Saga", "Nueva: Saga")
        assertEquals(listOf("Nueva: Saga"), SeriesGrouping.seriesNames(renamed))

        // Selecting one member disbands the whole series, including a legacy leftover.
        val mixed = renamed + "3:Otra"
        assertEquals(setOf("3:Otra"), SeriesGrouping.ungroup(mixed, listOf(one)))
        assertEquals(emptySet<String>(), SeriesGrouping.removeSeries(renamed, "Nueva: Saga"))
    }

    @Test
    fun `legacy only entries are not considered stable`() {
        assertTrue(SeriesGrouping.isStable(SeriesGrouping.encode(1L, "/a", "A")))
        assertFalse(SeriesGrouping.isStable("1:A"))
        assertFalse(SeriesGrouping.isStable("v2:broken"))
    }
}
