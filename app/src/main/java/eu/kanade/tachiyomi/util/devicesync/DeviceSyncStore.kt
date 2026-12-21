package eu.kanade.tachiyomi.util.devicesync

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** An event received from a peer, kept until it has been applied and acknowledged. */
@Serializable
internal data class DeviceIncomingEvent(
    val from: String,
    val event: DeviceSyncEvent,
    val receivedAt: Long = 0L,
)

internal fun deviceSyncEventFile(opId: String): String? {
    if (opId.isEmpty() || opId.length > 128) return null
    for (char in opId) {
        val allowed = char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char == '_' || char == '-'
        if (!allowed) return null
    }
    return "$opId.json"
}

private fun isValidDeviceSyncEventFileName(name: String): Boolean =
    name.endsWith(".json") && deviceSyncEventFile(name.removeSuffix(".json")) != null

private fun DeviceSyncEvent.outboxGenerationKey(): String {
    val entry = entry
    val filter = filter
    val categoryOp = categoryOp
    val repoDelta = repoDelta
    return when {
        entry != null -> "entry:${entry.key}"
        filter != null -> "filter:${filter.key}"
        categoryOp != null -> "category:${categoryOp.kind}:${categoryOp.name}:${categoryOp.entryKey}"
        repoDelta != null -> "repo:${repoDelta.kind}:${repoDelta.op}:${repoDelta.lastEditedAt}:$opId"
        else -> "event:$opId"
    }
}

private data class OutboxMeta(
    val fileName: String,
    val opId: String,
    val createdAt: Long,
    val revision: Long,
    val chars: Int,
    val generationKey: String,
)

private class DeviceSyncCache {
    val lock = Any()
    val outbox = HashMap<String, OutboxMeta>()
    var acks: MutableMap<String, MutableMap<String, Long>>? = null
}

private data class SyncedOutbox(
    val names: Set<String>,
    val metas: List<OutboxMeta>,
)

/**
 * App-private transport files. A delta event is deleted only when every paired device has sent an
 * ACK for it; until then the outbox keeps the payload and a small per-peer ACK cursor.
 */
class DeviceSyncStore(context: Context) {

    private val root = File(context.applicationContext.filesDir, "device-sync")
    private val outbox = File(root, "outbox")
    private val inbox = File(root, "inbox")
    private val configFile = File(root, "config.json")
    private val hashesFile = File(root, "hashes.json")
    private val acksFile = File(root, "acks.json")
    private val pendingAcksFile = File(root, "pending-acks.json")
    private val categoriesFile = File(root, "categories.json")
    private val settingHashesFile = File(root, "setting-hashes.json")
    private val appliedFile = File(root, "applied.json")
    private val appliedRevisionsFile = File(root, "applied-revisions.json")
    private val appliedAuthorsFile = File(root, "applied-authors.json")
    private val revisionFile = File(root, "revision.json")
    private val categoryStateFile = File(root, "category-state.json")
    private val activityFile = File(root, "last-activity.txt")
    private val cursorsFile = File(root, "outbox-cursors.json")
    private val deliveryCursorsFile = File(root, "delivery-cursors.json")
    private val repoMetaFile = File(root, "repo-sync.json")
    private val splitMarker = File(root, "outbox-split-v2.json")

    /** One-shot migration: teach the peer about folders that were private before this build. */
    private val privacyMarker = File(root, "category-privacy-v1.json")

    /**
     * 0.1.60: category ops/states gained a `kind`. Legacy files keyed folders by plain name, which
     * let an empty novel folder appear in anime and manga. Discarding the legacy state forces a
     * typed baseline re-seed on the next build (without emitting ops).
     */
    private val categoryStateV2Marker = File(root, "category-state-v2.json")
    private val mutex = Mutex()
    private val cache: DeviceSyncCache
        get() = cacheFor(root)

    init {
        outbox.mkdirs()
        inbox.mkdirs()
    }

    suspend fun loadConfig(): DeviceSyncConfig = withLock {
        read(configFile)?.toDeviceSyncConfig() ?: DeviceSyncConfig()
    }

