package app.vidconvert

import app.vidconvert.engine.CmdBuilder
import app.vidconvert.engine.MediaInfo
import app.vidconvert.engine.StreamInfo
import app.vidconvert.model.AspectMode
import app.vidconvert.model.AudioSpec
import app.vidconvert.model.Codecs
import app.vidconvert.model.ExportSpec
import app.vidconvert.model.FrameRateMode
import app.vidconvert.model.RateControl
import app.vidconvert.model.ScaleMode
import app.vidconvert.model.VideoSpec
import app.vidconvert.model.WorkMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CmdBuilderTest {

    private fun info(
        w: Int = 3840, h: Int = 2160, fps: Double = 59.94,
        vcodec: String = "hevc", acodec: String = "aac", durMs: Long = 120_000
    ) = MediaInfo(
        ok = true, format = "mov,mp4", durationMs = durMs, sizeBytes = 900_000_000, bitrateKbps = 60_000,
        streams = listOf(
            StreamInfo(0, "video", vcodec, "Main", w, h, fps, fps, "yuv420p", 58_000, 0, 0, 0, durMs),
            StreamInfo(1, "audio", acodec, "LC", 0, 0, 0.0, 0.0, "", 192, 48000, 2, 0, durMs)
        )
    )

    private fun pairsAreWellFormed(args: List<String>) {
        assertTrue("leeres Argument enthalten", args.none { it.isBlank() })
        // Jede Option, die einen Wert erwartet, darf nicht das letzte Element sein
        assertTrue("Argumentliste endet mit einer Option", !args.last().startsWith("-"))
    }

    @Test
    fun everyContainerCodecCombinationBuilds() {
        var combos = 0
        for (c in Codecs.containers) {
            val videos = if (c.audioOnly) listOf<String?>(null) else c.video.toList()
            for (v in videos) {
                for (a in c.audio) {
                    val spec = ExportSpec(
                        containerId = c.id,
                        video = VideoSpec(
                            removeVideo = v == null,
                            copyVideo = v == "copy",
                            codecId = v ?: "h264"
                        ),
                        audio = AudioSpec(copyAudio = a == "copy", codecId = a)
                    )
                    val plan = CmdBuilder.build(
                        inputs = listOf("/in.mp4"), info = info(), spec = spec,
                        mode = WorkMode.SOFTWARE, output = "/out." + c.ext
                    )
                    combos++
                    assertEquals("Ausgabe fehlt bei ${c.id}/$v/$a", "/out." + c.ext, plan.args.last())
                    assertTrue("Muxer fehlt bei ${c.id}", plan.args.contains("-f") && plan.args.contains(c.muxer))
                    pairsAreWellFormed(plan.args)
                }
            }
        }
        assertTrue("zu wenige Kombinationen geprüft: $combos", combos > 100)
    }

    @Test
    fun trimAddsSeekAndDuration() {
        val plan = CmdBuilder.build(
            listOf("/in.mp4"), info(), ExportSpec(), WorkMode.SOFTWARE,
            trimStartMs = 5500, trimDurationMs = 12250, output = "/out.mp4"
        )
        val i = plan.args.indexOf("-ss")
        assertTrue("-ss fehlt", i >= 0)
        assertEquals("5.500", plan.args[i + 1])
        assertTrue("-ss muss vor -i stehen", i < plan.args.indexOf("-i"))
        val t = plan.args.indexOf("-t")
        assertEquals("12.250", plan.args[t + 1])
    }

    @Test
    fun cfrSetsFrameRate() {
        val spec = ExportSpec(video = VideoSpec(fpsMode = FrameRateMode.CFR, fps = 29.97))
        val a = CmdBuilder.build(listOf("/in.mp4"), info(), spec, WorkMode.SOFTWARE, output = "/o.mp4").args
        assertEquals("cfr", a[a.indexOf("-fps_mode") + 1])
        assertEquals("29.970000", a[a.indexOf("-r") + 1])
    }

    @Test
    fun sourceModeKeepsVariableFrameRate() {
        val a = CmdBuilder.build(listOf("/in.mp4"), info(), ExportSpec(), WorkMode.SOFTWARE, output = "/o.mp4").args
        assertEquals("passthrough", a[a.indexOf("-fps_mode") + 1])
    }

    @Test
    fun letterboxProducesScaleAndPad() {
        val spec = ExportSpec(
            video = VideoSpec(scaleMode = ScaleMode.PRESET, width = 1920, height = 1080, aspect = AspectMode.LETTERBOX)
        )
        val a = CmdBuilder.build(listOf("/in.mp4"), info(), spec, WorkMode.SOFTWARE, output = "/o.mp4").args
        val vf = a[a.indexOf("-vf") + 1]
        assertTrue(vf, vf.contains("scale=1920:1080:force_original_aspect_ratio=decrease"))
        assertTrue(vf, vf.contains("pad=1920:1080"))
    }

    @Test
    fun cropProducesScaleAndCrop() {
        val spec = ExportSpec(
            video = VideoSpec(scaleMode = ScaleMode.CUSTOM, width = 1080, height = 1080, aspect = AspectMode.CROP)
        )
        val vf = CmdBuilder.build(listOf("/in.mp4"), info(), spec, WorkMode.SOFTWARE, output = "/o.mp4")
            .args.let { it[it.indexOf("-vf") + 1] }
        assertTrue(vf, vf.contains("force_original_aspect_ratio=increase"))
        assertTrue(vf, vf.contains("crop=1080:1080"))
    }

    @Test
    fun cbrSetsMinMaxAndBufsize() {
        val spec = ExportSpec(
            video = VideoSpec(rateControl = RateControl.CBR, bitrateKbps = 9000)
        )
        val a = CmdBuilder.build(listOf("/in.mp4"), info(), spec, WorkMode.SOFTWARE, output = "/o.mp4").args
        assertEquals("9000k", a[a.indexOf("-b:v") + 1])
        assertEquals("9000k", a[a.indexOf("-minrate") + 1])
        assertEquals("9000k", a[a.indexOf("-maxrate") + 1])
        assertEquals("18000k", a[a.indexOf("-bufsize") + 1])
    }

    @Test
    fun qualityModeUsesCrfForX26x() {
        val spec = ExportSpec(video = VideoSpec(codecId = "hevc", rateControl = RateControl.VBR_QUALITY, quality = 24))
        val a = CmdBuilder.build(listOf("/in.mp4"), info(), spec, WorkMode.SOFTWARE, output = "/o.mp4").args
        assertEquals("libx265", a[a.indexOf("-c:v") + 1])
        assertEquals("24", a[a.indexOf("-crf") + 1])
    }

    @Test
    fun softwareModeNeverPicksMediacodec() {
        for (v in Codecs.video.filter { it.swEncoder != null && it.id != "copy" }) {
            val spec = ExportSpec(
                containerId = Codecs.containersForVideo(v.id).first().id,
                video = VideoSpec(codecId = v.id)
            )
            val a = CmdBuilder.build(listOf("/in.mp4"), info(), spec, WorkMode.SOFTWARE, output = "/o.x").args
            val enc = a[a.indexOf("-c:v") + 1]
            assertTrue("$enc ist ein Hardware-Encoder trotz CPU-Modus", !enc.endsWith("_mediacodec"))
        }
    }

    @Test
    fun audioOnlyContainerDropsVideo() {
        val spec = ExportSpec(containerId = "mp3", audio = AudioSpec(codecId = "mp3"))
        val a = CmdBuilder.build(listOf("/in.mp4"), info(), spec, WorkMode.SOFTWARE, output = "/o.mp3").args
        assertTrue("-vn fehlt", a.contains("-vn"))
        assertEquals("libmp3lame", a[a.indexOf("-c:a") + 1])
    }

    @Test
    fun externalAudioIsMappedFromSecondInput() {
        val spec = ExportSpec(audio = AudioSpec(codecId = "aac_he"))
        val a = CmdBuilder.build(
            listOf("/in.mp4"), info(), spec, WorkMode.SOFTWARE, extAudio = "/he.m4a", output = "/o.mp4"
        ).args
        assertTrue(a.contains("/he.m4a"))
        assertTrue("Audio muss aus dem zweiten Input kommen", a.contains("1:a:0?"))
        assertEquals("copy", a[a.indexOf("-c:a") + 1])
    }

    @Test
    fun autoBitrateScalesWithResolution() {
        val hd = CmdBuilder.autoBitrateKbps(ExportSpec(), info(1920, 1080, 30.0))
        val uhd = CmdBuilder.autoBitrateKbps(ExportSpec(), info(3840, 2160, 30.0))
        assertTrue("4K muss mehr Bitrate bekommen als HD ($uhd vs $hd)", uhd > hd * 3)
        val hevc = CmdBuilder.autoBitrateKbps(
            ExportSpec(video = VideoSpec(codecId = "hevc")), info(1920, 1080, 30.0)
        )
        assertTrue("HEVC muss sparsamer sein als H.264", hevc < hd)
    }

    @Test
    fun customArgumentsAreTokenized() {
        assertEquals(listOf("-x", "a b", "-y"), CmdBuilder.tokenize("""-x "a b" -y"""))
        assertEquals(listOf("-tune", "film"), CmdBuilder.tokenize("  -tune   film  "))
    }

    @Test
    fun copyVideoSkipsEncoderOptions() {
        val spec = ExportSpec(video = VideoSpec(copyVideo = true, codecId = "copy"))
        val a = CmdBuilder.build(listOf("/in.mp4"), info(), spec, WorkMode.SOFTWARE, output = "/o.mp4").args
        assertEquals("copy", a[a.indexOf("-c:v") + 1])
        assertTrue("Filter dürfen beim Kopieren nicht gesetzt sein", !a.contains("-vf"))
        assertTrue("CRF darf beim Kopieren nicht gesetzt sein", !a.contains("-crf"))
    }
}
