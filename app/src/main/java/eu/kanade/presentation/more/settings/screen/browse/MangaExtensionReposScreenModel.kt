package eu.kanade.presentation.more.settings.screen.browse

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import mihon.domain.extensionrepo.manga.interactor.CreateMangaExtensionRepo
import mihon.domain.extensionrepo.manga.interactor.DeleteMangaExtensionRepo
import mihon.domain.extensionrepo.manga.interactor.GetMangaExtensionRepo
import mihon.domain.extensionrepo.manga.interactor.ReplaceMangaExtensionRepo
import mihon.domain.extensionrepo.manga.interactor.UpdateMangaExtensionRepo
import mihon.domain.extensionrepo.model.ExtensionRepo
import mihon.domain.extensionrepo.model.ExtensionRepoUrl
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MangaExtensionReposScreenModel(
    private val getExtensionRepo: GetMangaExtensionRepo = Injekt.get(),
    private val createExtensionRepo: CreateMangaExtensionRepo = Injekt.get(),
    private val deleteExtensionRepo: DeleteMangaExtensionRepo = Injekt.get(),
    private val replaceExtensionRepo: ReplaceMangaExtensionRepo = Injekt.get(),
    private val updateExtensionRepo: UpdateMangaExtensionRepo = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val extensionManager: MangaExtensionManager = Injekt.get(),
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
                CreateMangaExtensionRepo.Result.InvalidUrl -> _events.send(RepoEvent.InvalidUrl)
                CreateMangaExtensionRepo.Result.FetchFailed -> _events.send(RepoEvent.FetchFailed)
                CreateMangaExtensionRepo.Result.RepoAlreadyExists -> _events.send(RepoEvent.RepoAlreadyExists)
                is CreateMangaExtensionRepo.Result.DuplicateFingerprint -> {
                    pendingSourceUrl = baseUrl.trim()
                    showDialog(RepoDialog.Conflict(result.oldRepo, result.newRepo))
                }
                CreateMangaExtensionRepo.Result.Success -> {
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

sealed class RepoEvent {
    sealed class LocalizedMessage(val stringRes: StringResource) : RepoEvent()
    data object InvalidUrl : LocalizedMessage(MR.strings.invalid_repo_name)
    data object FetchFailed : LocalizedMessage(MR.strings.error_repo_fetch_failed)
    data object RepoAlreadyExists : LocalizedMessage(MR.strings.error_repo_exists)
    data object IncompatibleFormat : LocalizedMessage(AYMR.strings.error_repo_incompatible_format)
    data object Checking : LocalizedMessage(AYMR.strings.novel_repo_checking)
    data object Added : LocalizedMessage(AYMR.strings.novel_repo_added)
    data object HttpsRequired : LocalizedMessage(AYMR.strings.novel_repo_https_required)
    data object UnknownNovelFormat : LocalizedMessage(AYMR.strings.novel_repo_unknown)
    data object NovelRepoDetectFailed : LocalizedMessage(AYMR.strings.novel_repo_detect_failed)
}

sealed class RepoDialog {
    data object Create : RepoDialog()
    data class Delete(val repo: String) : RepoDialog()
    data class Conflict(val oldRepo: ExtensionRepo, val newRepo: ExtensionRepo) : RepoDialog()
    data class Confirm(val url: String) : RepoDialog()
}

sealed class RepoScreenState {

    @Immutable
    data object Loading : RepoScreenState()

    @Immutable
    data class Success(
        val repos: ImmutableSet<ExtensionRepo>,
        val oldRepos: ImmutableSet<String>? = null,
        val dialog: RepoDialog? = null,
        val hiddenRepos: ImmutableSet<String> = persistentSetOf(),
    ) : RepoScreenState() {

        val isEmpty: Boolean
            get() = repos.isEmpty()
    }
}