    suspend fun saveConfig(config: DeviceSyncConfig) = withLock { write(configFile, config.toJson()) }

    /**
     * Wall clock of the last real sync activity: a library event arriving or leaving, or an ACK.
     * Heartbeats, peer heartbeats (`lastSeen`) and polling never touch this, so the background
     * worker can stop after a quiet period instead of keeping the device awake forever.
     */
    suspend fun touchActivity() = withLock { touchActivityLocked() }

    private fun touchActivityLocked() {
        write(activityFile, System.currentTimeMillis().toString())
    }

    suspend fun lastActivityAt(): Long = withLock { read(activityFile)?.toLongOrNull() ?: 0L }

    suspend fun deviceId(): String = withLock {
        val current = read(configFile)?.toDeviceSyncConfig() ?: DeviceSyncConfig()
        val id = current.deviceId.ifBlank { UUID.randomUUID().toString() }
        if (id != current.deviceId) {
            write(configFile, current.copy(deviceId = id).toJson())
        }
        id
    }

    suspend fun loadHashes(): Map<String, String> = withLock {
        runCatching {
            deviceSyncJson.decodeFromString<Map<String, String>>(read(hashesFile).orEmpty())
        }.getOrDefault(emptyMap())
    }

    suspend fun saveHashes(hashes: Map<String, String>) = withLock {
        write(hashesFile, deviceSyncJson.encodeToString(hashes))
    }

    /** Per-entry category versions: positive = added, negative = removed. */
    suspend fun loadCategoryVersions(): Map<String, Map<String, Long>> = withLock {
        runCatching {
            deviceSyncJson.decodeFromString<Map<String, Map<String, Long>>>(read(categoriesFile).orEmpty())
        }.getOrDefault(emptyMap())
    }

    suspend fun saveCategoryVersions(versions: Map<String, Map<String, Long>>) = withLock {
        write(categoriesFile, deviceSyncJson.encodeToString(versions))
    }

    suspend fun loadSettingHashes(): Map<String, String> = withLock {
        runCatching {
            deviceSyncJson.decodeFromString<Map<String, String>>(read(settingHashesFile).orEmpty())
        }.getOrDefault(emptyMap())
    }

    suspend fun saveSettingHashes(hashes: Map<String, String>) = withLock {
        write(settingHashesFile, deviceSyncJson.encodeToString(hashes))
    }

    /**
     * Newest winning generation timestamp per entry (or filter key), whether authored locally or
     * received: an older event from the peer must not overwrite a newer local or remote state.
     */
    suspend fun loadApplied(): Map<String, Long> = withLock {
        runCatching {
            deviceSyncJson.decodeFromString<Map<String, Long>>(read(appliedFile).orEmpty())
        }.getOrDefault(emptyMap())
    }

    suspend fun saveApplied(applied: Map<String, Long>) = withLock {
        write(appliedFile, deviceSyncJson.encodeToString(applied))
    }

    /**
     * Logical revisions travel with events; wall-clock timestamps alone let a skewed clock undo a
     * newer migration. Keep them in a separate file so legacy `applied.json` values stay valid.
     */
    suspend fun loadAppliedRevisions(): Map<String, Long> = withLock {
        runCatching {
            deviceSyncJson.decodeFromString<Map<String, Long>>(read(appliedRevisionsFile).orEmpty())
        }.getOrDefault(emptyMap())
    }

    suspend fun saveAppliedRevisions(revisions: Map<String, Long>) = withLock {
        write(appliedRevisionsFile, deviceSyncJson.encodeToString(revisions))
    }

    /** Author of each winning generation, the final deterministic conflict tie-breaker. */
    suspend fun loadAppliedAuthors(): Map<String, String> = withLock {
        runCatching {
            deviceSyncJson.decodeFromString<Map<String, String>>(read(appliedAuthorsFile).orEmpty())
        }.getOrDefault(emptyMap())
    }

    suspend fun saveAppliedAuthors(authors: Map<String, String>) = withLock {
        write(appliedAuthorsFile, deviceSyncJson.encodeToString(authors))
    }

    suspend fun loadRevision(): Long = withLock {
        read(revisionFile)?.toLongOrNull() ?: 0L
    }

