package app.vidconvert.engine

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import app.vidconvert.core.Logx
import app.vidconvert.model.Codecs

data class CodecEntry(
    val name: String,
    val mime: String,
    val encoder: Boolean,
    val hardware: Boolean,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxInstances: Int,
    val bitrateModes: List<String>
)

/** Fragt die MediaCodec-Fähigkeiten des Geräts ab. */
object HwCaps {

    @Volatile
    private var entries: List<CodecEntry> = emptyList()

    @Volatile
    var loaded = false
        private set

    fun load() {
        if (loaded) return
        val list = ArrayList<CodecEntry>()
        runCatching {
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            for (info in codecs) {
                val hw = if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated
                else !info.name.startsWith("OMX.google") && !info.name.startsWith("c2.android")
                for (mime in info.supportedTypes) {
                    val caps = runCatching { info.getCapabilitiesForType(mime) }.getOrNull() ?: continue
                    val v = caps.videoCapabilities
                    val modes = ArrayList<String>()
                    val ec = caps.encoderCapabilities
                    if (info.isEncoder && ec != null) {
                        if (ec.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CQ)) modes.add("CQ")
                        if (ec.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)) modes.add("VBR")
                        if (ec.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)) modes.add("CBR")
                    }
                    list.add(
                        CodecEntry(
                            name = info.name,
                            mime = mime.lowercase(),
                            encoder = info.isEncoder,
                            hardware = hw,
                            maxWidth = v?.supportedWidths?.upper ?: 0,
                            maxHeight = v?.supportedHeights?.upper ?: 0,
                            maxInstances = runCatching { caps.maxSupportedInstances }.getOrDefault(0),
                            bitrateModes = modes
                        )
                    )
                }
            }
        }.onFailure { Logx.e("HwCaps", "MediaCodec-Abfrage fehlgeschlagen", it) }
        entries = list
        loaded = true
    }

    fun all(): List<CodecEntry> { load(); return entries }

    fun encoderFor(mime: String?): CodecEntry? {
        if (mime == null) return null
        load()
        val m = mime.lowercase()
        return entries.filter { it.encoder && it.mime == m }
            .sortedWith(compareByDescending<CodecEntry> { it.hardware }.thenByDescending { it.maxWidth })
            .firstOrNull()
    }

    fun decoderFor(mime: String?): CodecEntry? {
        if (mime == null) return null
        load()
        val m = mime.lowercase()
        return entries.filter { !it.encoder && it.mime == m }
            .sortedWith(compareByDescending<CodecEntry> { it.hardware }.thenByDescending { it.maxWidth })
            .firstOrNull()
    }

    fun hasHardwareEncoder(mime: String?): Boolean = encoderFor(mime)?.hardware == true
    fun hasAnyEncoder(mime: String?): Boolean = encoderFor(mime) != null

    /** Menschlich lesbare Zusammenfassung fürs Protokoll und die Info-Seite. */
    fun summary(): List<String> {
        load()
        val out = ArrayList<String>()
        for (c in Codecs.video) {
            val mime = c.mime ?: continue
            val enc = encoderFor(mime)
            val dec = decoderFor(mime)
            val e = enc?.let { (if (it.hardware) "HW" else "SW") + " " + it.name + " ≤ ${it.maxWidth}×${it.maxHeight}" } ?: "–"
            val d = dec?.let { (if (it.hardware) "HW" else "SW") + " " + it.name } ?: "–"
            out.add("${c.label.padEnd(34)} Encoder: $e   Decoder: $d")
        }
        val aac = encoderFor("audio/mp4a-latm")
        out.add("AAC (HE-AAC)".padEnd(34) + " " + (aac?.name ?: "–"))
        return out
    }

    fun logAll() {
        load()
        Logx.section("MediaCodec-Fähigkeiten des Geräts")
        summary().forEach { Logx.i("HwCaps", it) }
        Logx.d("HwCaps", "Gesamt ${entries.size} Codec/MIME-Kombinationen:")
        entries.sortedBy { it.mime }.forEach {
            Logx.d(
                "HwCaps",
                "  ${if (it.encoder) "ENC" else "DEC"} ${if (it.hardware) "HW" else "SW"} ${it.mime} -> ${it.name}" +
                    (if (it.maxWidth > 0) " (${it.maxWidth}×${it.maxHeight}, max ${it.maxInstances} Instanzen)" else "") +
                    (if (it.bitrateModes.isNotEmpty()) " [${it.bitrateModes.joinToString("/")}]" else "")
            )
        }
    }
}
