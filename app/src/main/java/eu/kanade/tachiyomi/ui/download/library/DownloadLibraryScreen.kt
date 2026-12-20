package eu.kanade.tachiyomi.ui.download.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.download.library.DownloadLibraryScreenContent
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.download.DownloadsTab
import eu.kanade.tachiyomi.ui.download.library.model.DownloadMediaKind

class DownloadLibraryScreen(
    private val initialKind: DownloadMediaKind = DownloadMediaKind.ANIME,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { DownloadLibraryScreenModel() }
        val state by screenModel.state.collectAsState()
        val refreshing by screenModel.refreshing.collectAsState()
        val queueCount by screenModel.queueCount.collectAsState()
        var kind by rememberSaveable { mutableStateOf(initialKind) }

        DownloadLibraryScreenContent(
            state = state,
            kind = kind,
            refreshing = refreshing,
            queueCount = queueCount,
            onSelectKind = { kind = it },
            onRefresh = screenModel::refresh,
            onDeleteTitles = screenModel::deleteTitles,
            onOpenTitle = { mediaKind, id -> navigator.push(DownloadTitleScreen(mediaKind, id)) },
            onOpenQueue = { navigator.push(DownloadsTab) },
            onNavigateUp = { navigator.pop() },
        )
    }
}
