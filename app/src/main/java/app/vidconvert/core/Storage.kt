package app.vidconvert.core

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import com.antonkarpenko.ffmpegkit.FFmpegKitConfig
import java.io.File

/** Eine Eingabedatei – entweder echter Pfad oder SAF-Dokument. */
sealed interface MediaRef {
    val key: String
    val name: String
    val sizeBytes: Long

    /** Argument, das FFmpeg als Eingabe erhält. */
    fun ffInput(ctx: Context): String

    /** Echter Dateisystempfad, falls verfügbar. */
    fun realPath(ctx: Context): String?

    val baseName: String get() = name.substringBeforeLast('.', name)
    val extension: String get() = name.substringAfterLast('.', "").lowercase()

    class PathRef(val file: File) : MediaRef {
        override val key get() = "p:" + file.absolutePath
        override val name: String get() = file.name
        override val sizeBytes: Long get() = file.length()
        override fun ffInput(ctx: Context) = file.absolutePath
        override fun realPath(ctx: Context) = file.absolutePath
    }

    class SafRef(
        val uri: Uri,
        override val name: String,
        override val sizeBytes: Long,
        val treeUri: Uri? = null
    ) : MediaRef {
        override val key get() = "s:" + uri.toString()
        override fun ffInput(ctx: Context): String =
            realPath(ctx) ?: FFmpegKitConfig.getSafParameterForRead(ctx, uri)

        override fun realPath(ctx: Context): String? =
            if (Storage.hasAllFilesAccess()) Storage.docUriToPath(uri) else null
    }
}

/** Ein Ausgabeordner – echter Pfad oder SAF-Verzeichnisbaum. */
sealed interface FolderRef {
    val label: String

    class PathFolder(val dir: File) : FolderRef {
        override val label: String get() = dir.absolutePath
    }

    class TreeFolder(val tree: Uri, private val title: String) : FolderRef {
        override val label: String get() = title
    }
}

/**
 * Zielinfo für einen Auftrag. Wenn [needsCopy] gilt, schreibt FFmpeg in eine
 * lokale Datei (immer seek-fähig) und [commit] verschiebt das Ergebnis danach
 * an den endgültigen Ort.
 */
class OutputTarget(
    private val ctx: Context,
    val ffOutput: String,
    val displayPath: String,
    private val tempFile: File?,
    private val destTree: Uri?,
    private val destParentDocId: String?,
    private val destName: String?,
    private val destMime: String?
) {
    val needsCopy: Boolean get() = tempFile != null

    fun commit(): String {
        val tmp = tempFile ?: run { Storage.scan(ctx, displayPath); return displayPath }
        val tree = destTree ?: return displayPath
        val docId = destParentDocId ?: DocumentsContract.getTreeDocumentId(tree)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
        val created = DocumentsContract.createDocument(
            ctx.contentResolver, parent, destMime ?: "application/octet-stream", destName ?: tmp.name
        ) ?: throw IllegalStateException(
            Lang.localized(ctx).getString(app.vidconvert.R.string.err_create_document, displayPath)
        )
        ctx.contentResolver.openOutputStream(created, "w").use { os ->
            requireNotNull(os) { Lang.localized(ctx).getString(app.vidconvert.R.string.err_output_stream) }
            tmp.inputStream().use { it.copyTo(os, 1 shl 20) }
        }
        tmp.delete()
        return Storage.displayNameOf(ctx, created) ?: created.toString()
    }

    fun discard() { tempFile?.delete() }
}

object Storage {

    fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)

    /** Wandelt eine SAF-Document-URI in einen echten Pfad, soweit möglich. */
    fun docUriToPath(uri: Uri): String? = runCatching {
        if (uri.scheme != "content") return@runCatching null
        val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return@runCatching null
        val parts = id.split(":", limit = 2)
        if (parts.size != 2) return@runCatching null
        val (vol, rel) = parts
        val base = when {
            vol.equals("primary", true) -> Environment.getExternalStorageDirectory().absolutePath
            vol.equals("home", true) -> Environment.getExternalStorageDirectory().absolutePath + "/Documents"
            else -> "/storage/$vol"
        }
        val f = File(base, rel)
        if (f.exists()) f.absolutePath else null
    }.getOrNull()

    fun displayNameOf(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    /** Listet Mediendateien eines Ordners, optional rekursiv. */
    fun listFolder(
        ctx: Context,
        folder: FolderRef,
        recursive: Boolean,
        extensions: Set<String>,
        maxFiles: Int = 20000
    ): List<MediaRef> {
        val out = ArrayList<MediaRef>()
        when (folder) {
            is FolderRef.PathFolder -> walkPath(folder.dir, recursive, extensions, out, maxFiles)
            is FolderRef.TreeFolder -> {
                val rootId = DocumentsContract.getTreeDocumentId(folder.tree)
                walkTree(ctx, folder.tree, rootId, recursive, extensions, out, maxFiles)
            }
        }
        out.sortBy { it.name.lowercase() }
        return out
    }

    private fun walkPath(dir: File, recursive: Boolean, exts: Set<String>, out: MutableList<MediaRef>, max: Int) {
        if (out.size >= max) return
        val children = dir.listFiles() ?: return
        for (f in children) {
            if (out.size >= max) return
            if (f.isDirectory) { if (recursive) walkPath(f, true, exts, out, max) }
            else if (f.extension.lowercase() in exts) out.add(MediaRef.PathRef(f))
        }
    }

    private fun walkTree(
        ctx: Context, tree: Uri, parentDocId: String, recursive: Boolean,
        exts: Set<String>, out: MutableList<MediaRef>, max: Int
    ) {
        if (out.size >= max) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
        val proj = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        val subDirs = ArrayList<String>()
        runCatching {
            ctx.contentResolver.query(childrenUri, proj, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    if (out.size >= max) return@use
                    val id = c.getString(0); val nm = c.getString(1) ?: continue
                    val mime = c.getString(2); val sz = if (c.isNull(3)) 0L else c.getLong(3)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (recursive) subDirs.add(id)
                    } else if (nm.substringAfterLast('.', "").lowercase() in exts) {
                        out.add(MediaRef.SafRef(DocumentsContract.buildDocumentUriUsingTree(tree, id), nm, sz, tree))
                    }
                }
            }
        }.onFailure { Logx.e("Storage", "Ordner konnte nicht gelesen werden: $parentDocId", it) }
        for (d in subDirs) walkTree(ctx, tree, d, true, exts, out, max)
    }

    /**
     * Der Ordner, in dem eine SAF-Datei liegt: der erteilte Verzeichnisbaum plus
     * die Dokument-ID des übergeordneten Ordners. Ein selbst gebauter Tree-URI
     * wäre nicht freigegeben, deshalb bleibt der ursprüngliche Baum erhalten.
     */
    private fun parentOf(ref: MediaRef.SafRef): Pair<Uri, String>? = runCatching {
        val tree = ref.treeUri ?: return@runCatching null
        val docId = DocumentsContract.getDocumentId(ref.uri)
        val parentId = docId.substringBeforeLast('/', "")
        val id = if (parentId.isEmpty() || !parentId.contains(':')) DocumentsContract.getTreeDocumentId(tree)
        else parentId
        tree to id
    }.getOrNull()

    /**
     * Bestimmt das Ziel. Ohne gewählten Ausgabeordner landet die Datei
     * neben der Eingabedatei.
     */
    fun resolveOutput(
        ctx: Context,
        input: MediaRef,
        outFolder: FolderRef?,
        baseName: String,
        ext: String,
        overwrite: String,
        mime: String
    ): OutputTarget? {
        val fileName = "$baseName.$ext"

        // 1) echter Zielordner (gewählt oder Eingabeordner)
        val realDir: File? = when {
            outFolder is FolderRef.PathFolder -> outFolder.dir
            outFolder is FolderRef.TreeFolder -> docUriToPath(outFolder.tree)?.let { File(it) }
                ?.takeIf { hasAllFilesAccess() && it.canWrite() }
            outFolder == null -> when (input) {
                is MediaRef.PathRef -> input.file.parentFile
                is MediaRef.SafRef -> input.realPath(ctx)?.let { File(it).parentFile }
            }
            else -> null
        }

        if (realDir != null && (realDir.exists() || realDir.mkdirs()) && realDir.canWrite()) {
            val target = uniqueFile(realDir, baseName, ext, overwrite) ?: return null
            return OutputTarget(ctx, target.absolutePath, target.absolutePath, null, null, null, null, null)
        }

        // 2) SAF-Zielbaum – über temporäre Datei, damit der Muxer frei seeken kann
        val dest: Pair<Uri, String>? = when {
            outFolder is FolderRef.TreeFolder ->
                outFolder.tree to DocumentsContract.getTreeDocumentId(outFolder.tree)
            outFolder == null && input is MediaRef.SafRef -> parentOf(input)
            else -> null
        }
        if (dest != null) {
            val (tree, parentId) = dest
            val tmp = File(tempDir(ctx), "out_" + System.nanoTime() + "." + ext)
            return OutputTarget(
                ctx, tmp.absolutePath, "${folderLabel(ctx, tree)}/$fileName",
                tmp, tree, parentId, fileName, mime
            )
        }

        // 3) Rückfallebene: app-eigener Ausgabeordner
        val fallback = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "out").apply { mkdirs() }
        val target = uniqueFile(fallback, baseName, ext, overwrite) ?: return null
        Logx.w("Storage", "Kein beschreibbarer Zielordner – schreibe nach ${target.absolutePath}")
        return OutputTarget(ctx, target.absolutePath, target.absolutePath, null, null, null, null, null)
    }

    private fun uniqueFile(dir: File, base: String, ext: String, overwrite: String): File? {
        var f = File(dir, "$base.$ext")
        if (!f.exists()) return f
        return when (overwrite) {
            "overwrite" -> f
            "skip" -> null
            else -> {
                var i = 1
                while (f.exists() && i < 9999) { f = File(dir, "$base ($i).$ext"); i++ }
                f
            }
        }
    }

    fun folderLabel(ctx: Context, tree: Uri): String =
        displayNameOf(ctx, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)))
            ?: DocumentsContract.getTreeDocumentId(tree)

    fun tempDir(ctx: Context): File =
        File(ctx.cacheDir, "work").apply { mkdirs() }

    fun clearTemp(ctx: Context) {
        runCatching { tempDir(ctx).listFiles()?.forEach { it.delete() } }
    }

    /** Macht eine erzeugte Datei für die Galerie sichtbar. */
    fun scan(ctx: Context, path: String) {
        runCatching { MediaScannerConnection.scanFile(ctx, arrayOf(path), null, null) }
    }

    fun mimeForExtension(ext: String): String = when (ext.lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "3gp" -> "video/3gpp"
        "avi" -> "video/x-msvideo"
        "ts", "m2ts" -> "video/mp2t"
        "wmv" -> "video/x-ms-wmv"
        "m4a" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "aac" -> "audio/aac"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/opus"
        "wma" -> "audio/x-ms-wma"
        else -> "application/octet-stream"
    }

    /** Standardordner für schnelle Auswahl, wenn Vollzugriff besteht. */
    fun commonFolders(): List<File> {
        val root = Environment.getExternalStorageDirectory()
        return listOf(
            File(root, Environment.DIRECTORY_MOVIES),
            File(root, Environment.DIRECTORY_DCIM),
            File(root, Environment.DIRECTORY_DOWNLOADS),
            File(root, Environment.DIRECTORY_MUSIC),
            File(root, Environment.DIRECTORY_DOCUMENTS),
            root
        ).filter { it.exists() }
    }
}
