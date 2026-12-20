package eu.kanade.tachiyomi.util.devicesync

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DeviceSyncBackupTest {

    @TempDir
    lateinit var filesDir: File

    private fun context(root: File = filesDir): Context {
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns root
        return context
    }

    private fun event(opId: String, createdAt: Long) = DeviceSyncEvent(
        opId = opId,
        author = "old-device",
        seq = createdAt,
        createdAt = createdAt,
        revision = 7L,
        entry = DeviceSyncEntry(
            key = "anime:1:/show-$opId",
            kind = "anime",
            sourceId = 1L,
            url = "/show-$opId",
            title = "Show $opId",
            favorite = true,
            updatedAt = createdAt,
            revision = 7L,
        ),
    )

    @Test
    fun `export and restore keep baseline and pending outbox without pairing secrets`() = runTest {
        val source = context()
        val store = DeviceSyncStore(source)
        store.saveConfig(
            DeviceSyncConfig(
                deviceId = "old-device",
                code = "12345678",
                password = "ABCDEFGHJK",
                hosting = true,
            ),
        )
        store.saveRevision(7L)
        store.saveHashes(mapOf("anime:1:/show" to "abc"))
        store.saveSettingHashes(mapOf("setting:library_sorting_mode" to "def"))
        store.enqueueAll(listOf(event("op-1", 1L), event("op-2", 2L)))

        val encoded = DeviceSyncBackup.export(source)
        assertNotNull(encoded)
        assertFalse(encoded!!.contains("ABCDEFGHJK"), "the pairing password must never enter a backup")

        val freshRoot = File(filesDir, "fresh-device").apply { mkdirs() }
        val fresh = context(freshRoot)
        assertTrue(DeviceSyncBackup.restore(fresh, encoded))

        val restored = DeviceSyncStore(fresh)
        assertEquals(mapOf("anime:1:/show" to "abc"), restored.loadHashes())
        assertEquals(mapOf("setting:library_sorting_mode" to "def"), restored.loadSettingHashes())
        assertEquals(7L, restored.loadRevision())
        assertEquals(
            listOf("op-1", "op-2"),
            restored.outboxBatchForPeer("peer", 10, 100_000).map { it.opId },
        )
        assertTrue(restored.loadConfig().password.isBlank())
        assertTrue(restored.loadConfig().code.isBlank())
    }

    @Test
    fun `restore skips unsafe opIds and rejects invalid backup versions`() = runTest {
        val root = File(filesDir, "unsafe").apply { mkdirs() }
        val context = context(root)
        val state = DeviceSyncBackupState(
            outbox = listOf(event("../escape", 1L), event("a/b", 2L), event("op-ok", 3L)),
        )
        val encoded = deviceSyncJson.encodeToString(state)

        assertTrue(DeviceSyncBackup.restore(context, encoded))

        val store = DeviceSyncStore(context)
        assertEquals(
            listOf("op-ok"),
            store.outboxBatchForPeer("peer", 10, 100_000).map { it.opId },
        )
        assertFalse(File(root, "device-sync/config.json").exists())
        assertFalse(File(root, "config.json").exists())
        assertFalse(DeviceSyncBackup.restore(context, deviceSyncJson.encodeToString(state.copy(version = 2))))
    }
}
