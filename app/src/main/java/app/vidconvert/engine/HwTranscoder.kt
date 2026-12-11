package app.vidconvert.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import app.vidconvert.R
import app.vidconvert.core.Lang
import app.vidconvert.core.Logx
import app.vidconvert.core.MediaRef
import app.vidconvert.model.AspectMode
import app.vidconvert.model.Codecs
import app.vidconvert.model.ExportSpec
import app.vidconvert.model.FrameRateMode
import app.vidconvert.model.RateControl
import app.vidconvert.model.ScaleMode
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Reine MediaCodec-Pipeline: Hardware-Decoder → GPU → Hardware-Encoder → MediaMuxer.
 * Die Bilddaten bleiben im Grafikspeicher; das ist der schnellste und
 * stromsparendste Weg und der einzige, über den sich APV erzeugen lässt.
 */
class HwTranscoder(
    private val ctx: Context,
    private val input: MediaRef,
    private val audioSource: String?,
    private val outPath: String,
    private val spec: ExportSpec,
    private val info: MediaInfo,
    private val trimStartMs: Long,
    private val trimEndMs: Long
) {
    class Failure(msg: String, cause: Throwable? = null) : Exception(msg, cause)

    private fun s(id: Int, vararg args: Any): String = Lang.localized(ctx).getString(id, *args)

    private val muxerSupportedAudio = setOf(
        "audio/mp4a-latm", "audio/3gpp", "audio/amr-wb", "audio/opus", "audio/vorbis"
    )

    fun run(onProgress: (Float) -> Unit, cancelled: () -> Boolean): Boolean {
        val vDef = Codecs.videoById(spec.video.codecId)
            ?: throw Failure(s(R.string.hw_unknown_codec, spec.video.codecId))
        val mime = vDef.mime ?: throw Failure(s(R.string.hw_no_mediacodec_type, vDef.label))
        val encInfo = HwCaps.encoderFor(mime)
            ?: throw Failure(s(R.string.hw_no_encoder, vDef.label))

        val container = Codecs.containerById(spec.containerId)
        val muxFormat = when (container?.id) {
            "webm" -> MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            "3gp" -> MediaMuxer.OutputFormat.MUXER_OUTPUT_3GPP
            else -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
        }

        val src = info.video ?: throw Failure(s(R.string.hw_no_video_track))
        val (outW, outH) = targetSize(src.width, src.height)
        if (encInfo.maxWidth in 1 until outW || encInfo.maxHeight in 1 until outH) {
            throw Failure(s(R.string.hw_max_size, encInfo.name, "${encInfo.maxWidth}×${encInfo.maxHeight}"))
        }

        val fps = when (spec.video.fpsMode) {
            FrameRateMode.CFR -> spec.video.fps
            else -> src.fps.takeIf { it > 0.5 } ?: 30.0
        }
        val bitrate = when (spec.video.rateControl) {
            RateControl.AUTO -> CmdBuilder.autoBitrateKbps(spec, info)
            else -> if (spec.video.bitrateKbps > 0) spec.video.bitrateKbps else CmdBuilder.autoBitrateKbps(spec, info)
        } * 1000

        var extractor: MediaExtractor? = null
        var audioExtractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var bridge: GlBridge? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            extractor = openExtractor(input)
            val vTrack = findTrack(extractor, "video/") ?: throw Failure(s(R.string.hw_no_video_track))
            extractor.selectTrack(vTrack)
            val inFormat = extractor.getTrackFormat(vTrack)

            val encFormat = MediaFormat.createVideoFormat(mime, outW, outH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, max(1, fps.roundToInt()))
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, max(1, spec.video.keyframeSec.roundToInt()))
                val mode = when (spec.video.rateControl) {
                    RateControl.CBR -> MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR
                    else -> MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                }
                if (encInfo.bitrateModes.isNotEmpty()) setInteger(MediaFormat.KEY_BITRATE_MODE, mode)
            }
            Logx.i("HwTrans", "Encoder ${encInfo.name}: $mime ${outW}×$outH @ ${fps.roundToInt()} fps, ${bitrate / 1000} kbit/s")

            encoder = MediaCodec.createByCodecName(encInfo.name)
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val encSurface = encoder.createInputSurface()
            bridge = GlBridge(encSurface)
            encoder.start()

            decoder = MediaCodec.createDecoderByType(inFormat.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(inFormat, bridge.decoderSurface, null, 0)
            decoder.start()

            muxer = MediaMuxer(outPath, muxFormat)
            if (src.rotation != 0 && spec.video.rotateDeg == 0) {
                runCatching { muxer.setOrientationHint(src.rotation) }
            }

            // Audiospur vorbereiten (Kopie ohne Neukodierung)
            var audioTrackOut = -1
            var audioTrackIn = -1
            if (!spec.audio.removeAudio) {
                val aSrc = audioSource
                audioExtractor = if (aSrc != null) MediaExtractor().apply { setDataSource(aSrc) } else openExtractor(input)
                audioTrackIn = findTrack(audioExtractor, "audio/") ?: -1
                if (audioTrackIn >= 0) {
                    val af = audioExtractor.getTrackFormat(audioTrackIn)
                    val aMime = af.getString(MediaFormat.KEY_MIME) ?: ""
                    if (aMime.lowercase() !in muxerSupportedAudio) {
                        Logx.w("HwTrans", "Audioformat $aMime kann der Muxer nicht aufnehmen – Spur entfällt")
                        audioTrackIn = -1
                    }
                }
            }

            val startUs = trimStartMs * 1000
            val endUs = if (trimEndMs > 0) trimEndMs * 1000 else Long.MAX_VALUE
            if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val totalUs = (if (endUs == Long.MAX_VALUE) info.durationMs * 1000 else endUs) - startUs
            val (sx, sy) = scaleFactors(src.width, src.height, outW, outH)

            val bufInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decodeDone = false
            var encodeDone = false
            var videoTrackOut = -1
            var lastPtsUs = 0L

            while (!encodeDone) {
                if (cancelled()) return false

                // 1) Pakete in den Decoder
                if (!inputDone) {
                    val ii = decoder.dequeueInputBuffer(5_000)
                    if (ii >= 0) {
                        val buf = decoder.getInputBuffer(ii)!!
                        val n = extractor.readSampleData(buf, 0)
                        val pts = extractor.sampleTime
                        if (n < 0 || (endUs != Long.MAX_VALUE && pts > endUs)) {
                            decoder.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(ii, 0, n, pts, 0)
                            extractor.advance()
                        }
                    }
                }

                // 2) Decoder → GPU → Encoder-Oberfläche
                if (!decodeDone) {
                    val oi = decoder.dequeueOutputBuffer(bufInfo, 5_000)
                    if (oi >= 0) {
                        val eos = bufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        val ptsUs = bufInfo.presentationTimeUs
                        val render = bufInfo.size > 0 && ptsUs >= startUs && ptsUs <= endUs
                        decoder.releaseOutputBuffer(oi, render)
                        if (render) {
                            if (bridge.awaitFrame()) {
                                bridge.drawFrame(outW, outH, sx, sy, spec.video.rotateDeg)
                                bridge.setPresentationTime((ptsUs - startUs) * 1000)
                                bridge.swapBuffers()
                                lastPtsUs = ptsUs
                                if (totalUs > 0) onProgress(((ptsUs - startUs).toFloat() / totalUs).coerceIn(0f, 1f))
                            }
                        }
                        if (eos) { decodeDone = true; encoder.signalEndOfInputStream() }
                    }
                }

                // 3) Encoder leeren
                while (true) {
                    val oi = encoder.dequeueOutputBuffer(bufInfo, 0)
                    if (oi == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        videoTrackOut = muxer.addTrack(encoder.outputFormat)
                        if (audioTrackIn >= 0 && audioExtractor != null) {
                            audioTrackOut = muxer.addTrack(audioExtractor.getTrackFormat(audioTrackIn))
                        }
                        muxer.start(); muxerStarted = true
                        continue
                    }
                    if (oi < 0) break
                    val ob = encoder.getOutputBuffer(oi)
                    if (ob != null && bufInfo.size > 0 &&
                        bufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && muxerStarted
                    ) {
                        ob.position(bufInfo.offset); ob.limit(bufInfo.offset + bufInfo.size)
                        muxer.writeSampleData(videoTrackOut, ob, bufInfo)
                    }
                    encoder.releaseOutputBuffer(oi, false)
                    if (bufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { encodeDone = true; break }
                }
            }

            // 4) Audio kopieren
            if (muxerStarted && audioTrackOut >= 0 && audioTrackIn >= 0 && audioExtractor != null) {
                copyAudio(audioExtractor, audioTrackIn, muxer, audioTrackOut, startUs, endUs, cancelled)
            }

            onProgress(1f)
            Logx.i("HwTrans", "Hardware-Pipeline fertig, letzter Zeitstempel ${lastPtsUs / 1000} ms")
            return true
        } finally {
            runCatching { decoder?.stop() }; runCatching { decoder?.release() }
            runCatching { encoder?.stop() }; runCatching { encoder?.release() }
            runCatching { bridge?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor?.release() }
            runCatching { audioExtractor?.release() }
        }
    }

    private fun copyAudio(
        ex: MediaExtractor, trackIn: Int, muxer: MediaMuxer, trackOut: Int,
        startUs: Long, endUs: Long, cancelled: () -> Boolean
    ) {
        ex.selectTrack(trackIn)
        if (startUs > 0) ex.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val buf = ByteBuffer.allocate(512 * 1024)
        val bi = MediaCodec.BufferInfo()
        while (!cancelled()) {
            val n = ex.readSampleData(buf, 0)
            if (n < 0) break
            val pts = ex.sampleTime
            if (endUs != Long.MAX_VALUE && pts > endUs) break
            if (pts >= startUs) {
                bi.offset = 0
                bi.size = n
                bi.presentationTimeUs = pts - startUs
                bi.flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                    MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                runCatching { muxer.writeSampleData(trackOut, buf, bi) }
            }
            if (!ex.advance()) break
        }
    }

    private fun openExtractor(ref: MediaRef): MediaExtractor {
        val ex = MediaExtractor()
        when (ref) {
            is MediaRef.PathRef -> ex.setDataSource(ref.file.absolutePath)
            is MediaRef.SafRef -> {
                val p = ref.realPath(ctx)
                if (p != null) ex.setDataSource(p) else ex.setDataSource(ctx, ref.uri, null)
            }
        }
        return ex
    }

    private fun findTrack(ex: MediaExtractor, prefix: String): Int? {
        for (i in 0 until ex.trackCount) {
            val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (m.startsWith(prefix)) return i
        }
        return null
    }

    private fun targetSize(srcW: Int, srcH: Int): Pair<Int, Int> {
        if (spec.video.scaleMode == ScaleMode.ORIGINAL || spec.video.width <= 0 || spec.video.height <= 0)
            return even(srcW) to even(srcH)
        val tw = spec.video.width; val th = spec.video.height
        return when (spec.video.aspect) {
            AspectMode.STRETCH, AspectMode.LETTERBOX, AspectMode.CROP -> even(tw) to even(th)
            AspectMode.KEEP -> {
                val s = min(tw.toDouble() / srcW, th.toDouble() / srcH)
                even((srcW * s).roundToInt()) to even((srcH * s).roundToInt())
            }
        }
    }

    private fun scaleFactors(srcW: Int, srcH: Int, outW: Int, outH: Int): Pair<Float, Float> {
        if (spec.video.scaleMode == ScaleMode.ORIGINAL) return 1f to 1f
        return when (spec.video.aspect) {
            AspectMode.STRETCH, AspectMode.KEEP -> 1f to 1f
            AspectMode.LETTERBOX -> {
                val s = min(outW.toDouble() / srcW, outH.toDouble() / srcH)
                ((srcW * s / outW).toFloat()) to ((srcH * s / outH).toFloat())
            }
            AspectMode.CROP -> {
                val s = max(outW.toDouble() / srcW, outH.toDouble() / srcH)
                ((srcW * s / outW).toFloat()) to ((srcH * s / outH).toFloat())
            }
        }
    }

    private fun even(v: Int) = if (v % 2 == 0) v else v - 1
}
