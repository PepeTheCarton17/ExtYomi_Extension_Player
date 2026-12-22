package eu.kanade.tachiyomi.ui.library

/**
 * Encoding helpers for the custom-series library preference.
 *
 * Memberships used to be stored as `"<localEntryId>:<seriesName>"`, which is only valid on the
 * device that created it: local database ids are reassigned after a restore or are simply
 * different on another device. Current entries encode the stable `(source, url)` identity instead:
 * `"v2:<source>:<urlLength>:<url><seriesName>"`. The url length makes the format unambiguous even
 * when the url or the series name contain `:` and keeps every legacy entry distinguishable because
 * a legacy entry always starts with its numeric id.
 */
object SeriesGrouping {
    private const val LEGACY_SEP = ':'
    private const val STABLE_PREFIX = "v2:"

    data class EntryIdentity(
        val id: Long,
        val source: Long,
        val url: String,
    )

    private sealed interface Parsed {
        val name: String

        data class Legacy(val id: Long, override val name: String) : Parsed
        data class Stable(val source: Long, val url: String, override val name: String) : Parsed
    }

    private fun parse(entry: String): Parsed? {
        if (entry.startsWith(STABLE_PREFIX)) {
            val rest = entry.substring(STABLE_PREFIX.length)
            val sourceEnd = rest.indexOf(LEGACY_SEP)
            if (sourceEnd <= 0) return null
            val source = rest.substring(0, sourceEnd).toLongOrNull() ?: return null
            val afterSource = rest.substring(sourceEnd + 1)
            val lengthEnd = afterSource.indexOf(LEGACY_SEP)
            if (lengthEnd <= 0) return null
            val urlLength = afterSource.substring(0, lengthEnd).toIntOrNull() ?: return null
            if (urlLength < 0) return null
            val urlStart = lengthEnd + 1
            val urlEnd = urlStart + urlLength
            if (urlEnd > afterSource.length) return null
            val url = afterSource.substring(urlStart, urlEnd)
            val name = afterSource.substring(urlEnd)
            if (name.isEmpty()) return null
            return Parsed.Stable(source, url, name)
        }
        val i = entry.indexOf(LEGACY_SEP)
        if (i <= 0) return null
        val id = entry.substring(0, i).toLongOrNull() ?: return null
        val name = entry.substring(i + 1)
        if (name.isEmpty()) return null
        return Parsed.Legacy(id, name)
    }

    /** Encodes one stable membership entry. */
    fun encode(source: Long, url: String, name: String): String =
        "$STABLE_PREFIX$source$LEGACY_SEP${url.length}$LEGACY_SEP$url$name"

    private fun encodeLegacy(id: Long, name: String): String = "$id$LEGACY_SEP$name"

    /** True when [entry] uses the stable `(source, url)` identity format. */
    fun isStable(entry: String): Boolean = parse(entry) is Parsed.Stable

    /**
     * Resolves [raw] memberships to local entry ids for [entries]. Stable memberships match by
     * `(source, url)`; legacy memberships still match their local id so pre-migration devices keep
     * working. Stable wins if both forms describe the same entry.
     */
    fun resolve(raw: Set<String>, entries: List<EntryIdentity>): Map<Long, String> {
        val stableByName = HashMap<Pair<Long, String>, String>()
        val legacyById = HashMap<Long, String>()
        raw.forEach { entry ->
            when (val parsed = parse(entry)) {
                is Parsed.Stable -> stableByName[parsed.source to parsed.url] = parsed.name
                is Parsed.Legacy -> legacyById[parsed.id] = parsed.name
                null -> Unit
            }
        }
        if (stableByName.isEmpty() && legacyById.isEmpty()) return emptyMap()

        val result = HashMap<Long, String>()
        entries.forEach { entry ->
            val name = stableByName[entry.source to entry.url] ?: legacyById[entry.id]
            if (name != null) result[entry.id] = name
        }
        return result
    }

    /**
     * Existing series names that actually form a group (>=2 members), sorted for display. A leftover
     * 1-member remnant isn't a real group and shouldn't be suggested (it wouldn't even render as one).
     */
    fun seriesNames(raw: Set<String>): List<String> =
        raw.mapNotNull { parse(it)?.name }
            .groupingBy { it }
            .eachCount()
            .filterValues { it >= 2 }
            .keys
            .sorted()

