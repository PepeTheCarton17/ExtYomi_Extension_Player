package eu.kanade.tachiyomi.ui.player.external

import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor

/** A share intent plus the temporary stream access opened while its grant is still valid. */
data class PendingExternalShare(
    val intent: Intent,
    val streamFileDescriptor: ParcelFileDescriptor? = null,
    val streamUri: Uri? = null,
    val displayName: String? = null,
    val mimeType: String? = null,
)

/**
 * Hands the original share intent to MainActivity without resolving media in the transparent
 * share activity. The app interface is shown first, so a slow resolver does not leave the user
 * staring at a black screen. The optional descriptor keeps a content:// video readable after the
 * share activity finishes and Android revokes its temporary URI grant.
 */
object ExternalShareRelay {

    private var pending: PendingExternalShare? = null

    @Synchronized
    fun set(
        intent: Intent,
        streamFileDescriptor: ParcelFileDescriptor? = null,
        streamUri: Uri? = null,
        displayName: String? = null,
        mimeType: String? = null,
    ) {
        pending?.streamFileDescriptor?.let { runCatching { it.close() } }
        pending = PendingExternalShare(
            intent = Intent(intent),
            streamFileDescriptor = streamFileDescriptor,
            streamUri = streamUri,
            displayName = displayName,
            mimeType = mimeType,
        )
    }

    @Synchronized
    fun consume(): PendingExternalShare? = pending.also { pending = null }
}
