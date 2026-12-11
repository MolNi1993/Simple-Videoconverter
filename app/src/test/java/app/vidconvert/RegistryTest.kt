package app.vidconvert

import app.vidconvert.model.Codecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prüft, dass Codec- und Containerregistry in sich stimmig sind. */
class RegistryTest {

    @Test
    fun containerReferencesResolve() {
        for (c in Codecs.containers) {
            for (v in c.video) {
                assertTrue("Container ${c.id} verweist auf unbekannten Videocodec $v", Codecs.videoById(v) != null)
            }
            for (a in c.audio) {
                assertTrue("Container ${c.id} verweist auf unbekannten Audiocodec $a", Codecs.audioById(a) != null)
            }
        }
    }

    @Test
    fun idsAreUnique() {
        assertEquals(Codecs.video.size, Codecs.video.map { it.id }.distinct().size)
        assertEquals(Codecs.audio.size, Codecs.audio.map { it.id }.distinct().size)
        assertEquals(Codecs.containers.size, Codecs.containers.map { it.id }.distinct().size)
    }

    @Test
    fun everyExportableVideoCodecHasAContainer() {
        for (v in Codecs.video) {
            if (v.id == "copy") continue
            val exportable = v.swEncoder != null || v.mime != null
            val inContainer = Codecs.containers.any { v.id in it.video }
            if (exportable) {
                assertTrue("${v.id} ist exportierbar, aber in keinem Container erlaubt", inContainer)
            } else {
                assertFalse("${v.id} ist nur Import, darf aber in ${'$'}{Codecs.containersForVideo(v.id)} stehen", inContainer)
            }
        }
    }

    @Test
    fun everyExportableAudioCodecHasAContainer() {
        for (a in Codecs.audio) {
            if (a.id == "copy") continue
            val exportable = a.encoder != null || a.mime != null
            if (exportable) {
                assertTrue(
                    "${a.id} ist exportierbar, aber in keinem Container erlaubt",
                    Codecs.containers.any { a.id in it.audio }
                )
            }
        }
    }

    @Test
    fun audioOnlyContainersHaveNoVideo() {
        for (c in Codecs.containers.filter { it.audioOnly }) {
            assertTrue("${c.id} ist audio-only, listet aber Videocodecs", c.video.isEmpty())
        }
    }

    @Test
    fun everyContainerOffersAtLeastOneRealAudioCodec() {
        for (c in Codecs.containers) {
            assertTrue("${c.id} hat keinen echten Audiocodec", c.audio.any { it != "copy" })
        }
    }

    @Test
    fun requestedCodecsAreAllPresent() {
        val video = listOf("h264", "hevc", "av1", "apv", "vp9", "vp8", "mpeg4", "mpeg2", "vc1", "wmv")
        video.forEach { assertTrue("Videocodec $it fehlt", Codecs.videoById(it) != null) }
        val audio = listOf(
            "aac_lc", "aac_he", "opus", "mp3", "flac", "pcm_s16le", "vorbis", "ac3", "eac3", "alac", "wma"
        )
        audio.forEach { assertTrue("Audiocodec $it fehlt", Codecs.audioById(it) != null) }
        val containers = listOf(
            "mp4", "m4a", "mkv", "webm", "mov", "3gp", "avi", "ts", "m2ts", "ogg", "wav", "flac", "mp3", "aac", "asf"
        )
        containers.forEach { assertTrue("Container $it fehlt", Codecs.containerById(it) != null) }
    }
}