    /**
     * Returns [raw] with [entries] (re)assigned to [name], dropping any previous membership for them.
     */
    fun assign(raw: Set<String>, entries: List<EntryIdentity>, name: String): Set<String> {
        val targetIds = entries.map { it.id }.toSet()
        val targetKeys = entries.map { it.source to it.url }.toSet()
        val remaining = raw.filterNot { rawEntry ->
            when (val parsed = parse(rawEntry)) {
                is Parsed.Legacy -> parsed.id in targetIds
                is Parsed.Stable -> (parsed.source to parsed.url) in targetKeys
                null -> false
            }
        }
        val encoded = entries
            .distinctBy { it.source to it.url }
            .map { encode(it.source, it.url, name) }
        return (remaining + encoded).toCollection(LinkedHashSet())
    }

    /** Returns [raw] with any membership for [entries] removed (ungroup). */
    fun remove(raw: Set<String>, entries: List<EntryIdentity>): Set<String> {
        val targetIds = entries.map { it.id }.toSet()
        val targetKeys = entries.map { it.source to it.url }.toSet()
        return raw.filterNot { rawEntry ->
            when (val parsed = parse(rawEntry)) {
                is Parsed.Legacy -> parsed.id in targetIds
                is Parsed.Stable -> (parsed.source to parsed.url) in targetKeys
                null -> false
            }
        }.toCollection(LinkedHashSet())
    }

    /** Returns [raw] with every membership of the custom series [name] removed. */
    fun removeSeries(raw: Set<String>, name: String): Set<String> =
        raw.filterNot { parse(it)?.name == name }.toCollection(LinkedHashSet())

    /** Returns [raw] with every membership of [oldName] renamed to [newName]. */
    fun rename(raw: Set<String>, oldName: String, newName: String): Set<String> =
        raw.map { rawEntry ->
            val parsed = parse(rawEntry) ?: return@map rawEntry
            if (parsed.name != oldName) return@map rawEntry
            when (parsed) {
                is Parsed.Legacy -> encodeLegacy(parsed.id, newName)
                is Parsed.Stable -> encode(parsed.source, parsed.url, newName)
            }
        }.toCollection(LinkedHashSet())

    /**
     * Removes the selected [entries] from any custom series. When a selection belongs to a series,
     * the whole series is disbanded so ungrouping a collapsed folder head behaves like ungrouping
     * the folder.
     */
    fun ungroup(raw: Set<String>, entries: List<EntryIdentity>): Set<String> {
        if (entries.isEmpty()) return raw
        val seriesOfSelection = resolve(raw, entries).values.toSet()
        val targetIds = entries.map { it.id }.toSet()
        val targetKeys = entries.map { it.source to it.url }.toSet()
        return raw.filterNot { rawEntry ->
            val parsed = parse(rawEntry) ?: return@filterNot false
            val matchesTarget = when (parsed) {
                is Parsed.Legacy -> parsed.id in targetIds
                is Parsed.Stable -> (parsed.source to parsed.url) in targetKeys
            }
            matchesTarget || parsed.name in seriesOfSelection
        }.toCollection(LinkedHashSet())
    }

    /**
     * Converts legacy `"<id>:<name>"` memberships whose id is present in [identitiesById] to the
     * stable format. Stable memberships are kept as-is; legacy memberships that cannot be resolved
     * are dropped so they can never point at an unrelated local entry. Output is deterministic.
     */
    fun migrateLegacy(
        raw: Set<String>,
        identitiesById: Map<Long, EntryIdentity>,
    ): Set<String> {
        val byIdentity = LinkedHashMap<Pair<Long, String>, String>()
        val sorted = raw.sorted()
        sorted.forEach { rawEntry ->
            val parsed = parse(rawEntry) as? Parsed.Stable ?: return@forEach
            val key = parsed.source to parsed.url
            if (!byIdentity.containsKey(key)) byIdentity[key] = parsed.name
        }
        sorted.forEach { rawEntry ->
            val parsed = parse(rawEntry) as? Parsed.Legacy ?: return@forEach
            val identity = identitiesById[parsed.id] ?: return@forEach
            val key = identity.source to identity.url
            if (!byIdentity.containsKey(key)) byIdentity[key] = parsed.name
        }
        return byIdentity.entries
            .map { (key, name) -> encode(key.first, key.second, name) }
            .sorted()
            .toCollection(LinkedHashSet())
    }
}
