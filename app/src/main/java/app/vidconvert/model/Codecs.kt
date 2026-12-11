package app.vidconvert.model

import androidx.annotation.StringRes
import app.vidconvert.R

/**
 * Registry der unterstützten Codecs und Container.
 * Geprüft gegen den tatsächlich eingebetteten FFmpeg-8.1-Build (full-gpl)
 * sowie gegen die MediaCodec-Encoder des Geräts.
 */

data class VideoCodecDef(
    val id: String,
    val label: String,
    /** FFmpeg-Software-Encoder, null = kein Encoder (nur Import) */
    val swEncoder: String?,
    /** FFmpeg-Encoder über Android MediaCodec (Hardware) */
    val hwEncoder: String? = null,
    /** MIME-Typ für die native MediaCodec-Pipeline */
    val mime: String? = null,
    /** Alternative Software-Encoder, erste Wahl zuerst */
    val altEncoders: List<String> = emptyList(),
    val supportsCrf: Boolean = false,
    val crfRange: IntRange = 0..51,
    val crfDefault: Int = 23,
    val defaultPixFmt: String = "yuv420p",
    val lossless: Boolean = false,
    @StringRes val noteRes: Int? = null,
    /** Übersetzbare Bezeichnung; ohne sie gilt [label]. */
    @StringRes val labelRes: Int? = null
) {
    val importOnly: Boolean get() = swEncoder == null && hwEncoder == null && mime == null
}

data class AudioCodecDef(
    val id: String,
    val label: String,
    val encoder: String?,
    /** MediaCodec-MIME, falls nur über MediaCodec erzeugbar (HE-AAC) */
    val mime: String? = null,
    val aacProfile: Int = 0,
    val supportsVbr: Boolean = false,
    val vbrRange: IntRange = 0..9,
    val defaultBitrate: Int = 192,
    val lossless: Boolean = false,
    val fixedBitrates: List<Int> = emptyList(),
    @StringRes val noteRes: Int? = null,
    @StringRes val labelRes: Int? = null
) {
    val importOnly: Boolean get() = encoder == null && mime == null
}

data class ContainerDef(
    val id: String,
    val label: String,
    val ext: String,
    val muxer: String,
    val video: Set<String>,
    val audio: Set<String>,
    val audioOnly: Boolean = false,
    @StringRes val noteRes: Int? = null
)

object Codecs {

    val video: List<VideoCodecDef> = listOf(
        VideoCodecDef(
            "h264", "H.264 / AVC", "libx264", "h264_mediacodec", "video/avc",
            altEncoders = listOf("libopenh264"), supportsCrf = true, crfRange = 0..51, crfDefault = 23,
            noteRes = R.string.note_h264
        ),
        VideoCodecDef(
            "hevc", "H.265 / HEVC", "libx265", "hevc_mediacodec", "video/hevc",
            altEncoders = listOf("libkvazaar"), supportsCrf = true, crfRange = 0..51, crfDefault = 28,
            noteRes = R.string.note_hevc
        ),
        VideoCodecDef(
            "av1", "AV1", "libaom-av1", "av1_mediacodec", "video/av01",
            supportsCrf = true, crfRange = 0..63, crfDefault = 30,
            noteRes = R.string.note_av1
        ),
        VideoCodecDef(
            "apv", "APV / Advanced Professional Video", null, null, "video/apv",
            defaultPixFmt = "yuv422p10le", lossless = false,
            noteRes = R.string.note_apv
        ),
        VideoCodecDef(
            "vp9", "VP9", "libvpx-vp9", "vp9_mediacodec", "video/x-vnd.on2.vp9",
            supportsCrf = true, crfRange = 0..63, crfDefault = 31
        ),
        VideoCodecDef(
            "vp8", "VP8", "libvpx", "vp8_mediacodec", "video/x-vnd.on2.vp8",
            supportsCrf = true, crfRange = 4..63, crfDefault = 10
        ),
        VideoCodecDef(
            "mpeg4", "MPEG-4 Part 2", "mpeg4", "mpeg4_mediacodec", "video/mp4v-es",
            altEncoders = listOf("libxvid")
        ),
        VideoCodecDef("mpeg2", "MPEG-2", "mpeg2video", null, null),
        VideoCodecDef(
            "vc1", "VC-1", null, null, null,
            noteRes = R.string.note_vc1
        ),
        VideoCodecDef(
            "wmv", "WMV (Windows Media Video)", "wmv2", null, null,
            altEncoders = listOf("msmpeg4v3", "wmv1"),
            noteRes = R.string.note_wmv
        ),
        VideoCodecDef("prores", "Apple ProRes", "prores_ks", null, null, defaultPixFmt = "yuv422p10le",
            noteRes = R.string.note_prores),
        VideoCodecDef("ffv1", "FFV1", "ffv1", null, null, lossless = true, labelRes = R.string.codec_ffv1),
        VideoCodecDef("copy", "Copy", "copy", null, null,
            noteRes = R.string.note_copy_video, labelRes = R.string.codec_copy_video)
    )