    /** Advances to the highest revision seen locally or from a peer. */
    suspend fun observeRevision(value: Long) = withLock {
        if (value > (read(revisionFile)?.toLongOrNull() ?: 0L)) {
            write(revisionFile, value.toString())
        }
    }

    suspend fun saveRevision(value: Long) = withLock {
        write(revisionFile, value.toString())
    }

    suspend fun categoryStateInitialized(): Boolean = withLock { categoryStateFile.exists() }

    suspend fun categoryPrivacyInitialized(): Boolean = withLock { privacyMarker.exists() }

    suspend fun markCategoryPrivacyInitialized() = withLock { write(privacyMarker, "1") }

    /**
     * Migrates legacy plain-name category state. Returns true when a legacy state was discarded,
     * so the caller can re-seed a typed baseline without emitting spurious category ops.
     */
    suspend fun migrateCategoryStatesV2(): Boolean = withLock {
        if (categoryStateV2Marker.exists()) return@withLock false
        val hadLegacy = categoryStateFile.exists()
        if (hadLegacy) categoryStateFile.delete()
        write(categoryStateV2Marker, "1")
        hadLegacy
    }

    suspend fun loadCategoryStates(): Map<String, DeviceSyncCategoryState> = withLock {
        runCatching {
            deviceSyncJson.decodeFromString<Map<String, DeviceSyncCategoryState>>(
                read(categoryStateFile).orEmpty(),
            )
        }.getOrDefault(emptyMap())
    }

    suspend fun saveCategoryStates(states: Map<String, DeviceSyncCategoryState>) = withLock {
        write(categoryStateFile, deviceSyncJson.encodeToString(states))
    }

    internal suspend fun loadRepoMarkers(): Map<String, DeviceSyncRepoMarker> = withLock {
        readRepoMarkersLocked()
    }

    internal suspend fun saveRepoMarkers(markers: Map<String, DeviceSyncRepoMarker>) = withLock {
        writeRepoMarkersLocked(markers)
    }

    /**
     * Advances a repo section's "last synced" watermark only when the ACKs pruned every event of
     * that edit from the outbox. The URL baseline is left untouched: it was captured when the
     * events were queued (or applied), so an edit made meanwhile is still detected afterwards.
     */
    internal suspend fun confirmRepoDeltas() = DeviceSyncRepoLock.mutex.withLock {
        withLock {
            val markers = readRepoMarkersLocked()
            if (markers.isEmpty()) return@withLock
            val liveOps = syncOutbox().names.mapTo(HashSet()) { it.removeSuffix(".json") }
            val confirmed = markers.mapValues { (_, marker) ->
                if (marker.pendingOpIds.isNotEmpty() && marker.pendingOpIds.none { it in liveOps }) {
                    marker.copy(
                        lastSyncedAt = maxOf(marker.lastSyncedAt, marker.pendingEditedAt),
                        pendingOpIds = emptyList(),
                        pendingEditedAt = 0L,
                    )
                } else {
                    marker
                }
            }
            if (confirmed != markers) writeRepoMarkersLocked(confirmed)
        }
    }

    private fun readRepoMarkersLocked(): Map<String, DeviceSyncRepoMarker> = runCatching {
        deviceSyncJson.decodeFromString<Map<String, DeviceSyncRepoMarker>>(read(repoMetaFile).orEmpty())
    }.getOrDefault(emptyMap())

    private fun writeRepoMarkersLocked(markers: Map<String, DeviceSyncRepoMarker>) {
        write(repoMetaFile, deviceSyncJson.encodeToString(markers))
    }

    /**
     * Reads one bounded batch. The cursor is carried by the event itself, not by its file: ACKs
     * delete outbox files as soon as every peer confirms, which made a file-name cursor restart
     * from the beginning and never reach later events.
     */
    internal suspend fun outboxBatch(
        cursor: OutboxCursor?,
        maxEvents: Int,
        maxChars: Int,
    ): List<DeviceSyncEvent> = withLock {
        val selected = syncOutbox().metas
            .sortedWith(compareBy<OutboxMeta> { it.createdAt }.thenBy { it.opId })
            .afterCursor(cursor)
            .nextBatchMeta(maxEvents, maxChars)
        readOutboxEvents(selected)
    }

