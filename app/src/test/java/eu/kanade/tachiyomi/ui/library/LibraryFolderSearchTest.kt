package eu.kanade.tachiyomi.ui.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LibraryFolderSearchTest {

    private data class Item(
        val title: String,
        val seriesName: String? = null,
        val isFolder: Boolean = false,
    )

    private fun search(
        items: List<Item>,
        query: String,
        folderMembers: Map<String, List<Item>>,
    ): List<Item> = foldSearchResultsIntoFolders(
        items = items,
        query = query,
        folderMembers = folderMembers,
        seriesName = { it.seriesName },
        matches = { item, constraint -> item.title.contains(constraint, true) },
        createFolder = { name, _ -> Item(name, name, isFolder = true) },
    )

    @Test
    fun `a matching grouped member keeps the series folder folded`() {
        val first = Item("Naruto 1", "Naruto")
        val second = Item("Naruto 2", "Naruto")
        val other = Item("Bleach")
        val folderMembers = mapOf("Naruto" to listOf(first, second))

        val result = search(listOf(first, other, second), "Naruto 2", folderMembers)

        assertEquals(1, result.size)
        assertTrue(result.single().isFolder)
        assertEquals("Naruto", result.single().title)
    }

    @Test
    fun `searching the folder name shows the folder once`() {
        val first = Item("Alpha", "Saga")
        val second = Item("Beta", "Saga")
        val folderMembers = mapOf("Saga" to listOf(first, second))

        val result = search(listOf(first, second), "SAGA", folderMembers)

        assertEquals(1, result.size)
        assertTrue(result.single().isFolder)
        assertEquals("Saga", result.single().title)
    }

    @Test
    fun `ungrouped entries still match and non matching groups disappear`() {
        val first = Item("Alpha", "Saga")
        val second = Item("Beta", "Saga")
        val other = Item("Gamma")
        val folderMembers = mapOf("Saga" to listOf(first, second))

        val result = search(listOf(first, other, second), "Gamma", folderMembers)

        assertEquals(listOf(other), result)
    }

    @Test
    fun `a singleton legacy membership stays a normal entry`() {
        val solo = Item("Solo", "Old group")
        val folderMembers = mapOf("Old group" to listOf(solo))

        val result = search(listOf(solo), "Solo", folderMembers)

        assertEquals(listOf(solo), result)
        assertFalse(result.single().isFolder)
    }
}
