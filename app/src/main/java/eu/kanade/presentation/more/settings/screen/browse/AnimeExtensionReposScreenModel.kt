package eu.kanade.presentation.more.settings.screen.browse

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import mihon.domain.extensionrepo.anime.interactor.CreateAnimeExtensionRepo
import mihon.domain.extensionrepo.anime.interactor.DeleteAnimeExtensionRepo
import mihon.domain.extensionrepo.anime.interactor.GetAnimeExtensionRepo
import mihon.domain.extensionrepo.anime.interactor.ReplaceAnimeExtensionRepo
import mihon.domain.extensionrepo.anime.interactor.UpdateAnimeExtensionRepo
import mihon.domain.extensionrepo.model.ExtensionRepo
import mihon.domain.extensionrepo.model.ExtensionRepoUrl
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.core.common.util.lang.launchIO
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class AnimeExtensionReposScreenModel(
    private val getExtensionRepo: GetAnimeExtensionRepo = Injekt.get(),
    private val createExtensionRepo: CreateAnimeExtensionRepo = Injekt.get(),
    private val deleteExtensionRepo: DeleteAnimeExtensionRepo = Injekt.get(),
    private val replaceExtensionRepo: ReplaceAnimeExtensionRepo = Injekt.get(),
    private val updateExtensionRepo: UpdateAnimeExtensionRepo = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val extensionManager: AnimeExtensionManager = Injekt.get(),
) : StateScreenModel<RepoScreenState>(RepoScreenState.Loading) {

    private val _events: Channel<RepoEvent> = Channel(Int.MAX_VALUE)
    val events = _events.receiveAsFlow()
    private var pendingSourceUrl: String? = null

    init {
        screenModelScope.launchIO {
            combine(
                getExtensionRepo.subscribeAll(),
                sourcePreferences.hiddenExtensionRepos().changes(),
            ) { repos, hidden ->
                repos to hidden
            }
                .collectLatest { (repos, hidden) ->
                    mutableState.update { state ->
                        val dialog = (state as? RepoScreenState.Success)?.dialog
                        RepoScreenState.Success(
                            repos = repos.toImmutableSet(),
                            dialog = dialog,
                            hiddenRepos = hidden.toImmutableSet(),
                        )
                    }
                }
        }
    }

    /**
     * Creates and adds a new repo to the database.
     *
     * @param baseUrl The baseUrl of the repo to create.
     */
    fun createRepo(baseUrl: String) {
        screenModelScope.launchIO {
            when (val result = createExtensionRepo.await(baseUrl)) {
                CreateAnimeExtensionRepo.Result.InvalidUrl -> _events.send(RepoEvent.InvalidUrl)
                CreateAnimeExtensionRepo.Result.FetchFailed -> _events.send(RepoEvent.FetchFailed)
                CreateAnimeExtensionRepo.Result.RepoAlreadyExists -> _events.send(RepoEvent.RepoAlreadyExists)
                is CreateAnimeExtensionRepo.Result.DuplicateFingerprint -> {
                    pendingSourceUrl = baseUrl.trim()
                    showDialog(RepoDialog.Conflict(result.oldRepo, result.newRepo))
                }
                CreateAnimeExtensionRepo.Result.Success -> {
                    pendingSourceUrl = null
                    sourcePreferences.rememberRepoSourceUrl(repoBaseUrl(baseUrl), baseUrl.trim())
                    runCatching { extensionManager.findAvailableExtensions() }
                }
                else -> {}
            }
        }
    }

    fun sourceUrlFor(baseUrl: String): String? = sourcePreferences.repoSourceUrl(baseUrl)

    /**
     * Inserts a repo to the database, replace a matching repo with the same signing key fingerprint if found.
     *
     * @param newRepo The repo to insert
     */
    fun replaceRepo(newRepo: ExtensionRepo) {
        val sourceUrl = pendingSourceUrl
        pendingSourceUrl = null
        screenModelScope.launchIO {
            replaceExtensionRepo.await(newRepo)
            if (sourceUrl != null) {
                sourcePreferences.rememberRepoSourceUrl(repoBaseUrl(newRepo.baseUrl), sourceUrl)
            }
            runCatching { extensionManager.findAvailableExtensions() }
        }
    }

    /**
     * Refreshes information for each repository.
     */
    fun refreshRepos() {
        val status = state.value

        if (status is RepoScreenState.Success) {
            screenModelScope.launchIO {
                updateExtensionRepo.awaitAll()
            }
        }
    }

    /**
     * Deletes the given repo from the database
     */
    fun deleteRepo(baseUrl: String) {
        screenModelScope.launchIO {
            deleteExtensionRepo.await(baseUrl)
            sourcePreferences.forgetRepoSourceUrl(baseUrl)
            sourcePreferences.hiddenExtensionRepos().getAndSet { it - ExtensionRepoUrl.normalize(baseUrl) - baseUrl }
        }
    }

    fun enableRepo(baseUrl: String) {
        val key = ExtensionRepoUrl.normalize(baseUrl)
        sourcePreferences.hiddenExtensionRepos().getAndSet { hidden -> hidden - key - baseUrl }
    }

    fun disableRepo(baseUrl: String) {
        val key = ExtensionRepoUrl.normalize(baseUrl)
        sourcePreferences.hiddenExtensionRepos().getAndSet { hidden -> hidden + key + baseUrl }
    }

    fun showDialog(dialog: RepoDialog) {
        mutableState.update {
            when (it) {
                RepoScreenState.Loading -> it
                is RepoScreenState.Success -> it.copy(dialog = dialog)
            }
        }
    }

    fun dismissDialog() {
        pendingSourceUrl = null
        mutableState.update {
            when (it) {
                RepoScreenState.Loading -> it
                is RepoScreenState.Success -> it.copy(dialog = null)
            }
        }
    }
}
