package eu.kanade.tachiyomi.extension.api

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class ExtensionLanguageTest {

    @Test
    fun `language neutral packages fall back to all`() {
        extensionLanguage("com.pepethecarton17.extyomi.resolver") shouldBe "all"
        extensionLanguage("eu.kanade.tachiyomi.extension.all.mangadex") shouldBe "all"
        extensionLanguage("eu.kanade.tachiyomi.extension.en.mangadex") shouldBe "en"
        extensionLanguage("eu.kanade.tachiyomi.animeextension.es.animeav1") shouldBe "es"
        extensionLanguage("eu.kanade.tachiyomi.novelextension.all.novelcool") shouldBe "all"
    }
}
