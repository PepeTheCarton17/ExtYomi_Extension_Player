package eu.kanade.tachiyomi.ui.player.utils.subtitle

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets

class SubtitleFormatTest {

    @Test
    fun `detects srt ascii and utf16`() {
        val srt = "1\r\n00:00:01,000 --> 00:00:03,000\r\nHello world\r\n"
        assertEquals("srt", detectSubtitleExtension(srt.toByteArray()))
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + srt.toByteArray(StandardCharsets.UTF_16LE)
        assertEquals("srt", detectSubtitleExtension(utf16))
    }

    @Test
    fun `detects ass and vtt`() {
        val ass = """
            [Script Info]
            ScriptType: v4.00+

            [Events]
            Format: Layer, Start, End, Style, Text
            Dialogue: 0,0:00:01.00,0:00:02.00,Default,Hi there
        """.trimIndent()
        assertEquals("ass", detectSubtitleExtension(ass.toByteArray()))
        val vtt = "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nHi there\n"
        assertEquals("vtt", detectSubtitleExtension(vtt.toByteArray()))
    }
}