    val audio: List<AudioCodecDef> = listOf(
        AudioCodecDef("aac_lc", "AAC-LC", "aac", supportsVbr = true, vbrRange = 1..5, defaultBitrate = 192),
        AudioCodecDef(
            "aac_he", "HE-AAC (AAC+)", null, mime = "audio/mp4a-latm", aacProfile = 5, defaultBitrate = 64,
            noteRes = R.string.note_aac_he
        ),
        AudioCodecDef(
            "aac_he_v2", "HE-AACv2 (AAC+ SBR/PS)", null, mime = "audio/mp4a-latm", aacProfile = 29, defaultBitrate = 48,
            noteRes = R.string.note_aac_he_v2
        ),
        AudioCodecDef("opus", "Opus", "libopus", supportsVbr = true, vbrRange = 0..10, defaultBitrate = 128),
        AudioCodecDef("mp3", "MP3", "libmp3lame", supportsVbr = true, vbrRange = 0..9, defaultBitrate = 256),
        AudioCodecDef("flac", "FLAC", "flac", lossless = true, supportsVbr = true, vbrRange = 0..12),
        AudioCodecDef("pcm_s16le", "PCM 16-bit", "pcm_s16le", lossless = true),
        AudioCodecDef("pcm_s24le", "PCM 24-bit", "pcm_s24le", lossless = true),
        AudioCodecDef("pcm_f32le", "PCM 32-bit float", "pcm_f32le", lossless = true),
        AudioCodecDef("vorbis", "Vorbis", "libvorbis", supportsVbr = true, vbrRange = 0..10, defaultBitrate = 192),
        AudioCodecDef("ac3", "AC-3 (Dolby Digital)", "ac3", defaultBitrate = 448,
            fixedBitrates = listOf(192, 256, 320, 384, 448, 512, 640)),
        AudioCodecDef("eac3", "E-AC-3 (Dolby Digital Plus)", "eac3", defaultBitrate = 384),
        AudioCodecDef("alac", "ALAC (Apple Lossless)", "alac", lossless = true),
        AudioCodecDef("wma", "WMA", "wmav2", defaultBitrate = 192,
            noteRes = R.string.note_wma),
        AudioCodecDef("copy", "Copy", "copy", labelRes = R.string.codec_copy_audio)
    )

    private val ALL_A = setOf(
        "aac_lc", "aac_he", "aac_he_v2", "opus", "mp3", "flac", "pcm_s16le", "pcm_s24le",
        "pcm_f32le", "vorbis", "ac3", "eac3", "alac", "wma", "copy"
    )

