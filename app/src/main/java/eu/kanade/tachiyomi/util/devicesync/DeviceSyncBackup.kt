package eu.kanade.tachiyomi.util.devicesync

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File

/**
 * Portable copy of the P2P sync baseline and pending outbox, stored inside an ExtYomi backup.
 * Pairing secrets (code/password/device config) are intentionally never exported: a restored
 * device still has to pair again, but its hashes/revisions/outbox let it resume from the backup
 * baseline instead of emitting the whole library as new changes.
 */
@Serializable
internal data class DeviceSyncBackupState(
    val version: Int = 1,
    val hashes: Map<String, String> = emptyMap(),
    val categoryVersions: Map<String, Map<String, Long>> = emptyMap(),
    val categoryStates: Map<String, DeviceSyncCategoryState> = emptyMap(),
    val settingHashes: Map<String, String> = emptyMap(),
    val repoMarkers: Map<String, DeviceSyncRepoMarker> = emptyMap(),
    val applied: Map<String, Long> = emptyMap(),
    val appliedRevisions: Map<String, Long> = emptyMap(),
    val appliedAuthors: Map<String, String> = emptyMap(),
    val revision: Long = 0L,
    val categoryStateInitialized: Boolean = false,
    val categoryStateV2Marker: Boolean = false,
    val categoryPrivacyMarker: Boolean = false,
    val outbox: List<DeviceSyncEvent> = emptyList(),
)

internal object DeviceSyncBackup {
    private const val ROOT_NAME = "device-sync"
    private const val OUTBOX_NAME = "outbox"
    private const val INBOX_NAME = "inbox"
    private val mutex = Mutex()

    suspend fun export(context: Context): String? = mutex.withLock {
        withContext(Dispatchers.IO) {
            exportLocked(context)
        }
    }

    private suspend fun exportLocked(context: Context): String? = withContext(Dispatchers.IO) {
        val root = File(context.applicationContext.filesDir, ROOT_NAME)
        if (!root.exists()) return@withContext null

        val hashes = readMap<String>(File(root, "hashes.json")).orEmpty()
        val categoryVersions = readMap<Map<String, Long>>(File(root, "categories.json")).orEmpty()
        val categoryStates = readMap<DeviceSyncCategoryState>(File(root, "category-state.json")).orEmpty()
        val settingHashes = readMap<String>(File(root, "setting-hashes.json")).orEmpty()
        val repoMarkers = readMap<DeviceSyncRepoMarker>(File(root, "repo-sync.json")).orEmpty()
        val applied = readMap<Long>(File(root, "applied.json")).orEmpty()
        val appliedRevisions = readMap<Long>(File(root, "applied-revisions.json")).orEmpty()
        val appliedAuthors = readMap<String>(File(root, "applied-authors.json")).orEmpty()
        val revision = File(root, "revision.json").takeIf { it.exists() }
            ?.readText()?.trim()?.toLongOrNull() ?: 0L
        val categoryStateInitialized = File(root, "category-state.json").exists()
        val categoryStateV2Marker = File(root, "category-state-v2.json").exists()
        val categoryPrivacyMarker = File(root, "category-privacy-v1.json").exists()
        val outbox = File(root, OUTBOX_NAME)
            .listFiles { file -> file.isFile && file.extension == "json" }
            .orEmpty()
            .mapNotNull { file ->
                runCatching { file.readText().toDeviceSyncEvent() }.getOrNull()
            }
            .filter { deviceSyncEventFile(it.opId) != null }
            .sortedWith(compareBy<DeviceSyncEvent> { it.createdAt }.thenBy { it.opId })

        val state = DeviceSyncBackupState(
            hashes = hashes,
            categoryVersions = categoryVersions,
            categoryStates = categoryStates,
            settingHashes = settingHashes,
            repoMarkers = repoMarkers,
            applied = applied,
            appliedRevisions = appliedRevisions,
            appliedAuthors = appliedAuthors,
            revision = revision,
            categoryStateInitialized = categoryStateInitialized,
            categoryStateV2Marker = categoryStateV2Marker,
            categoryPrivacyMarker = categoryPrivacyMarker,
            outbox = outbox,
        )
        if (
            state.hashes.isEmpty() &&
            state.categoryVersions.isEmpty() &&
            state.categoryStates.isEmpty() &&
            state.settingHashes.isEmpty() &&
            state.repoMarkers.isEmpty() &&
            state.applied.isEmpty() &&
            state.appliedRevisions.isEmpty() &&
            state.appliedAuthors.isEmpty() &&
            state.revision == 0L &&
            state.outbox.isEmpty()
        ) {
            return@withContext null
        }
        deviceSyncJson.encodeToString(state)
    }

