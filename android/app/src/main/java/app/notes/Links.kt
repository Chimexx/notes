package app.notes

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Opens a web, mail or phone link in the app that handles it. */
fun openLink(ctx: Context, url: String) {
    if (!canOpen(url)) return
    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
}

class LinkInfo(val title: String, val site: String, val picture: Bitmap?)

/**
 * Reads the title and picture of a linked page, straight from its site. Results stay in this phone's cache and
 * are never synced. A page that gives nothing is asked again after a day.
 */
object LinkPreviews {
    private const val DAY = 24L * 60 * 60 * 1000

    suspend fun load(ctx: Context, url: String): LinkInfo? = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "links").also { it.mkdirs() }
        val key = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
        val note = File(dir, "$key.json")
        val pic = File(dir, "$key.jpg")
        val had = try { if (note.exists()) JSONObject(note.readText()) else null } catch (_: Exception) { null }
        if (had != null && (had.optString("title").isNotEmpty() || pic.exists() || System.currentTimeMillis() - note.lastModified() < DAY)) return@withContext info(had, pic)
        try {
            val (type, bytes, final) = get(url, 768 * 1024, "text/html,application/xhtml+xml,image/*") ?: return@withContext null
            val page: PageInfo
            if (type.startsWith("image/")) {
                page = PageInfo(Uri.parse(final).lastPathSegment ?: "", "", final)
            } else {
                val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
                val name = Regex("(?i)charset=[\"']?([\\w-]+)").find("$type $head")?.groupValues?.get(1) ?: "UTF-8"
                page = parsePage(String(bytes, try { charset(name) } catch (_: Exception) { Charsets.UTF_8 }), final)
            }
            if (page.image.isNotEmpty()) try {
                get(URL(URL(final), page.image).toString(), 6 * 1024 * 1024, "image/*")?.let { (_, b, _) -> shrink(b)?.let { s -> pic.outputStream().use { s.compress(Bitmap.CompressFormat.JPEG, 82, it) } } }
            } catch (_: Exception) {}
            val j = JSONObject().put("title", page.title).put("site", page.site)
            note.writeText(j.toString())
            info(j, pic)
        } catch (_: Exception) { null }
    }

    private fun info(j: JSONObject, pic: File) = LinkInfo(j.optString("title"), j.optString("site"), if (pic.exists()) BitmapFactory.decodeFile(pic.path) else null)

    /** Fetches at most [limit] bytes over https, as (content type, bytes, final address). */
    private fun get(url: String, limit: Int, accept: String): Triple<String, ByteArray, String>? {
        val c = URL(url.replaceFirst(Regex("(?i)^http://"), "https://")).openConnection() as? HttpURLConnection ?: return null
        try {
            c.connectTimeout = 8000; c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; NotesLinkPreview/1.0)")
            c.setRequestProperty("Accept", accept)
            c.setRequestProperty("Accept-Language", java.util.Locale.getDefault().toLanguageTag())
            if (c.responseCode !in 200..299) return null
            val out = ByteArrayOutputStream()
            c.inputStream.use { i ->
                val buf = ByteArray(16 * 1024)
                while (out.size() < limit) { val n = i.read(buf); if (n < 0) break; out.write(buf, 0, n) }
            }
            return Triple(c.contentType ?: "", out.toByteArray(), c.url.toString())
        } finally { c.disconnect() }
    }

    private fun shrink(b: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth < 32 || o.outHeight < 32) return null
        var k = 1
        while (minOf(o.outWidth, o.outHeight) / (k * 2) >= 240) k *= 2
        return BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = k })
    }
}

/** What is known about [url]. Null while loading, and for good when the page gives nothing. */
@Composable
fun rememberLinkInfo(url: String?): LinkInfo? {
    val ctx = LocalContext.current.applicationContext ?: LocalContext.current
    val drawing = LocalInspectionMode.current
    val got by produceState<LinkInfo?>(null, url) { value = null; if (url != null && !drawing) value = LinkPreviews.load(ctx, url) }
    return got
}

/** A linked page: its picture, title and site. Tapping opens it. */
@Composable
fun LinkCard(url: String, info: LinkInfo?, ink: Color, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val src = remember { MutableInteractionSource() }
    val host = hostOf(url)
    Row(
        modifier.fillMaxWidth().height(LinkCardHeight).pressScale(src, 0.98f).clip(RoundedCornerShape(16.dp)).background(ink.copy(alpha = 0.08f))
            .clickable(interactionSource = src, indication = null) { openLink(ctx, url) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(if (info?.picture != null) 100.dp else 76.dp).height(76.dp).background(NotesBlue.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            val pic = info?.picture
            if (pic != null) Image(remember(pic) { pic.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(host.take(1).uppercase(), color = NotesBlue, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(info?.title?.ifEmpty { null } ?: "Open link", color = ink, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(info?.site?.ifEmpty { null }?.let { if (it.equals(host, true)) host else "$it, $host" } ?: host, color = ink.copy(alpha = 0.65f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Cards for the links that stand on their own line in a note. A locked note's links are not looked up. */
@Composable
fun LinkCards(text: String, ink: Color, lookUp: Boolean = true) {
    val urls = remember(text) { cardLinks(text) }
    if (urls.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        urls.forEach { u -> androidx.compose.runtime.key(u) { LinkCard(u, rememberLinkInfo(if (lookUp) u else null), ink) } }
    }
}
