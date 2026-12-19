package eu.kanade.tachiyomi.extension.anime.api

import android.content.Context
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionUpdateNotifier
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.extension.anime.model.AnimeLoadResult
import eu.kanade.tachiyomi.extension.anime.util.AnimeExtensionLoader
import eu.kanade.tachiyomi.extension.api.ExtensionIndexPbDto
import eu.kanade.tachiyomi.extension.api.decompressIfGzipped
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.decodeFromJsonResponse
import eu.kanade.tachiyomi.network.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import mihon.domain.extensionrepo.anime.interactor.GetAnimeExtensionRepo
import mihon.domain.extensionrepo.anime.interactor.UpdateAnimeExtensionRepo
import mihon.domain.extensionrepo.model.ExtensionRepo
import mihon.domain.extensionrepo.model.ExtensionRepoUrl
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.injectLazy
import java.time.Instant
import kotlin.time.Duration.Companion.days

internal class AnimeExtensionApi {

    private val networkService: NetworkHelper by injectLazy()
    private val preferenceStore: PreferenceStore by injectLazy()
    private val sourcePreferences: SourcePreferences by injectLazy()
    private val getExtensionRepo: GetAnimeExtensionRepo by injectLazy()
    private val updateExtensionRepo: UpdateAnimeExtensionRepo by injectLazy()
    private val animeExtensionManager: AnimeExtensionManager by injectLazy()
    private val json: Json by injectLazy()

    private val protoBuf = ProtoBuf {}

    private val lastExtCheck: Preference<Long> by lazy {
        preferenceStore.getLong("last_ext_check", 0)
    }

    suspend fun findExtensions(): List<AnimeExtension.Available> {
        return withIOContext {
            getExtensionRepo.getAll()
                .map { async { getExtensions(it) } }
                .awaitAll()
                .flatten()
        }
    }

    private suspend fun getExtensions(extRepo: ExtensionRepo): List<AnimeExtension.Available> {
        val repoBaseUrl = ExtensionRepoUrl.normalize(extRepo.baseUrl)
        if (repoBaseUrl.isBlank()) return emptyList()
        return getClassicExtensions(repoBaseUrl)
            .ifEmpty { getNewFormatExtensions(repoBaseUrl) }
            .ifEmpty { getProtoBufExtensions(repoBaseUrl) }
    }

    private suspend fun getClassicExtensions(repoBaseUrl: String): List<AnimeExtension.Available> {
        return try {
            // Bust the HTTP cache: a stale index keeps serving an old resolver version/APK.
            val response = networkService.client
                .newCall(GET("$repoBaseUrl/index.min.json?ts=${System.currentTimeMillis()}"))
                .awaitSuccess()

            val extensions = with(json) {
                response
                    .parseAs<List<AnimeExtensionJsonObject>>()
                    .toExtensions(repoBaseUrl)
            }
            if (extensions.isNotEmpty()) {
                // Remember the index the repo actually serves so its Copy button returns a real URL.
                sourcePreferences.rememberRepoSourceUrlIfAbsent(repoBaseUrl, "$repoBaseUrl/index.min.json")
            }
            extensions
        } catch (e: Throwable) {
            logcat(LogPriority.DEBUG) { "JSON index unavailable for $repoBaseUrl (${e.message})" }
            emptyList()
        }
    }

    private suspend fun getNewFormatExtensions(repoBaseUrl: String): List<AnimeExtension.Available> {
        return try {
            val response = networkService.client
                .newCall(GET("$repoBaseUrl/index.json?ts=${System.currentTimeMillis()}"))
                .awaitSuccess()

            val extensions = with(json) {
                // Explicit serializer lookup so R8 full mode keeps the nested store graph.
                decodeFromJsonResponse(AnimeExtensionStoreJsonObject.serializer(), response)
                    .extensionList
                    .extensions
                    .toExtensions(repoBaseUrl)
            }
            if (extensions.isNotEmpty()) {
                sourcePreferences.rememberRepoSourceUrlIfAbsent(repoBaseUrl, "$repoBaseUrl/index.json")
            }
            extensions
        } catch (e: Throwable) {
            logcat(LogPriority.DEBUG) { "New-format index unavailable for $repoBaseUrl (${e.message})" }
            emptyList()
        }
    }