    /**
     * Events this peer has not confirmed yet. This is deliberately a rotation, not a delete cursor:
     * with no ACK the old code selected the same 24 files every tick, so the remaining thousands
     * were never even attempted. The cursor only remembers which batch was tried last; pruning
     * still requires an ACK from every active peer, so rotating cannot lose an event.
     */
    internal suspend fun outboxBatchForPeer(
        peerId: String,
        maxEvents: Int,
        maxChars: Int,
    ): List<DeviceSyncEvent> = withLock {
        val acked = ackedBy(peerId)
        val pending = syncOutbox().metas
            .filterNot { it.opId in acked }
            .sortedWith(compareBy<OutboxMeta> { it.createdAt }.thenBy { it.opId })
        if (pending.isEmpty()) {
            clearDeliveryCursor(peerId)
            return@withLock emptyList<DeviceSyncEvent>()
        }
        val cursors = readDeliveryCursors()
        val last = cursors[peerId]
        val nextIndex = if (last.isNullOrBlank()) {
            0
        } else {
            pending.indexOfFirst { it.opId == last } + 1
        }
        val rotated = if (nextIndex in 1 until pending.size) {
            pending.drop(nextIndex) + pending.take(nextIndex)
        } else {
            pending
        }
        val batch = rotated.nextBatchMeta(maxEvents, maxChars)
        if (batch.isNotEmpty()) {
            cursors[peerId] = batch.last().opId
            write(deliveryCursorsFile, deviceSyncJson.encodeToString(cursors))
        }
        readOutboxEvents(batch)
    }

    private fun readDeliveryCursors(): MutableMap<String, String> = runCatching {
        deviceSyncJson.decodeFromString<Map<String, String>>(read(deliveryCursorsFile).orEmpty())
            .toMutableMap()
    }.getOrDefault(mutableMapOf())

    private fun clearDeliveryCursor(peerId: String) {
        val cursors = readDeliveryCursors()
        if (cursors.remove(peerId) != null) {
            write(deliveryCursorsFile, deviceSyncJson.encodeToString(cursors))
        }
    }

    /**
     * Non-mutating work check for session opening. [outboxBatchForPeer] advances the delivery
     * cursor, so using it just to ask "is there anything to send?" would skip the first event when
     * the real send happened later in the same cycle.
     */
    internal suspend fun hasOutboundForPeer(peerId: String): Boolean = withLock {
        val acked = ackedBy(peerId)
        syncOutbox().names.any { it.removeSuffix(".json") !in acked }
    }

    internal suspend fun outboxCursor(peerId: String): OutboxCursor? = withLock { readCursors()[peerId] }

    internal suspend fun saveOutboxCursor(peerId: String, cursor: OutboxCursor) = withLock {
        val cursors = readCursors()
        cursors[peerId] = cursor
        write(cursorsFile, deviceSyncJson.encodeToString(cursors))
    }

    private fun readCursors(): MutableMap<String, OutboxCursor> = runCatching {
        deviceSyncJson.decodeFromString<Map<String, OutboxCursor>>(read(cursorsFile).orEmpty())
            .toMutableMap()
    }.getOrDefault(mutableMapOf())

    suspend fun enqueue(event: DeviceSyncEvent) = withLock {
        if (writeOutboxEventLocked(event)) touchActivityLocked()
    }

    internal suspend fun enqueueAll(events: List<DeviceSyncEvent>) = withLock {
        var wrote = false
        events.forEach { if (writeOutboxEventLocked(it)) wrote = true }
        if (wrote) touchActivityLocked()
    }

    private fun writeOutboxEventLocked(event: DeviceSyncEvent): Boolean {
        val name = deviceSyncEventFile(event.opId) ?: return false
        val json = event.toJson()
        write(File(outbox, name), json)
        cacheOutboxPut(name, event, json.length)
        return true
    }

