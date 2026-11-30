package org.iosclone.keyboard

import org.iosclone.keyboard.dictation.DictationCommandProcessor
import org.iosclone.keyboard.dictation.VoskStream
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.vosk.Model
import java.io.File
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Real speech recognition: Vosk's reference recording (16 kHz mono) streamed through
 * [VoskStream] with the same small English model the app downloads.
 * The model (~40 MB) is fetched once into build/; without network the test is skipped.
 */
class VoskRecognitionTest {

    private fun model(): File? {
        val dir = File("build/vosk-test-model")
        if (File(dir, "am").exists()) return dir
        return try {
            val tmp = File("build/vosk-test-model.part").apply { deleteRecursively(); mkdirs() }
            val conn = URL("https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip").openConnection()
            conn.connectTimeout = 20_000; conn.readTimeout = 60_000
            ZipInputStream(conn.getInputStream().buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val out = File(tmp, e.name.substringAfter('/'))
                    if (e.isDirectory) out.mkdirs() else { out.parentFile.mkdirs(); out.outputStream().use { zip.copyTo(it) } }
                }
            }
            tmp.renameTo(dir)
            if (File(dir, "am").exists()) dir else null
        } catch (e: Exception) {
            null
        }
    }

    @Test fun transcribesRealSpeech() {
        val dir = model()
        assumeTrue("Vosk model unavailable (offline)", dir != null)
        val wav = javaClass.classLoader!!.getResourceAsStream("audio/vosk_test.wav")!!.readBytes()
        val pcm = wav.copyOfRange(44, wav.size) // 16 kHz, 16-bit mono after the WAV header
        val partials = ArrayList<String>()
        val finals = ArrayList<String>()
        Model(dir!!.absolutePath).use { model ->
            VoskStream(model).use { stream ->
                var i = 0
                while (i < pcm.size) {
                    val n = minOf(4096, pcm.size - i)
                    when (val e = stream.feed(pcm.copyOfRange(i, i + n), n)) {
                        is VoskStream.Event.Partial -> partials += e.text
                        is VoskStream.Event.Final -> finals += e.text
                        null -> Unit
                    }
                    i += n
                }
                stream.finish().takeIf { it.isNotBlank() }?.let { finals += it }
            }
        }
        val text = finals.joinToString(" ")
        assertTrue("partial results stream while speaking", partials.isNotEmpty())
        // The small model may mishear a word or two; most of the digits must come through.
        val expected = "one zero zero zero one nine oh two one oh zero one eight zero three".split(" ")
        val got = text.split(" ")
        val matched = expected.indices.count { got.getOrNull(it) == expected[it] }
        assertTrue("recognised: $text", matched >= expected.size * 0.65)

        // …and through the iOS command processor into what lands in the text field.
        val typed = DictationCommandProcessor().process(text, "")
        assertTrue(typed.text.startsWith("One zero zero zero one"))
    }
}