    private suspend fun getProtoBufExtensions(repoBaseUrl: String): List<AnimeExtension.Available> {
        return try {
            val response = networkService.client
                .newCall(GET("$repoBaseUrl/index.pb?ts=${System.currentTimeMillis()}"))
                .awaitSuccess()
            val bytes = response.body!!.source().decompressIfGzipped().use { it.readByteArray() }
            val index = protoBuf.decodeFromByteArray(ExtensionIndexPbDto.serializer(), bytes)
            val parsed = index.extensionList?.extensions.orEmpty().mapNotNull { ext ->
                val libVersion = ext.extensionLib.toDoubleOrNull()
                    ?: ext.extensionLib.substringBeforeLast('.').toDoubleOrNull()
                    ?: return@mapNotNull null
                if (libVersion < AnimeExtensionLoader.LIB_VERSION_MIN ||
                    libVersion > AnimeExtensionLoader.LIB_VERSION_MAX
                ) {
                    return@mapNotNull null
                }
                val apkUrl = ext.resources?.apkUrl.orEmpty()
                if (apkUrl.isEmpty()) return@mapNotNull null

                AnimeExtension.Available(
                    name = ext.name.substringAfter("Aniyomi: "),
                    pkgName = ext.packageName,
                    versionName = ext.versionName,
                    versionCode = ext.versionCode,
                    libVersion = libVersion,
                    lang = ext.packageName.substringAfterLast("extension.").substringBefore('.'),
                    isNsfw = ext.contentWarning == ExtensionIndexPbDto.ContentWarning.NSFW ||
                        ext.contentWarning == ExtensionIndexPbDto.ContentWarning.MIXED,
                    isTorrent = false,
                    sources = (ext.sources + ext.animeSources).map { source ->
                        AnimeExtension.Available.AnimeSource(
                            id = source.id,
                            lang = source.language,
                            name = source.name,
                            baseUrl = source.homeUrl,
                        )
                    },
                    apkName = apkUrl.substringAfterLast('/'),
                    iconUrl = ext.resources?.iconUrl?.takeIf { it.isNotEmpty() }
                        ?: "$repoBaseUrl/icon/${ext.packageName}.png",
                    repoUrl = repoBaseUrl,
                    apkUrl = apkUrl,
                )
            }
            if (parsed.isNotEmpty()) {
                sourcePreferences.rememberRepoSourceUrlIfAbsent(repoBaseUrl, "$repoBaseUrl/index.pb")
            }
            parsed
        } catch (e: Throwable) {
            logcat(LogPriority.DEBUG) { "Protobuf index unavailable for $repoBaseUrl (${e.message})" }
            emptyList()
        }
    }

    suspend fun checkForUpdates(
        context: Context,
        fromAvailableExtensionList: Boolean = false,
    ): List<AnimeExtension.Installed>? {
        // Limit checks to once a day at most
        if (fromAvailableExtensionList &&
            Instant.now().toEpochMilli() < lastExtCheck.get() + 1.days.inWholeMilliseconds
        ) {
            return null
        }

        // Update extension repo details
        updateExtensionRepo.awaitAll()

        val extensions = if (fromAvailableExtensionList) {
            animeExtensionManager.availableExtensionsFlow.value
        } else {
            findExtensions().also { lastExtCheck.set(Instant.now().toEpochMilli()) }
        }

        val installedExtensions = AnimeExtensionLoader.loadExtensions(context)
            .filterIsInstance<AnimeLoadResult.Success>()
            .map { it.extension }

        val extensionsByPkg = extensions.groupBy { it.pkgName }.mapValues { (_, candidates) ->
            candidates.maxWithOrNull(
                compareBy<AnimeExtension.Available>({ it.versionCode }, { it.libVersion }, { it.versionName }),
            )!!
        }
        val extensionsWithUpdate = mutableListOf<AnimeExtension.Installed>()
        for (installedExt in installedExtensions) {
            val pkgName = installedExt.pkgName
            val availableExt = extensionsByPkg[pkgName] ?: continue

            val hasUpdate = availableExt.versionCode > installedExt.versionCode ||
                (
                    availableExt.versionCode == installedExt.versionCode &&
                        availableExt.libVersion > installedExt.libVersion
                    )
            if (hasUpdate) {
                extensionsWithUpdate.add(installedExt)
            }
        }

        sourcePreferences.animeExtensionUpdatesCount().set(extensionsWithUpdate.size)
        if (extensionsWithUpdate.isNotEmpty()) {
            ExtensionUpdateNotifier(context).promptUpdates(
                names = extensionsWithUpdate.map { it.name },
                anime = true,
            )
        } else if (sourcePreferences.mangaExtensionUpdatesCount().get() == 0) {
            // Nothing left to update: clear a notification left over from an earlier check.
            ExtensionUpdateNotifier(context).dismiss()
        }

        return extensionsWithUpdate
    }

    private fun List<AnimeExtensionJsonObject>.toExtensions(repoUrl: String): List<AnimeExtension.Available> {
        return this
            .filter {
                val libVersion = it.extractLibVersion()
                libVersion >= AnimeExtensionLoader.LIB_VERSION_MIN && libVersion <= AnimeExtensionLoader.LIB_VERSION_MAX
            }
            .map {
                AnimeExtension.Available(
                    name = it.name.substringAfter("Aniyomi: "),
                    pkgName = it.pkg,
                    versionName = it.version,
                    versionCode = it.code,
                    libVersion = it.extractLibVersion(),
                    lang = it.lang,
                    isNsfw = it.nsfw == 1,
                    isTorrent = it.torrent == 1,
                    sources = it.sources?.map(extensionAnimeSourceMapper).orEmpty(),
                    apkName = it.apk,
                    iconUrl = "$repoUrl/icon/${it.pkg}.png",
                    repoUrl = repoUrl,
                )
            }
    }

