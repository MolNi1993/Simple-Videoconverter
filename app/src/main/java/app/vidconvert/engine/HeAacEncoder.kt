package app.vidconvert.engine

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import app.vidconvert.core.Logx
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * HE-AAC / HE-AACv2 gibt es in FFmpeg nur mit dem unfreien libfdk_aac.
 * Deshalb kodiert diese Klasse PCM über den AAC-Encoder des Geräts
 * und schreibt das Ergebnis als M4A, das anschließend ohne Neukodierung
 * in den Zielcontainer gemuxt wird.
 */
object HeAacEncoder {

    private data class Wav(val offset: Long, val length: Long, val sampleRate: Int, val channels: Int, val bits: Int)

    fun encodeWavToM4a(
        wav: File,
        out: File,
        aacProfile: Int,
        bitrateKbps: Int,
        onProgress: (Float) -> Unit,
        cancelled: () -> Boolean
    ): Boolean {
        val hdr = readWavHeader(wav) ?: run { Logx.e("HeAac", "WAV-Kopf nicht lesbar: ${wav.name}"); return false }
        var profile = aacProfile
        if (profile == MediaCodecInfo.CodecProfileLevel.AACObjectHE_PS && hdr.channels != 2) {
            Logx.w("HeAac", "HE-AACv2 verlangt Stereo – weiche auf HE-AAC aus (${hdr.channels} Kanäle)")
            profile = MediaCodecInfo.CodecProfileLevel.AACObjectHE
        }

        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, hdr.sampleRate, hdr.channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, profile)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var raf: RandomAccessFile? = null
        var muxerStarted = false
        var track = -1
        try {
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            raf = RandomAccessFile(wav, "r")
            raf.seek(hdr.offset)

            val bytesPerFrame = hdr.channels * hdr.bits / 8
            val total = hdr.length
            var read = 0L
            var framesDone = 0L
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()
            val chunk = ByteArray(16 * 1024 / bytesPerFrame * bytesPerFrame)

            while (!outputDone) {
                if (cancelled()) return false
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf: ByteBuffer = codec.getInputBuffer(ii) ?: ByteBuffer.allocate(0)
                        buf.clear()
                        val want = minOf(chunk.size.toLong(), total - read, buf.capacity().toLong()).toInt()
                        val n = if (want <= 0) -1 else raf.read(chunk, 0, want)
                        if (n <= 0) {
                            codec.queueInputBuffer(ii, 0, 0, ptsUs(framesDone, hdr.sampleRate), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.put(chunk, 0, n)
                            codec.queueInputBuffer(ii, 0, n, ptsUs(framesDone, hdr.sampleRate), 0)
                            read += n
                            framesDone += n / bytesPerFrame
                            if (total > 0) onProgress((read.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            track = muxer.addTrack(codec.outputFormat)
                            muxer.start(); muxerStarted = true
                        }
                    }
                    oi >= 0 -> {
                        val ob = codec.getOutputBuffer(oi)
                        if (ob != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            if (!muxerStarted) {
                                track = muxer.addTrack(codec.outputFormat); muxer.start(); muxerStarted = true
                            }
                            ob.position(info.offset); ob.limit(info.offset + info.size)
                            muxer.writeSampleData(track, ob, info)
                        }
                        codec.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            onProgress(1f)
            return muxerStarted
        } catch (t: Throwable) {
            Logx.e("HeAac", "HE-AAC-Kodierung fehlgeschlagen", t)
            return false
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { raf?.close() }
        }
    }

    private fun ptsUs(frames: Long, rate: Int) = frames * 1_000_000L / rate

    private fun readWavHeader(f: File): Wav? = runCatching {
        RandomAccessFile(f, "r").use { r ->
            val riff = ByteArray(12); r.readFully(riff)
            if (String(riff, 0, 4) != "RIFF" || String(riff, 8, 4) != "WAVE") return null
            var sampleRate = 0; var channels = 0; var bits = 16
            while (r.filePointer < r.length() - 8) {
                val idb = ByteArray(4); r.readFully(idb)
                val id = String(idb)
                val size = readLe32(r)
                val next = r.filePointer + size + (size and 1L)
                when (id) {
                    "fmt " -> {
                        readLe16(r)                    // audio format
                        channels = readLe16(r)
                        sampleRate = readLe32(r).toInt()
                        readLe32(r); readLe16(r)       // byte rate, block align
                        bits = readLe16(r)
                    }
                    "data" -> return Wav(r.filePointer, size, sampleRate, channels, bits)
                }
                r.seek(next)
            }
            null
        }
    }.getOrNull()

    private fun readLe32(r: RandomAccessFile): Long {
        val b = ByteArray(4); r.readFully(b)
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
    }

    private fun readLe16(r: RandomAccessFile): Int {
        val b = ByteArray(2); r.readFully(b)
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
    }
}
