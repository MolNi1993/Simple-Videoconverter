package app.vidconvert.model

import androidx.annotation.StringRes
import app.vidconvert.R

/** Arbeitsmodus: bestimmt, ob Hardware- (MediaCodec) oder CPU-Encoder verwendet werden. */
enum class WorkMode(@StringRes val labelRes: Int, @StringRes val descRes: Int) {
    AUTO(R.string.mode_auto, R.string.mode_auto_desc),
    HARDWARE(R.string.mode_hardware, R.string.mode_hardware_desc),
    SOFTWARE(R.string.mode_software, R.string.mode_software_desc)
}

enum class SpeedProfile(@StringRes val labelRes: Int) {
    FASTEST(R.string.speed_fastest),
    BALANCED(R.string.speed_balanced),
    QUALITY(R.string.speed_quality);

    /** x264/x265 preset */
    val x26xPreset: String
        get() = when (this) {
            FASTEST -> "ultrafast"; BALANCED -> "medium"; QUALITY -> "slow"
        }

    /** libaom / libvpx cpu-used (0 = langsam/gut, 8 = schnell) */
    val cpuUsed: Int
        get() = when (this) { FASTEST -> 8; BALANCED -> 5; QUALITY -> 2 }
}

enum class RateControl(@StringRes val labelRes: Int) {
    AUTO(R.string.rc_auto),
    VBR_QUALITY(R.string.rc_vbr_quality),
    VBR_BITRATE(R.string.rc_vbr_bitrate),
    CBR(R.string.rc_cbr)
}

enum class FrameRateMode(@StringRes val labelRes: Int) {
    SOURCE(R.string.fps_source),
    CFR(R.string.fps_cfr),
    VFR(R.string.fps_vfr)
}

enum class ScaleMode(@StringRes val labelRes: Int) {
    ORIGINAL(R.string.scale_original),
    PRESET(R.string.scale_preset),
    CUSTOM(R.string.scale_custom)
}

enum class AspectMode(@StringRes val labelRes: Int) {
    KEEP(R.string.aspect_keep),
    STRETCH(R.string.aspect_stretch),
    LETTERBOX(R.string.aspect_letterbox),
    CROP(R.string.aspect_crop)
}

data class VideoSpec(
    val removeVideo: Boolean = false,
    val copyVideo: Boolean = false,
    val codecId: String = "h264",
    val scaleMode: ScaleMode = ScaleMode.ORIGINAL,
    val width: Int = 1920,
    val height: Int = 1080,
    val aspect: AspectMode = AspectMode.KEEP,
    val fpsMode: FrameRateMode = FrameRateMode.SOURCE,
    val fps: Double = 30.0,
    val rateControl: RateControl = RateControl.AUTO,
    val bitrateKbps: Int = 8000,
    val quality: Int = 23,
    val maxrateKbps: Int = 0,
    val keyframeSec: Double = 2.0,
    val pixFmt: String = "",
    val rotateDeg: Int = 0
)

data class AudioSpec(
    val removeAudio: Boolean = false,
    val copyAudio: Boolean = false,
    val codecId: String = "aac_lc",
    val bitrateKbps: Int = 192,
    val useVbr: Boolean = false,
    val vbrQuality: Int = 4,
    val sampleRate: Int = 0,
    val channels: Int = 0,
    val volumeDb: Double = 0.0
)

data class ExportSpec(
    val containerId: String = "mp4",
    val video: VideoSpec = VideoSpec(),
    val audio: AudioSpec = AudioSpec(),
    val mode: WorkMode = WorkMode.AUTO,
    val speed: SpeedProfile = SpeedProfile.BALANCED,
    val copySubtitles: Boolean = true,
    val copyMetadata: Boolean = true,
    val fastStart: Boolean = true,
    val threads: Int = 0,
    val customArgs: String = ""
)

/** Schnitt-Operationen. Zeiten in Millisekunden. */
sealed interface EditOp {
    data class Trim(val startMs: Long, val endMs: Long) : EditOp
    data class RemoveRanges(val ranges: List<Pair<Long, Long>>) : EditOp
    data class SplitAt(val pointsMs: List<Long>) : EditOp
    data class SplitEvery(val chunkMs: Long) : EditOp
}

enum class JobKind(@StringRes val labelRes: Int) {
    CONVERT(R.string.kind_convert),
    TRIM(R.string.kind_trim),
    CUT(R.string.kind_cut),
    SPLIT(R.string.kind_split),
    JOIN(R.string.kind_join)
}

enum class JobStatus { QUEUED, RUNNING, DONE, FAILED, CANCELLED, SKIPPED }
