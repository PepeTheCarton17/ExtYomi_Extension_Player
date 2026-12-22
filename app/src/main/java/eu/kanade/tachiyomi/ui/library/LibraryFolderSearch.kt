package eu.kanade.tachiyomi.ui.library

/**
 * Filters one category's library items for search while keeping custom-series folders folded.
 * A real series folder (two or more global members) matches when the folder name matches or any
 * member matches; it is emitted once at the position of its first member instead of exposing the
 * matching members as loose entries. Lone remnants and ungrouped entries use the normal search.
 */
internal fun <T> foldSearchResultsIntoFolders(
    items: List<T>,
    query: String,
    folderMembers: Map<String, List<T>>,
    seriesName: (T) -> String?,
    matches: (T, String) -> Boolean,
    createFolder: (String, List<T>) -> T,
): List<T> {
    val matchingFolders = folderMembers.asSequence()
        .filter { (name, members) ->
            members.size >= 2 && (name.contains(query, ignoreCase = true) || members.any { matches(it, query) })
        }
        .map { it.key }
        .toSet()
    val seenFolders = HashSet<String>()
    val result = ArrayList<T>(items.size)
    for (item in items) {
        val name = seriesName(item)
        val members = name?.let { folderMembers[it] }.orEmpty()
        when {
            name != null && members.size >= 2 -> {
                if (name in matchingFolders && seenFolders.add(name)) {
                    result += createFolder(name, members)
                }
            }
            matches(item, query) -> result += item
        }
    }
    return result
}
