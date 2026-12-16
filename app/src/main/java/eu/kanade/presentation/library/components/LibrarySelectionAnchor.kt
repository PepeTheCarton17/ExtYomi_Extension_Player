package eu.kanade.presentation.library.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * Tracks the last selected library entry and the window bounds of its grid/list item, so the
 * compact extra-actions box can be placed next to or below that entry.
 */
@Stable
class LibrarySelectionAnchorState {
    var anchorId by mutableStateOf<Long?>(null)
        private set

    var bounds by mutableStateOf<Rect?>(null)
        private set

    fun anchor(id: Long) {
        if (anchorId != id) {
            anchorId = id
            bounds = null
        }
    }

    fun clear() {
        anchorId = null
        bounds = null
    }

    fun onItemBoundsChanged(id: Long, bounds: Rect?) {
        if (anchorId == id) {
            this.bounds = bounds
        }
    }
}

@Composable
fun Modifier.librarySelectionAnchor(
    state: LibrarySelectionAnchorState?,
    itemId: Long,
): Modifier {
    if (state == null || state.anchorId != itemId) return this
    val currentState by rememberUpdatedState(state)
    DisposableEffect(itemId) {
        onDispose {
            currentState.onItemBoundsChanged(itemId, null)
        }
    }
    return onGloballyPositioned { coordinates ->
        currentState.onItemBoundsChanged(itemId, coordinates.boundsInWindow())
    }
}
