package app.vidconvert.engine

import android.content.Context
import com.antonkarpenko.ffmpegkit.FFprobeKit
import app.vidconvert.core.Logx
import app.vidconvert.core.MediaRef
import org.json.JSONObject

data class StreamInfo(
    val index: Int,
    val type: String,
    val codec: String,
    val profile: String,
    val width: Int,
    val height: Int,
    val fps: Double,
    val avgFps: Double,
    val pixFmt: String,
    val bitrateKbps: Int,
    val sampleRate: Int,
    val channels: Int,
    val rotation: Int,
    val durationMs: Long
)

data class MediaInfo(
    val ok: Boolean,
    val format: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val bitrateKbps: Int,
    val streams: List<StreamInfo>,
    val error: String? = null
) {
    val video: StreamInfo? get() = streams.firstOrNull { it.type == "video" && it.codec != "mjpeg" && it.codec != "png" }
    val audio: StreamInfo? get() = streams.firstOrNull { it.type == "audio" }
    val hasVideo: Boolean get() = video != null
    val hasAudio: Boolean get() = audio != null

    fun describe(): String {
        val v = video; val a = audio
        val parts = ArrayList<String>()
        if (v != null) parts.add("${v.codec.uppercase()} ${v.width}×${v.height} @ ${app.vidconvert.core.Fmt.fps(v.fps)} fps")
        if (a != null) parts.add("${a.codec.uppercase()} ${a.channels}ch ${a.sampleRate} Hz")
        if (bitrateKbps > 0) parts.add("$bitrateKbps kbit/s")
        return parts.joinToString(" · ")
    }

    companion object {
        val EMPTY = MediaInfo(false, "", 0, 0, 0, emptyList(), "keine Analyse")
    }
}

object Probe {

    private val cache = HashMap<String, MediaInfo>()

    fun of(ctx: Context, ref: MediaRef, useCache: Boolean = true): MediaInfo {
        if (useCache) cache[ref.key]?.let { return it }
        val info = probe(ref.ffInput(ctx))
        if (info.ok) cache[ref.key] = info
        return info
    }

    fun probe(input: String): MediaInfo {
        val session = FFprobeKit.getMediaInformation(input)
        val mi = session.mediaInformation
            ?: return MediaInfo.EMPTY.copy(error = session.failStackTrace ?: "ffprobe lieferte keine Daten")
        val root = runCatching { mi.allProperties }.getOrNull()
            ?: return MediaInfo.EMPTY.copy(error = "ffprobe-JSON nicht lesbar")
        return parse(root)
    }

    private fun parse(root: JSONObject): MediaInfo {
        val fmt = root.optJSONObject("format") ?: JSONObject()
        val durMs = (fmt.optString("duration", "0").toDoubleOrNull() ?: 0.0).times(1000).toLong()
        val streams = ArrayList<StreamInfo>()
        val arr = root.optJSONArray("streams")
        if (arr != null) for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val tags = s.optJSONObject("tags")
            var rotation = 0
            s.optJSONArray("side_data_list")?.let { sd ->
                for (j in 0 until sd.length()) {
                    val o = sd.optJSONObject(j) ?: continue
                    if (o.has("rotation")) rotation = o.optInt("rotation", 0)
                }
            }
            if (rotation == 0 && tags != null) rotation = tags.optString("rotate", "0").toIntOrNull() ?: 0
            val sDur = (s.optString("duration", "0").toDoubleOrNull() ?: 0.0).times(1000).toLong()
            streams.add(
                StreamInfo(
                    index = s.optInt("index", i),
                    type = s.optString("codec_type", ""),
                    codec = s.optString("codec_name", ""),
                    profile = s.optString("profile", ""),
                    width = s.optInt("width", 0),
                    height = s.optInt("height", 0),
                    fps = parseRate(s.optString("r_frame_rate", "0/1")),
                    avgFps = parseRate(s.optString("avg_frame_rate", "0/1")),
                    pixFmt = s.optString("pix_fmt", ""),
                    bitrateKbps = (s.optString("bit_rate", "0").toLongOrNull() ?: 0L).div(1000).toInt(),
                    sampleRate = s.optString("sample_rate", "0").toIntOrNull() ?: 0,
                    channels = s.optInt("channels", 0),
                    rotation = ((rotation % 360) + 360) % 360,
                    durationMs = if (sDur > 0) sDur else durMs
                )
            )
        }
        return MediaInfo(
            ok = true,
            format = fmt.optString("format_name", ""),
            durationMs = durMs,
            sizeBytes = fmt.optString("size", "0").toLongOrNull() ?: 0L,
            bitrateKbps = (fmt.optString("bit_rate", "0").toLongOrNull() ?: 0L).div(1000).toInt(),
            streams = streams
        )
    }

    private fun parseRate(r: String): Double {
        val p = r.split("/")
        if (p.size != 2) return r.toDoubleOrNull() ?: 0.0
        val n = p[0].toDoubleOrNull() ?: return 0.0
        val d = p[1].toDoubleOrNull() ?: return 0.0
        return if (d == 0.0) 0.0 else n / d
    }

    fun clear() = cache.clear()
}
