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
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Pictures and PDFs on notes: stored once per content hash, shrunk to 2560 px, with a thumbnail, read for search on this device. */
object Attach {
    private fun dir(ctx: Context) = File(ctx.filesDir, "att").also { it.mkdirs() }
    fun fullFile(ctx: Context, a: Attachment) = File(dir(ctx), "${a.blob}.${a.ext}")
    fun thumbFile(ctx: Context, a: Attachment) = File(dir(ctx), "${a.blob}-t.jpg")
    fun remoteFull(a: Attachment) = "att-${a.blob}.${a.ext}"
    fun remoteThumb(a: Attachment) = "att-${a.blob}-t.jpg"

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(24)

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

    /** Adds a picture or PDF to a note. Returns the attachment, or null if the file could not be read. */
    suspend fun add(ctx: Context, uri: Uri, noteId: String): Attachment? = withContext(Dispatchers.IO) {
        val bytes = try { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (_: Exception) { null } ?: return@withContext null
        val mime = ctx.contentResolver.getType(uri) ?: ""
        val name = displayName(ctx, uri)
        val blob = sha(bytes)
        val now = System.currentTimeMillis()
        val a: Attachment
        if (mime == "application/pdf" || name.endsWith(".pdf", true)) {
            val tmp = File(dir(ctx), "$blob.pdf").also { if (!it.exists()) it.writeBytes(bytes) }
            var pages = 0
            var thumb: Bitmap? = null
            try {
                ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { r ->
                        pages = r.pageCount
                        if (pages > 0) r.openPage(0).use { p ->
                            val w = 320
                            val bmp = Bitmap.createBitmap(w, (w * p.height / p.width.toFloat()).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(AColor.WHITE)
                            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            thumb = bmp
                        }
                    }
                }
            } catch (_: Exception) {}
            a = Attachment(UUID.randomUUID().toString(), noteId, blob, name, "application/pdf", bytes.size.toLong(), pages, 0, 0, "pdf", now)
            thumb?.let { File(dir(ctx), "$blob-t.jpg").writeBytes(jpeg(it, 80)) }
        } else {
            val bmp = decode(bytes, 2560) ?: return@withContext null
            val webp = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 85, it) }.toByteArray()
            File(dir(ctx), "$blob.webp").writeBytes(webp)
            val ts = 320f / maxOf(bmp.width, bmp.height)
            val th = if (ts < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * ts).toInt().coerceAtLeast(1), (bmp.height * ts).toInt().coerceAtLeast(1), true) else bmp
            File(dir(ctx), "$blob-t.jpg").writeBytes(jpeg(th, 80))
            a = Attachment(UUID.randomUUID().toString(), noteId, blob, name, "image/webp", webp.size.toLong(), 0, bmp.width, bmp.height, "webp", now)
        }
        Store.saveAttachment(a)
        // Reading the text is slow, so the picture shows first and the search text arrives a moment later.
        val text = try { readText(ctx, a) } catch (_: Throwable) { "" }
        if (text.isNotBlank()) Store.saveAttachment(a.copy(ocr = text, updated = System.currentTimeMillis()))
        a
    }

    private suspend fun recognize(bmp: Bitmap): String {
        val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try { rec.process(InputImage.fromBitmap(bmp, 0)).await().text } finally { rec.close() }
    }

    /** Text in the picture, or in each page of the PDF (pages separated by a form feed). Capped so search stays quick. */
    suspend fun readText(ctx: Context, a: Attachment): String = withContext(Dispatchers.IO) {
        val f = fullFile(ctx, a)
        if (!f.exists()) return@withContext ""
        if (!a.isPdf) {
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
