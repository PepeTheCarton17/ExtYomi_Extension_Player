@file:OptIn(ExperimentalSerializationApi::class)

package mihon.domain.extensionrepo.service

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import mihon.domain.extensionrepo.model.ExtensionRepo

/**
 * New Mihon extension store metadata (`index.json`). The large extension list is ignored when
 * only repository details are needed.
 */
@Serializable
internal data class ExtensionStoreMetaDto(
    val name: String = "",
    val badgeLabel: String? = null,
    val signingKey: String = "",
    val contact: Contact? = null,
) {
    @Serializable
    data class Contact(
        val website: String = "",
        val discord: String? = null,
    )

    fun toExtensionRepo(baseUrl: String): ExtensionRepo? {
        val repoName = name.takeIf { it.isNotBlank() } ?: return null
        val fingerprint = signingKey.takeIf { it.isNotBlank() } ?: return null
        return ExtensionRepo(
            baseUrl = baseUrl,
            name = repoName,
            shortName = badgeLabel?.takeIf { it.isNotBlank() },
            website = contact?.website.orEmpty(),
            signingKeyFingerprint = fingerprint,
            contactDiscord = contact?.discord?.takeIf { it.isNotBlank() },
        )
    }
}

/** Same metadata carried by a Mihon extension store `index.pb`. */
@Serializable
internal data class ExtensionStoreMetaProtoDto(
    @ProtoNumber(1) val name: String = "",
    @ProtoNumber(2) val badgeLabel: String = "",
    @ProtoNumber(3) val signingKey: String = "",
    @ProtoNumber(4) val contact: Contact? = null,
) {
    @Serializable
    data class Contact(
        @ProtoNumber(1) val website: String = "",
        @ProtoNumber(2) val discord: String? = null,
    )

    fun toExtensionRepo(baseUrl: String): ExtensionRepo? {
        val repoName = name.takeIf { it.isNotBlank() } ?: return null
        val fingerprint = signingKey.takeIf { it.isNotBlank() } ?: return null
        return ExtensionRepo(
            baseUrl = baseUrl,
            name = repoName,
            shortName = badgeLabel.takeIf { it.isNotBlank() },
            website = contact?.website.orEmpty(),
            signingKeyFingerprint = fingerprint,
            contactDiscord = contact?.discord?.takeIf { it.isNotBlank() },
        )
    }
}