    /**
     * One-time repair for outboxes written before entries were split: an entry with thousands of
     * chapters could never fit in an encrypted message, so its opId stayed pending forever. The
     * marker keeps this scan off the hot path of library observers.
     */
    internal suspend fun splitOversizedOutbox(maxChars: Int): Int = withLock {
        if (splitMarker.exists()) return@withLock 0
        var splits = 0
        syncOutbox().metas.forEach meta@{ meta ->
            if (meta.chars <= maxChars) return@meta
            val event = runCatching {
                read(File(outbox, meta.fileName))?.toDeviceSyncEvent()
            }.getOrNull() ?: return@meta
            val chunks = event.splitForSize(maxChars)
            if (chunks.size < 2) return@meta
            chunks.forEach { chunk ->
                val chunkName = deviceSyncEventFile(chunk.opId) ?: return@forEach
                val json = chunk.toJson()
                write(File(outbox, chunkName), json)
                cacheOutboxPut(chunkName, chunk, json.length)
            }
            // The first chunk keeps the original opId and overwrites that file in place.
            if (chunks.none { it.opId == event.opId }) {
                File(outbox, meta.fileName).delete()
                cacheOutboxRemove(meta.fileName)
            }

            // The original event was a superset of every chunk, so an ACK for it proves all of them.
            val acks = readAcks()
            var ackChanged = false
            acks.values.forEach { bucket ->
                val at = bucket.remove(event.opId)
                if (at != null) {
                    chunks.forEach { bucket[it.opId] = at }
                    ackChanged = true
                }
            }
            if (ackChanged) writeAcks(acks)

            val cursors = readDeliveryCursors()
            val repaired = cursors.mapValues {
                if (it.value == event.opId) chunks.last().opId else it.value
            }
            if (repaired != cursors) {
                write(deliveryCursorsFile, deviceSyncJson.encodeToString(repaired))
            }
            // Report the number of chunks created: that is the number of outbox files a
            // caller must expect, and it makes the one-time repair observable in tests.
            splits += chunks.size
        }
        write(splitMarker, "1")
        splits
    }

    /**
     * Keeps only the newest generation of each entry/filter/category in the outbox. Older events
     * carry the same full state, so removing them drops redundant history, not data. Split chunks
     * stay separate because they share revision and createdAt but hold different chapters.
     */
    internal suspend fun compactOutbox(): Int = withLock {
        val metas = syncOutbox().metas
        val generations = LinkedHashMap<String, MutableList<OutboxMeta>>()
        metas.forEach { meta ->
            generations.getOrPut(meta.generationKey) { mutableListOf() } += meta
        }
        // A split entry is several events with the same key AND revision but different chapters
        // and opIds. They are one generation: keep every chunk. Only older revisions are redundant.
        val kept = generations.values.flatMap { generation ->
            val newest = generation.maxOf { it.revision }
            generation.filter { it.revision == newest }
        }
        val keptIds = kept.map { it.opId }.toSet()
        val discardedMetas = metas.filter { it.opId !in keptIds }
        val discarded = discardedMetas.map { it.opId }.toSet()
        discardedMetas.forEach {
            File(outbox, it.fileName).delete()
            cacheOutboxRemove(it.fileName)
        }

        if (discarded.isNotEmpty()) {
            val acks = readAcks()
            acks.values.forEach { it.keys.removeAll(discarded) }
            writeAcks(acks)

            val pending = readPendingAcks()
            pending.values.forEach { it.removeAll(discarded) }
            val pendingIterator = pending.entries.iterator()
            while (pendingIterator.hasNext()) {
                if (pendingIterator.next().value.isEmpty()) pendingIterator.remove()
            }
            writePendingAcks(pending)

            val deliveryCursors = readDeliveryCursors()
            val cleanedDelivery = deliveryCursors.filterValues { it !in discarded }
            if (cleanedDelivery != deliveryCursors) {
                write(deliveryCursorsFile, deviceSyncJson.encodeToString(cleanedDelivery))
            }
            val cursors = readCursors()
            val cleaned = cursors.filterValues { it.opId !in discarded }
            if (cleaned != cursors) {
                write(cursorsFile, deviceSyncJson.encodeToString(cleaned))
            }
        }
        discarded.size
    }