    @JvmName("toExtensionsNewFormat")
    private fun List<NewAnimeExtensionJsonObject>.toExtensions(
        repoUrl: String,
    ): List<AnimeExtension.Available> {
        return mapNotNull { ext ->
            val libVersion = ext.extensionLib.content.toDoubleOrNull()
                ?: ext.extensionLib.content.substringBeforeLast('.').toDoubleOrNull()
                ?: return@mapNotNull null
            if (libVersion < AnimeExtensionLoader.LIB_VERSION_MIN ||
                libVersion > AnimeExtensionLoader.LIB_VERSION_MAX
            ) {
                return@mapNotNull null
            }
            val apkUrl = ext.resources.apkUrl.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            AnimeExtension.Available(
                name = ext.name.substringAfter("Aniyomi: "),
                pkgName = ext.packageName,
                versionName = ext.versionName,
                versionCode = ext.versionCode.content.toLongOrNull() ?: 0L,
                libVersion = libVersion,
                lang = ext.packageName.substringAfterLast("extension.").substringBefore('.'),
                isNsfw = ext.contentWarning?.equals("CONTENT_WARNING_SAFE", ignoreCase = true) == false,
                isTorrent = false,
                sources = ext.sources?.map { source ->
                    AnimeExtension.Available.AnimeSource(
                        id = source.id.content.toLongOrNull() ?: 0L,
                        lang = source.language,
                        name = source.name,
                        baseUrl = source.homeUrl.orEmpty(),
                    )
                }.orEmpty(),
                apkName = apkUrl.substringAfterLast('/'),
                iconUrl = ext.resources.iconUrl?.takeIf { it.isNotBlank() }
                    ?: "$repoUrl/icon/${ext.packageName}.png",
                repoUrl = repoUrl,
                apkUrl = rewriteJsDelivrToRaw(apkUrl),
            )
        }
    }

    fun getApkUrl(extension: AnimeExtension.Available): String {
        val explicitUrl = extension.apkUrl ?: extension.apkName.takeIf {
            it.startsWith("http://") || it.startsWith("https://")
        }
        val url = explicitUrl ?: "${extension.repoUrl}/apk/${extension.apkName}"
        return rewriteJsDelivrToRaw(url)
    }

    /**
     * The system DownloadManager stalls on jsDelivr GitHub URLs (the `@branch` in the path), so
     * map `cdn.jsdelivr.net/gh/user/repo@branch/path` to its raw.githubusercontent.com equivalent.
     */
    private fun rewriteJsDelivrToRaw(url: String): String {
        val match = JSDELIVR_GH_REGEX.find(url) ?: return url
        val (user, repo, branch, path) = match.destructured
        return "https://raw.githubusercontent.com/$user/$repo/$branch/$path"
    }

    private fun AnimeExtensionJsonObject.extractLibVersion(): Double {
        return version.substringBeforeLast('.').toDoubleOrNull() ?: 0.0
    }

    private companion object {
        val JSDELIVR_GH_REGEX = Regex("""^https?://cdn\.jsdelivr\.net/gh/([^/]+)/([^@/]+)@([^/]+)/(.+)$""")
    }
}

@Serializable
private data class AnimeExtensionJsonObject(
    val name: String,
    val pkg: String,
    val apk: String,
    val lang: String,
    val code: Long,
    val version: String,
    val nsfw: Int,
    val torrent: Int = 0,
    val sources: List<AnimeExtensionSourceJsonObject>?,
)

@Serializable
private data class AnimeExtensionSourceJsonObject(
    val id: Long,
    val lang: String,
    val name: String,
    val baseUrl: String,
)

private val extensionAnimeSourceMapper: (AnimeExtensionSourceJsonObject) -> AnimeExtension.Available.AnimeSource = {
    AnimeExtension.Available.AnimeSource(
        id = it.id,
        lang = it.lang,
        name = it.name,
        baseUrl = it.baseUrl,
    )
}

// Mihon 0.20+ / tachiyomix 1.6 store index (index.json): same shape as the manga API's parser.
@Serializable
private data class AnimeExtensionStoreJsonObject(
    val extensionList: AnimeExtensionListJsonObject,
)

@Serializable
private data class AnimeExtensionListJsonObject(
    val extensions: List<NewAnimeExtensionJsonObject>,
)

@Serializable
private data class NewAnimeExtensionJsonObject(
    val name: String,
    val packageName: String,
    val resources: NewAnimeExtensionResourcesJsonObject,
    val extensionLib: JsonPrimitive,
    val versionCode: JsonPrimitive,
    val versionName: String,
    val contentWarning: String? = null,
    val sources: List<NewAnimeExtensionSourceJsonObject>? = null,
)

@Serializable
private data class NewAnimeExtensionResourcesJsonObject(
    val apkUrl: String,
    val iconUrl: String? = null,
)

@Serializable
private data class NewAnimeExtensionSourceJsonObject(
    val id: JsonPrimitive,
    val name: String,
    val language: String,
    val homeUrl: String? = null,
)
