package app.notes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lets a note's text show its pictures, files and link cards in place. */
class MediaHost(val noteId: String, val lookUp: Boolean = true, val onOpen: (Attachment) -> Unit)

fun attachmentFor(noteId: String, blob: String): Attachment? =
    Store.attachments.firstOrNull { it.blob == blob && it.noteId == noteId } ?: Store.attachments.firstOrNull { it.blob == blob }

/** Pictures already decoded, so scrolling and typing never make them flicker. */
private val pictures = object : LruCache<String, Bitmap>(48 * 1024) {
    override fun sizeOf(key: String, b: Bitmap) = b.byteCount / 1024 + 1
}

private fun decodeFor(path: String, width: Int): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, o)
    if (o.outWidth <= 0) return null
    var k = 1
    while (o.outWidth / (k * 2) >= width) k *= 2
    return try { BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = k }) } catch (_: OutOfMemoryError) { null }
}

private suspend fun loadPicture(ctx: Context, a: Attachment, width: Int, emit: (Bitmap) -> Unit) = withContext(Dispatchers.IO) {
    val full = Attach.fullFile(ctx, a)
    val thumb = Attach.thumbFile(ctx, a)
    if (!full.exists() && thumb.exists()) BitmapFactory.decodeFile(thumb.path)?.let(emit)
    if (Sync.fetchFull(a)) decodeFor(full.path, width)?.let { pictures.put(a.blob, it); emit(it) }
}

@Composable
private fun rememberPicture(a: Attachment, width: Int): ImageBitmap? {
    val ctx = LocalContext.current
    val drawing = LocalInspectionMode.current
    val b by produceState(pictures.get(a.blob), a.blob, width > 0) { if (value == null && width > 0 && !drawing) loadPicture(ctx, a, width) { value = it } }
    return remember(b) { b?.asImageBitmap() }
}

val PictureMax = 420.dp
val FileCardHeight = 64.dp
val LinkCardHeight = 76.dp
private val Gap = 12.dp

/** How tall the line of [md] is, with some air around it. */
fun mediaHeight(md: Media, a: Attachment?, image: Boolean, width: Dp): Dp = Gap + when {
    md.blob == null -> LinkCardHeight
    !image || a == null || a.w <= 0 || a.h <= 0 -> FileCardHeight
    else -> minOf(minOf(width, a.w.dp) * (a.h.toFloat() / a.w), PictureMax).coerceAtLeast(40.dp)
}

/** One picture, file or link, in the room its line leaves for it. */
@Composable
fun MediaItem(md: Media, a: Attachment?, image: Boolean, host: MediaHost, ink: Color, widthPx: Int) {
    Box(Modifier.fillMaxSize().padding(vertical = Gap / 2), contentAlignment = Alignment.CenterStart) {
        when {
            md.blob == null -> LinkCard(md.url, rememberLinkInfo(if (host.lookUp) md.url else null), ink)
            a == null -> FileCard(md.name, "Waiting for this file to sync", md.url.substringAfterLast('.'), ink) {}
            image && a.w > 0 -> {
                val src = remember { MutableInteractionSource() }
                val pic = rememberPicture(a, widthPx)
                Box(
                    Modifier.fillMaxSize().then(if (a.w >= a.h) Modifier else Modifier).pressScale(src, 0.985f)
                        .clickable(interactionSource = src, indication = null) { host.onOpen(a) },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (pic != null) Image(pic, a.name, Modifier.clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Fit)
                    else Box(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(ink.copy(alpha = 0.07f)), contentAlignment = Alignment.Center) { Glyph(G.Image, ink.copy(alpha = 0.4f), 28.dp) }
                }
            }
            else -> FileCard(a.name, fileLine(a), a.ext, ink) { host.onOpen(a) }
        }
    }
}

fun fileLine(a: Attachment): String =
    if (a.isPdf && a.pages > 0) "${a.pages} ${if (a.pages == 1) "page" else "pages"}, ${Attach.formatSize(a.size)}" else "${a.ext.uppercase()}, ${Attach.formatSize(a.size)}"

private fun tileColor(ext: String): Color = when (ext) {
    "pdf" -> LabelColors[0]
    "doc", "docx", "odt", "rtf", "pages", "txt", "md" -> LabelColors[4]
    "xls", "xlsx", "csv", "ods", "numbers" -> LabelColors[3]
    "ppt", "pptx", "odp", "key" -> LabelColors[1]
    "mp3", "m4a", "wav", "ogg", "aac", "flac", "opus", "mp4", "mov", "mkv", "webm", "3gp" -> LabelColors[5]
    else -> Color(0xFF6B7584)
}

@Composable
fun FileTile(ext: String, big: Boolean = false) {
    Box(
        Modifier.size(width = if (big) 76.dp else 40.dp, height = if (big) 88.dp else 44.dp).clip(RoundedCornerShape(if (big) 14.dp else 9.dp)).background(tileColor(ext)),
        contentAlignment = Alignment.Center,
    ) { Text(ext.take(4).uppercase(), color = Color.White, fontSize = if (big) 20.sp else if (ext.length > 3) 10.sp else 12.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
}

@Composable
fun FileCard(name: String, sub: String, ext: String, ink: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxWidth().widthIn(max = 460.dp).height(FileCardHeight).pressScale(src, 0.98f).clip(RoundedCornerShape(16.dp)).background(ink.copy(alpha = 0.08f))
            .clickable(interactionSource = src, indication = null, onClick = onClick).padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FileTile(ext)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = ink.copy(alpha = 0.65f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
