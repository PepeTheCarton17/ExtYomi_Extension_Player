package eu.kanade.tachiyomi.ui.download.library.domain

import eu.kanade.tachiyomi.ui.download.library.model.DownloadEntry
import eu.kanade.tachiyomi.ui.download.library.model.DownloadTitle
import java.text.Collator

enum class DownloadTitleSort {
    TITLE,
    RECENT,
    SIZE,
    COUNT,
}

enum class DownloadEntryFilter {
    ALL,
    UNFINISHED,
    STARTED,
    FINISHED,
    BOOKMARKED,
}

enum class DownloadEntryOrder {
    SOURCE,
    NUMBER_ASCENDING,
    NUMBER_DESCENDING,
    MODIFIED,
    SIZE,
}

fun filterAndSortTitles(
    titles: List<DownloadTitle>,
    inLibrary: Boolean?,
    sourceId: Long?,
    sort: DownloadTitleSort,
    query: String,
    collator: Collator,
): List<DownloadTitle> {
    val titleOrder = Comparator<DownloadTitle> { left, right -> collator.compare(left.title, right.title) }
    val order = when (sort) {
        DownloadTitleSort.TITLE -> titleOrder
        DownloadTitleSort.RECENT -> compareByDescending(DownloadTitle::latestModifiedAt).then(titleOrder)
        DownloadTitleSort.SIZE -> compareByDescending<DownloadTitle> { it.bytes }.then(titleOrder)
        DownloadTitleSort.COUNT -> compareByDescending(DownloadTitle::count).then(titleOrder)
    }
    val text = query.trim()
    return titles.filter { title ->
        val matchesText = text.isEmpty() ||
            title.title.contains(text, ignoreCase = true) ||
            title.sourceName.contains(text, ignoreCase = true)
        (inLibrary == null || title.inLibrary == inLibrary) &&
            (sourceId == null || title.sourceId == sourceId) &&
            matchesText
    }.sortedWith(order)
}

fun sourcesOf(titles: List<DownloadTitle>, collator: Collator): List<DownloadTitle> =
    titles.distinctBy { it.sourceId }.sortedWith { left, right -> collator.compare(left.sourceName, right.sourceName) }

fun occupiedBytes(titles: List<DownloadTitle>): Long = titles.sumOf { it.bytes }

fun largestDownloads(titles: List<DownloadTitle>, limit: Int = 3): List<DownloadTitle> =
    titles.filter { it.bytes > 0 }.sortedByDescending { it.bytes }.take(limit)

fun filterAndSortEntries(
    entries: List<DownloadEntry>,
    filter: DownloadEntryFilter,
    order: DownloadEntryOrder,
): List<DownloadEntry> {
    val visible = when (filter) {
        DownloadEntryFilter.ALL -> entries
        DownloadEntryFilter.UNFINISHED -> entries.filterNot { it.finished }
        DownloadEntryFilter.STARTED -> entries.filter { it.started && !it.finished }
        DownloadEntryFilter.FINISHED -> entries.filter { it.finished }
        DownloadEntryFilter.BOOKMARKED -> entries.filter { it.bookmarked }
    }
    return when (order) {
        DownloadEntryOrder.SOURCE -> visible
        DownloadEntryOrder.NUMBER_ASCENDING -> visible.sortedWith(readingOrder)
        DownloadEntryOrder.NUMBER_DESCENDING -> visible.sortedWith(readingOrder).asReversed()
        DownloadEntryOrder.MODIFIED -> visible.sortedByDescending { it.modifiedAt }
        DownloadEntryOrder.SIZE -> visible.sortedByDescending { it.bytes }
    }
}

/**
 * The entry the main action opens: the one most recently left in the middle, otherwise the
 * lowest-numbered unfinished one (or the lowest of all when everything is finished).
 */
fun nextEntry(entries: List<DownloadEntry>): DownloadEntry? {
    val unfinished = entries.filterNot { it.finished }
    return unfinished.filter { it.started }.maxByOrNull { it.position }
        ?: (unfinished.ifEmpty { entries }).minWithOrNull(readingOrder)
}

private val readingOrder = compareBy<DownloadEntry> { it.number ?: Double.POSITIVE_INFINITY }
    .thenByDescending { it.sourceOrder }