    val containers: List<ContainerDef> = listOf(
        ContainerDef(
            "mp4", "MP4", "mp4", "mp4",
            video = setOf("h264", "hevc", "av1", "apv", "mpeg4", "vp9", "copy"),
            audio = setOf("aac_lc", "aac_he", "aac_he_v2", "mp3", "opus", "ac3", "eac3", "alac", "flac", "copy")
        ),
        ContainerDef(
            "m4a", "M4A", "m4a", "ipod", video = emptySet(),
            audio = setOf("aac_lc", "aac_he", "aac_he_v2", "alac", "mp3", "copy"), audioOnly = true
        ),
        ContainerDef(
            "mkv", "MKV / Matroska", "mkv", "matroska",
            video = setOf("h264", "hevc", "av1", "vp9", "vp8", "mpeg4", "mpeg2", "wmv", "prores", "ffv1", "copy"),
            audio = ALL_A, noteRes = R.string.note_mkv
        ),
        ContainerDef(
            "webm", "WebM", "webm", "webm",
            video = setOf("vp9", "vp8", "av1", "copy"),
            audio = setOf("opus", "vorbis", "copy")
        ),
        ContainerDef(
            "mov", "MOV (QuickTime)", "mov", "mov",
            video = setOf("h264", "hevc", "av1", "mpeg4", "prores", "copy"),
            audio = setOf("aac_lc", "aac_he", "aac_he_v2", "alac", "pcm_s16le", "pcm_s24le", "mp3", "copy")
        ),
        ContainerDef(
            "3gp", "3GP", "3gp", "3gp",
            video = setOf("h264", "mpeg4", "copy"),
            audio = setOf("aac_lc", "aac_he", "copy")
        ),
        ContainerDef(
            "avi", "AVI", "avi", "avi",
            video = setOf("mpeg4", "mpeg2", "h264", "wmv", "ffv1", "copy"),
            audio = setOf("mp3", "ac3", "pcm_s16le", "pcm_s24le", "wma", "copy")
        ),
        ContainerDef(
            "ts", "MPEG-TS", "ts", "mpegts",
            video = setOf("h264", "hevc", "mpeg2", "mpeg4", "copy"),
            audio = setOf("aac_lc", "aac_he", "mp3", "ac3", "eac3", "opus", "copy")
        ),
        ContainerDef(
            "m2ts", "M2TS", "m2ts", "mpegts",
            video = setOf("h264", "hevc", "mpeg2", "copy"),
            audio = setOf("aac_lc", "ac3", "eac3", "pcm_s16le", "copy")
        ),
        ContainerDef(
            "ogg", "OGG", "ogg", "ogg", video = emptySet(),
            audio = setOf("vorbis", "opus", "flac", "copy"), audioOnly = true
        ),
        ContainerDef("wav", "WAV", "wav", "wav", video = emptySet(),
            audio = setOf("pcm_s16le", "pcm_s24le", "pcm_f32le", "copy"), audioOnly = true),
        ContainerDef("flac", "FLAC", "flac", "flac", video = emptySet(),
            audio = setOf("flac", "copy"), audioOnly = true),
        ContainerDef("mp3", "MP3", "mp3", "mp3", video = emptySet(),
            audio = setOf("mp3", "copy"), audioOnly = true),
        ContainerDef("aac", "AAC / ADTS", "aac", "adts", video = emptySet(),
            audio = setOf("aac_lc", "aac_he", "aac_he_v2", "copy"), audioOnly = true),
        ContainerDef("asf", "ASF / WMV", "wmv", "asf",
            video = setOf("wmv", "mpeg4", "copy"),
            audio = setOf("wma", "mp3", "copy"))
    )

    fun videoById(id: String): VideoCodecDef? = video.firstOrNull { it.id == id }
    fun audioById(id: String): AudioCodecDef? = audio.firstOrNull { it.id == id }
    fun containerById(id: String): ContainerDef? = containers.firstOrNull { it.id == id }

    fun videoFor(containerId: String): List<VideoCodecDef> {
        val c = containerById(containerId) ?: return emptyList()
        return video.filter { it.id in c.video }
    }

    fun audioFor(containerId: String): List<AudioCodecDef> {
        val c = containerById(containerId) ?: return emptyList()
        return audio.filter { it.id in c.audio }
    }

    /** Container, die den angegebenen Videocodec aufnehmen können. */
    fun containersForVideo(codecId: String): List<ContainerDef> =
        containers.filter { codecId in it.video }

    val resolutionPresets: List<Triple<String, Int, Int>> = listOf(
        Triple("8K UHD – 7680 × 4320", 7680, 4320),
        Triple("4K UHD – 3840 × 2160", 3840, 2160),
        Triple("4K DCI – 4096 × 2160", 4096, 2160),
        Triple("1440p QHD – 2560 × 1440", 2560, 1440),
        Triple("1080p Full HD – 1920 × 1080", 1920, 1080),
        Triple("720p HD – 1280 × 720", 1280, 720),
        Triple("480p SD – 854 × 480", 854, 480),
        Triple("360p – 640 × 360", 640, 360),
        Triple("240p – 426 × 240", 426, 240)
    )

    val videoExtensions = setOf(
        "mp4", "m4v", "mkv", "webm", "mov", "avi", "3gp", "3g2", "ts", "m2ts", "mts", "mpg", "mpeg",
        "m2v", "vob", "wmv", "asf", "flv", "f4v", "ogv", "rm", "rmvb", "divx", "mxf", "apv"
    )
    val audioExtensions = setOf(
        "mp3", "m4a", "aac", "flac", "wav", "ogg", "oga", "opus", "wma", "alac", "ac3", "eac3",
        "aiff", "aif", "amr", "ape", "mka", "mp2", "dts", "caf"
    )
    val allExtensions = videoExtensions + audioExtensions
}