    /** Remote events are persisted before they are applied, so a crash cannot lose changes. */
    suspend fun enqueueIncoming(from: String, events: List<DeviceSyncEvent>) = withLock {
        if (from.isBlank()) return@withLock
        var wrote = false
        events.forEach { event ->
            val name = deviceSyncEventFile(event.opId) ?: return@forEach
            val wrapper = DeviceIncomingEvent(from, event, System.currentTimeMillis())
            write(File(inbox, name), deviceSyncJson.encodeToString(wrapper))
            wrote = true
        }
        if (wrote) touchActivityLocked()
    }

    internal suspend fun inboxBatch(maxEvents: Int): List<DeviceIncomingEvent> = withLock {
        validEventFiles(inbox)
            .sortedBy { it.lastModified() }
            .take(maxEvents)
            .mapNotNull {
                runCatching {
                    read(it)?.let { json -> deviceSyncJson.decodeFromString<DeviceIncomingEvent>(json) }
                }.getOrNull()
            }
    }

    suspend fun dropIncoming(opIds: List<String>) = withLock {
        opIds.forEach { opId ->
            val name = deviceSyncEventFile(opId) ?: return@forEach
            File(inbox, name).delete()
        }
    }

    suspend fun inboxCount(): Int = withLock {
        validEventFiles(inbox).size
    }

    /** ACKs that could not be delivered are retried on the next sync tick. */
    suspend fun addPendingAcks(peerId: String, opIds: List<String>) = withLock {
        if (peerId.isBlank() || opIds.isEmpty()) return@withLock
        val acks = readPendingAcks()
        val bucket = acks.getOrPut(peerId) { mutableListOf() }
        opIds.forEach { if (it !in bucket) bucket += it }
        writePendingAcks(acks)
        touchActivityLocked()
    }

    suspend fun pendingAcks(peerId: String, limit: Int): List<String> = withLock {
        readPendingAcks()[peerId].orEmpty().take(limit)
    }

    /** Peer ids with ACKs waiting to be retried, including peers removed from config. */
    suspend fun pendingAckPeers(): Set<String> = withLock { readPendingAcks().keys.toSet() }

    suspend fun removePendingAcks(peerId: String, opIds: List<String>) = withLock {
        if (opIds.isEmpty()) return@withLock
        val acks = readPendingAcks()
        val bucket = acks[peerId] ?: return@withLock
        bucket.removeAll(opIds.toSet())
        if (bucket.isEmpty()) acks.remove(peerId) else acks[peerId] = bucket
        writePendingAcks(acks)
        touchActivityLocked()
    }

    suspend fun acknowledge(peerId: String, opIds: List<String>) = withLock {
        if (opIds.isEmpty()) return@withLock
        val config = read(configFile)?.toDeviceSyncConfig() ?: DeviceSyncConfig()
        // A peer from an old session can never ACK the new code; do not let it block pruning.
        val activePeers = if (config.code.isBlank()) {
            config.peers
        } else {
            config.peers.filter { it.code == config.code }
        }
        val peers = activePeers.map { it.deviceId }.toSet()
        val acks = readAcks()

        val now = System.currentTimeMillis()
        val peerAcks = acks.getOrPut(peerId) { mutableMapOf() }
        opIds.forEach { peerAcks[it] = now }

        val synced = syncOutbox()
        val liveOps = synced.metas.mapTo(HashSet()) { it.opId }
        // Forget peers that were unpaired and ACKs for payloads that no longer exist.
        acks.keys.retainAll { it in peers || it == peerId }
        acks.values.forEach { it.keys.retainAll { op -> op in liveOps } }

        val ackedByAll = liveOps.filter { op -> peers.isNotEmpty() && peers.all { acks[it]?.containsKey(op) == true } }
        val pruned = ackedByAll.toSet()
        if (pruned.isNotEmpty()) {
            synced.metas.forEach { meta ->
                if (meta.opId in pruned) {
                    File(outbox, meta.fileName).delete()
                    cacheOutboxRemove(meta.fileName)
                }
            }
        }
        acks.values.forEach { it.keys.removeAll(pruned) }
        writeAcks(acks)
        // A rotated cursor can point at a file that was just pruned; drop those so the next
        // batch starts at the oldest still-unacknowledged event again.
        val cursors = readDeliveryCursors()
        val survived = liveOps - pruned
        val cleaned = cursors.filterValues { it in survived }
        if (cleaned != cursors) write(deliveryCursorsFile, deviceSyncJson.encodeToString(cleaned))
        touchActivityLocked()
    }