    suspend fun restore(context: Context, encoded: String): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            restoreLocked(context, encoded)
        }
    }

    private suspend fun restoreLocked(context: Context, encoded: String): Boolean =
        withContext(Dispatchers.IO) {
            val state = runCatching {
                deviceSyncJson.decodeFromString<DeviceSyncBackupState>(encoded)
            }.getOrNull() ?: return@withContext false
            if (state.version != 1) return@withContext false

            val root = File(context.applicationContext.filesDir, ROOT_NAME)
            val outboxDir = File(root, OUTBOX_NAME)
            val inboxDir = File(root, INBOX_NAME)
            root.mkdirs()
            outboxDir.mkdirs()
            inboxDir.mkdirs()

            writeJson(File(root, "hashes.json"), state.hashes)
            writeJson(File(root, "categories.json"), state.categoryVersions)
            writeJson(File(root, "setting-hashes.json"), state.settingHashes)
            writeJson(File(root, "repo-sync.json"), state.repoMarkers)
            writeJson(File(root, "applied.json"), state.applied)
            writeJson(File(root, "applied-revisions.json"), state.appliedRevisions)
            writeJson(File(root, "applied-authors.json"), state.appliedAuthors)
            File(root, "revision.json").writeText(state.revision.toString())

            val categoryStateFile = File(root, "category-state.json")
            if (state.categoryStateInitialized || state.categoryStates.isNotEmpty()) {
                writeJson(categoryStateFile, state.categoryStates)
            } else {
                categoryStateFile.delete()
            }
            if (state.categoryStateV2Marker) {
                File(root, "category-state-v2.json").writeText("1")
            } else {
                File(root, "category-state-v2.json").delete()
            }
            if (state.categoryPrivacyMarker) {
                File(root, "category-privacy-v1.json").writeText("1")
            } else {
                File(root, "category-privacy-v1.json").delete()
            }

            // ACK/cursor state belongs to the old pairing/device ids. Clearing it makes restored
            // outbox events be offered to the next paired device without pretending they were acked.
            listOf(
                "acks.json",
                "pending-acks.json",
                "outbox-cursors.json",
                "delivery-cursors.json",
                "outbox-split-v2.json",
                "last-activity.txt",
            ).forEach { File(root, it).delete() }
            inboxDir.listFiles { file -> file.isFile && file.extension == "json" }
                .orEmpty()
                .forEach { it.delete() }
            outboxDir.listFiles { file -> file.isFile && file.extension == "json" }
                .orEmpty()
                .forEach { it.delete() }
            state.outbox.forEach { event ->
                val fileName = deviceSyncEventFile(event.opId) ?: return@forEach
                File(outboxDir, fileName).writeText(event.toJson())
            }
            DeviceSyncStore.invalidateCache(context)
            true
        }

    private inline fun <reified T> readMap(file: File): Map<String, T>? {
        if (!file.exists()) return null
        return runCatching {
            deviceSyncJson.decodeFromString<Map<String, T>>(file.readText())
        }.getOrNull()
    }

    private inline fun <reified T> writeJson(file: File, value: T) {
        file.writeText(deviceSyncJson.encodeToString(value))
    }
}
