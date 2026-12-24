package app.notes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Pictures, PDFs and other files on notes: stored once per content hash, shrunk to 2560 px, with a thumbnail, read for search on this device. */
object Attach {
    private fun dir(ctx: Context) = File(ctx.filesDir, "att").also { it.mkdirs() }
    fun fullFile(ctx: Context, a: Attachment) = File(dir(ctx), "${a.blob}.${a.ext}")
    fun thumbFile(ctx: Context, a: Attachment) = File(dir(ctx), "${a.blob}-t.jpg")
    fun remoteFull(a: Attachment) = "att-${a.blob}.${a.ext}"
    fun remoteThumb(a: Attachment) = "att-${a.blob}-t.jpg"

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(24)

    fun nameOf(ctx: Context, u: Uri): String = try { displayName(ctx, u) } catch (_: Exception) { "Shared file" }

    private fun displayName(ctx: Context, u: Uri): String {
        var n = "Attachment"
        ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) n = c.getString(0) }
        return n
    }

    private fun decode(bytes: ByteArray, maxSide: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > maxSide * 2) sample *= 2
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val rot = try {
            when (ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
            }
        } catch (_: Exception) { 0f }
        val scale = minOf(1f, maxSide.toFloat() / maxOf(raw.width, raw.height))
        if (rot == 0f && scale == 1f) return raw
        val m = Matrix().apply { postRotate(rot); postScale(scale, scale) }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    }

    private fun jpeg(b: Bitmap, q: Int): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()

    const val MAX = 50L * 1024 * 1024
    private val later = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    /** The file's size, or 0 when it is not known. */
    fun sizeOf(ctx: Context, u: Uri): Long = try {
        ctx.contentResolver.query(u, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L } ?: 0L
    } catch (_: Exception) { 0L }

    /** Adds any file to a note. Returns the attachment, or null if the file is over 50 MB or could not be read. */
    suspend fun add(ctx: Context, uri: Uri, noteId: String): Attachment? = withContext(Dispatchers.IO) {
        if (sizeOf(ctx, uri) > MAX) return@withContext null
        val bytes = try { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (_: Throwable) { null } ?: return@withContext null
        if (bytes.size > MAX) return@withContext null
        val a = put(ctx, bytes, displayName(ctx, uri), ctx.contentResolver.getType(uri) ?: "", noteId)
        Store.saveAttachment(a)
        readLater(ctx.applicationContext, a)
        a
    }

    /** Reading the text in a picture or PDF is slow, so it happens after the file shows. */
    fun readLater(ctx: Context, a: Attachment) {
        if (!a.isImage && !a.isPdf) return
        later.launch {
            val text = try { readText(ctx, a) } catch (_: Throwable) { "" }
            // Only if it is still there: it may have been removed meanwhile.
            val now = Store.attachments.firstOrNull { it.id == a.id }
            if (text.isNotBlank() && now != null) Store.saveAttachment(now.copy(ocr = text, updated = System.currentTimeMillis()))
        }
    }

    /** Stores the file and its thumbnail on this phone. Pictures are shrunk, animations and other files are kept as they are. */
    fun put(ctx: Context, bytes: ByteArray, name: String, type: String, noteId: String): Attachment {
        val mime = type.ifBlank { MdFiles.mimeFor(name) }.let { if (it == "application/octet-stream") MdFiles.mimeFor(name) else it }
        val blob = sha(bytes)
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        if (mime == "application/pdf" || name.endsWith(".pdf", true)) {
            val tmp = File(dir(ctx), "$blob.pdf").also { if (!it.exists()) it.writeBytes(bytes) }
            var pages = 0
            try {
                ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { r ->
                        pages = r.pageCount
                        if (pages > 0) r.openPage(0).use { p ->
                            val bmp = Bitmap.createBitmap(320, (320 * p.height / p.width.toFloat()).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(AColor.WHITE)
                            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            File(dir(ctx), "$blob-t.jpg").writeBytes(jpeg(bmp, 80))
                        }
                    }
                }
            } catch (_: Exception) {}
            return Attachment(id, noteId, blob, name, "application/pdf", bytes.size.toLong(), pages, 0, 0, "pdf", now)
        }
        val bmp = if (mime.startsWith("image/") && !mime.contains("svg")) try { decode(bytes, 2560) } catch (_: Throwable) { null } else null
        if (bmp != null) {
            val gif = mime == "image/gif"
            val kept = if (gif) bytes else ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 85, it) }.toByteArray()
            val ext = if (gif) "gif" else "webp"
            File(dir(ctx), "$blob.$ext").writeBytes(kept)
            val ts = 480f / maxOf(bmp.width, bmp.height)
            val th = if (ts < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * ts).toInt().coerceAtLeast(1), (bmp.height * ts).toInt().coerceAtLeast(1), true) else bmp
            File(dir(ctx), "$blob-t.jpg").writeBytes(jpeg(th, 80))
            return Attachment(id, noteId, blob, name, "image/$ext", kept.size.toLong(), 0, bmp.width, bmp.height, ext, now)
        }
        val ext = name.substringAfterLast('.', "").lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(10)
            .ifEmpty { android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin" }
        File(dir(ctx), "$blob.$ext").let { if (!it.exists()) it.writeBytes(bytes) }
        // An unreadable picture is kept as an ordinary file.
        return Attachment(id, noteId, blob, name, if (mime.startsWith("image/")) "application/octet-stream" else mime, bytes.size.toLong(), 0, 0, 0, ext, now)
    }

    private fun uriFor(ctx: Context, a: Attachment): Uri {
        val shown = if (a.name.endsWith("." + a.ext, true)) a.name else a.name.substringBeforeLast('.') + "." + a.ext
        return androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", fullFile(ctx, a), shown)
    }

    /** Opens the file in another app, or offers to send it. Returns false when it could not be fetched or nothing opens it. */
    suspend fun hand(ctx: Context, a: Attachment, share: Boolean): Boolean {
        if (!Sync.fetchFull(a)) return false
        val u = uriFor(ctx, a)
        val i = if (share) android.content.Intent(android.content.Intent.ACTION_SEND).setType(a.mime).putExtra(android.content.Intent.EXTRA_STREAM, u)
        else android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(u, a.mime)
        i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = android.content.ClipData.newRawUri("", u)
        return try {
            ctx.startActivity((if (share) android.content.Intent.createChooser(i, null) else i).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION))
            true
        } catch (_: Exception) { false }
    }

    /** For sharing whole notes: the files that are on this phone or can be fetched. */
    suspend fun sharable(ctx: Context, list: List<Attachment>): List<Uri> = list.distinctBy { it.blob }.filter { Sync.fetchFull(it) }.map { uriFor(ctx, it) }

    private suspend fun recognize(bmp: Bitmap): String {
        val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try { rec.process(InputImage.fromBitmap(bmp, 0)).await().text } finally { rec.close() }
    }

    /** Text in the picture, or in each page of the PDF (pages separated by a form feed). Capped so search stays quick. */
    suspend fun readText(ctx: Context, a: Attachment): String = withContext(Dispatchers.IO) {
        val f = fullFile(ctx, a)
        if (!f.exists()) return@withContext ""
        if (a.isImage) {
            val bmp = BitmapFactory.decodeFile(f.path) ?: return@withContext ""
            return@withContext recognize(bmp).take(20000)
        }
        val out = ArrayList<String>()
        try {
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r ->
                    for (i in 0 until minOf(r.pageCount, 40)) {
                        val bmp = r.openPage(i).use { p ->
                            val w = 1400
                            val b = Bitmap.createBitmap(w, (w * p.height / p.width.toFloat()).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                            b.eraseColor(AColor.WHITE)
                            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            b
                        }
                        out.add(recognize(bmp))
                    }
                }
            }
        } catch (_: Throwable) {}
        out.joinToString("\u000C").take(60000)
    }

    fun formatSize(b: Long): String = when {
        b >= 1_048_576 -> "%.1f MB".format(b / 1_048_576.0)
        b >= 1024 -> "${b / 1024} KB"
        else -> "$b B"
    }

    /** The page number (1 based) of the first page of the PDF text that holds [q], or 0. */
    fun pageOf(ocr: String, q: String): Int = ocr.split('\u000C').indexOfFirst { it.contains(q, ignoreCase = true) } + 1
}