    /** Local changes that are still waiting for an ACK from every paired device. */
    suspend fun outgoingPending(): Int = withLock {
        syncOutbox().names.size
    }

    private fun cachedAcks(): MutableMap<String, MutableMap<String, Long>> {
        val cache = cache
        synchronized(cache.lock) { cache.acks }?.let { return it }
        val loaded = runCatching {
            deviceSyncJson.decodeFromString<MutableMap<String, MutableMap<String, Long>>>(
                read(acksFile).orEmpty(),
            )
        }.getOrDefault(mutableMapOf())
        synchronized(cache.lock) {
            cache.acks?.let { return it }
            cache.acks = loaded
        }
        return loaded
    }

    private fun readAcks(): MutableMap<String, MutableMap<String, Long>> =
        cachedAcks().mapValues { (_, bucket) -> bucket.toMutableMap() }.toMutableMap()

    private fun ackedBy(peerId: String): Set<String> =
        cachedAcks()[peerId]?.keys?.toSet().orEmpty()

    private fun writeAcks(acks: Map<String, Map<String, Long>>) {
        write(acksFile, deviceSyncJson.encodeToString(acks))
        val snapshot = acks.mapValues { (_, bucket) -> bucket.toMutableMap() }.toMutableMap()
        val cache = cache
        synchronized(cache.lock) { cache.acks = snapshot }
    }

    private fun readPendingAcks(): MutableMap<String, MutableList<String>> {
        val decoded = runCatching {
            deviceSyncJson.decodeFromString<Map<String, List<String>>>(read(pendingAcksFile).orEmpty())
        }.getOrDefault(emptyMap())
        return decoded.mapValues { it.value.toMutableList() }.toMutableMap()
    }

    private fun writePendingAcks(acks: Map<String, List<String>>) =
        write(pendingAcksFile, deviceSyncJson.encodeToString(acks))

    suspend fun forgetPeer(peerId: String) = withLock {
        val config = read(configFile)?.toDeviceSyncConfig() ?: DeviceSyncConfig()
        val peers = config.peers.filterNot { it.deviceId == peerId }
        // Forgetting the last device also ends the publish session: the QR belongs to an explicit
        // "Publish this device" action, not to a code/password left in storage.
        val next = if (peers.isEmpty()) {
            config.copy(peers = peers, hosting = false, joinTarget = null)
        } else {
            config.copy(peers = peers)
        }
        write(configFile, next.toJson())
        val acks = readAcks()
        acks.remove(peerId)
        writeAcks(acks)
        val pending = readPendingAcks()
        pending.remove(peerId)
        writePendingAcks(pending)
        val cursors = readCursors()
        cursors.remove(peerId)
        write(cursorsFile, deviceSyncJson.encodeToString(cursors))
        clearDeliveryCursor(peerId)
    }

