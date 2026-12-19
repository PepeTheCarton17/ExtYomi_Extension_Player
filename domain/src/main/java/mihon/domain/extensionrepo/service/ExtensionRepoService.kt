package mihon.domain.extensionrepo.service

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.parseAs
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import mihon.domain.extensionrepo.model.ExtensionRepo
import mihon.domain.extensionrepo.model.ExtensionRepoUrl
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import java.util.zip.GZIPInputStream

class ExtensionRepoService(
    networkHelper: NetworkHelper,
    private val json: Json,
) {
    val client = networkHelper.client
    private val protoBuf = ProtoBuf {}

    suspend fun fetchRepoDetails(
        repo: String,
    ): ExtensionRepo? {
        val baseUrl = ExtensionRepoUrl.normalize(repo)
        if (baseUrl.isBlank()) return null
        return withIOContext {
            val failures = mutableListOf<Pair<String, Exception>>()

            suspend fun attempt(name: String, block: suspend () -> ExtensionRepo?): ExtensionRepo? {
                return try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures += name to e
                    null
                }
            }

            // Legacy Mihon/Tachiyomi repositories publish metadata in repo.json. Newer stores
            // (Keiyoushi and friends) only publish a store index as index.pb or index.json.
            val legacy = attempt("repo.json") { fetchLegacyRepoDetails(baseUrl) }
            if (legacy != null) return@withIOContext legacy
            val protobuf = attempt("index.pb") { fetchProtobufStoreDetails(baseUrl) }
            if (protobuf != null) return@withIOContext protobuf
            val json = attempt("index.json") { fetchJsonStoreDetails(baseUrl) }
            if (json != null) return@withIOContext json

            val lastFailure = failures.lastOrNull()
            logcat(LogPriority.ERROR, lastFailure?.second) {
                val tried = lastFailure?.first?.let { " (last tried $it)" }.orEmpty()
                "Failed to fetch repo details for $baseUrl$tried"
            }
            null
        }
    }

    private suspend fun fetchLegacyRepoDetails(baseUrl: String): ExtensionRepo? {
        return with(json) {
            client.newCall(GET("$baseUrl/repo.json"))
                .awaitSuccess()
                .parseAs<ExtensionRepoMetaDto>()
                .toExtensionRepo(baseUrl = baseUrl)
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun fetchProtobufStoreDetails(baseUrl: String): ExtensionRepo? {
        val bytes = client.newCall(GET("$baseUrl/index.pb"))
            .awaitSuccess()
            .use { response ->
                val raw = response.body.source().use { it.readByteArray() }
                if (raw.size >= 2 && raw[0] == 0x1F.toByte() && raw[1] == 0x8B.toByte()) {
                    GZIPInputStream(raw.inputStream()).use { it.readBytes() }
                } else {
                    raw
                }
            }
        return protoBuf.decodeFromByteArray(ExtensionStoreMetaProtoDto.serializer(), bytes)
            .toExtensionRepo(baseUrl)
    }

    private suspend fun fetchJsonStoreDetails(baseUrl: String): ExtensionRepo? {
        return with(json) {
            client.newCall(GET("$baseUrl/index.json"))
                .awaitSuccess()
                .parseAs<ExtensionStoreMetaDto>()
                .toExtensionRepo(baseUrl)
        }
    }
}
