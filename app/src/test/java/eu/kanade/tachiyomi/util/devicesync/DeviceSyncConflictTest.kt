package eu.kanade.tachiyomi.util.devicesync

import android.content.Context
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.domain.category.anime.repository.AnimeCategoryRepository
import tachiyomi.domain.category.manga.repository.MangaCategoryRepository
import tachiyomi.domain.category.novel.repository.NovelCategoryRepository
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.items.episode.repository.EpisodeRepository
import tachiyomi.domain.library.service.LibraryPreferences
import java.io.File

class DeviceSyncConflictTest {

    @TempDir
    lateinit var filesDir: File

    private fun context(): Context {
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns filesDir
        return context
    }

    private fun applier(
        store: DeviceSyncStore,
        animeRepository: AnimeRepository = mockk(relaxed = true),
        episodeRepository: EpisodeRepository = mockk(relaxed = true),
    ): DeviceSyncSnapshotApplier = DeviceSyncSnapshotApplier(
        store = store,
        animeRepository = animeRepository,
        mangaRepository = mockk(relaxed = true),
        episodeRepository = episodeRepository,
        chapterRepository = mockk(relaxed = true),
        animeHistoryRepository = mockk(relaxed = true),
        mangaHistoryRepository = mockk(relaxed = true),
        animeCategoryRepository = mockk<AnimeCategoryRepository>(relaxed = true),
        mangaCategoryRepository = mockk<MangaCategoryRepository>(relaxed = true),
        novelCategoryRepository = mockk<NovelCategoryRepository>(relaxed = true),
        libraryPreferences = mockk<LibraryPreferences>(relaxed = true),
        animeRepoRepository = mockk(relaxed = true),
        mangaRepoRepository = mockk(relaxed = true),
        sourcePreferences = mockk(relaxed = true),
        repoService = mockk(relaxed = true),
    )

    @Test
    fun `generation ordering breaks ties deterministically`() {
        assertTrue(
            compareDeviceSyncGenerations(6, 10, "a", 5, 999, "z") > 0,
        )
        assertTrue(
            compareDeviceSyncGenerations(5, 200, "a", 5, 100, "z") > 0,
        )
        assertTrue(
            compareDeviceSyncGenerations(5, 100, "wsa", 5, 100, "phone") > 0,
        )
        assertEquals(
            0,
            compareDeviceSyncGenerations(5, 100, "phone", 5, 100, "phone"),
        )
    }

    @Test
    fun `a stale remote event cannot overwrite a newer local change`() = runTest {
        val store = DeviceSyncStore(context())
        val key = deviceEntryKey("anime", 1L, "/show")
        store.saveApplied(mapOf(key to 200L))
        store.saveAppliedRevisions(mapOf(key to 5L))
        store.saveAppliedAuthors(mapOf(key to "phone"))

        val anime = Anime.create().copy(id = 1L, source = 1L, url = "/show", title = "Show", favorite = true)
        val animeRepository = mockk<AnimeRepository>(relaxed = true)
        val episodeRepository = mockk<EpisodeRepository>(relaxed = true)
        coEvery { animeRepository.getAnimeByUrlAndSourceId("/show", 1L) } returns anime
        coEvery { episodeRepository.getEpisodeByAnimeId(1L) } returns emptyList()
        val applier = applier(store, animeRepository, episodeRepository)

        val stale = DeviceSyncEntry(
            key = key,
            kind = "anime",
            sourceId = 1L,
            url = "/show",
            title = "Old remote state",
            favorite = true,
            updatedAt = 100L,
            revision = 5L,
            author = "wsa",
        )
        applier.apply(stale)

        coVerify(exactly = 0) { animeRepository.updateAnime(any()) }
        coVerify(exactly = 0) { animeRepository.setAnimeCategories(any(), any()) }
        coVerify(exactly = 0) { episodeRepository.updateAllEpisodes(any()) }
        assertEquals(200L, store.loadApplied()[key])
        assertEquals(5L, store.loadAppliedRevisions()[key])
        assertEquals("phone", store.loadAppliedAuthors()[key])

        val newer = stale.copy(
            title = "New phone state",
            updatedAt = 300L,
            author = "wsa",
        )
        applier.apply(newer)

        coVerify(exactly = 1) { animeRepository.updateAnime(any()) }
        coVerify(exactly = 1) { episodeRepository.updateAllEpisodes(any()) }
        assertEquals(300L, store.loadApplied()[key])
        assertEquals(5L, store.loadAppliedRevisions()[key])
        assertEquals("wsa", store.loadAppliedAuthors()[key])
    }
}