    suspend fun fingerprint(entry: DeviceSyncEntry): String = withContext(Dispatchers.Default) {
        // Revision metadata is conflict-control data, not library state. Including it made a
        // received event look like a new local change and produced an endless echo.
        val normalized = entry.copy(
            updatedAt = 0L,
            revision = 0L,
            author = "",
            categoryVersions = emptyMap(),
            categoryAuthors = emptyMap(),
            categoryCounts = emptyMap(),
            chapters = entry.chapters.map { it.copy(updatedAt = 0L) },
        )
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(deviceSyncJson.encodeToString(normalized).toByteArray())
        bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun validEventFiles(dir: File): List<File> =
        dir.list().orEmpty()
            .filter { isValidDeviceSyncEventFileName(it) }
            .map { File(dir, it) }

    private fun syncOutbox(): SyncedOutbox {
        val names = outbox.list().orEmpty().filter { isValidDeviceSyncEventFileName(it) }
        val nameSet = names.toHashSet()
        val missing = ArrayList<String>()
        val cache = cache
        synchronized(cache.lock) {
            val iterator = cache.outbox.keys.iterator()
            while (iterator.hasNext()) {
                if (iterator.next() !in nameSet) iterator.remove()
            }
            for (name in names) {
                if (name !in cache.outbox) missing += name
            }
        }
        if (missing.isNotEmpty()) {
            val loaded = ArrayList<Pair<String, OutboxMeta>>()
            for (name in missing) {
                val text = runCatching { read(File(outbox, name)) }.getOrNull() ?: continue
                val event = runCatching { text.toDeviceSyncEvent() }.getOrNull() ?: continue
                if (event.opId != name.removeSuffix(".json")) continue
                loaded += name to OutboxMeta(
                    fileName = name,
                    opId = event.opId,
                    createdAt = event.createdAt,
                    revision = event.revision,
                    chars = text.length,
                    generationKey = event.outboxGenerationKey(),
                )
            }
            if (loaded.isNotEmpty()) {
                synchronized(cache.lock) {
                    for ((name, meta) in loaded) {
                        if (name in nameSet && name !in cache.outbox) {
                            cache.outbox[name] = meta
                        }
                    }
                }
            }
        }
        val metas = synchronized(cache.lock) {
            names.mapNotNull { name -> cache.outbox[name] }
        }
        return SyncedOutbox(nameSet, metas)
    }

    private fun cacheOutboxPut(name: String, event: DeviceSyncEvent, chars: Int) {
        val meta = OutboxMeta(
            fileName = name,
            opId = event.opId,
            createdAt = event.createdAt,
            revision = event.revision,
            chars = chars,
            generationKey = event.outboxGenerationKey(),
        )
        val cache = cache
        synchronized(cache.lock) {
            cache.outbox[name] = meta
        }
    }

    private fun cacheOutboxRemove(name: String) {
        val cache = cache
        synchronized(cache.lock) {
            cache.outbox.remove(name)
        }
    }

    private fun List<OutboxMeta>.afterCursor(cursor: OutboxCursor?): List<OutboxMeta> =
        if (cursor == null) {
            this
        } else {
            filter {
                it.createdAt > cursor.createdAt ||
                    (it.createdAt == cursor.createdAt && it.opId > cursor.opId)
            }
        }

    private fun List<OutboxMeta>.nextBatchMeta(maxEvents: Int, maxChars: Int): List<OutboxMeta> {
        val batch = mutableListOf<OutboxMeta>()
        var chars = 0
        for (meta in this) {
            val size = meta.chars
            if (batch.isNotEmpty() && (batch.size >= maxEvents || chars + size > maxChars)) break
            batch += meta
            chars += size
        }
        return batch
    }

    private fun readOutboxEvents(metas: List<OutboxMeta>): List<DeviceSyncEvent> =
        metas.mapNotNull { meta ->
            runCatching {
                read(File(outbox, meta.fileName))?.toDeviceSyncEvent()
            }.getOrNull()
        }

    private suspend fun <T> withLock(block: () -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock { block() }
    }

    private fun read(file: File): String? = if (file.exists()) file.readText() else null

    private fun write(file: File, text: String) {
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(text)
        if (!temp.renameTo(file)) {
            file.writeText(text)
            temp.delete()
        }
    }

    internal companion object {
        private val rootCaches = ConcurrentHashMap<String, DeviceSyncCache>()

        fun invalidateCache(context: Context) {
            val root = File(context.applicationContext.filesDir, "device-sync")
            rootCaches.remove(cacheKey(root))
        }

        private fun cacheFor(root: File): DeviceSyncCache {
            val key = cacheKey(root)
            return rootCaches[key] ?: DeviceSyncCache().let { created ->
                rootCaches.putIfAbsent(key, created) ?: created
            }
        }

        private fun cacheKey(root: File): String =
            runCatching { root.canonicalPath }.getOrElse { root.absolutePath }
    }
}
