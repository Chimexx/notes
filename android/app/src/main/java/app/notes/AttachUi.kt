package app.notes

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun rememberThumb(a: Attachment): ImageBitmap? {
    val ctx = LocalContext.current
    val f = Attach.thumbFile(ctx, a)
    val bmp by produceState<ImageBitmap?>(null, a.blob, Store.attachments.size) {
        value = withContext(Dispatchers.IO) { if (f.exists()) BitmapFactory.decodeFile(f.path)?.asImageBitmap() else null }
    }
    return bmp
}

/** Pictures and files that are on the note but not placed in its text, in a row above it. */
@Composable
fun AttachmentRow(noteId: String, ink: Color = CardInk, inText: Set<String> = emptySet(), onOpen: (Attachment) -> Unit) {
    val items = Store.attachments.filter { it.noteId == noteId && it.blob !in inText }
    if (items.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().padding(bottom = 14.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items.forEach { a ->
            val src = remember { MutableInteractionSource() }
            if (!a.isImage) FileCard(a.name, fileLine(a), a.ext, ink, Modifier.width(230.dp)) { onOpen(a) }
            else {
                val bmp = rememberThumb(a)
                Box(
                    Modifier.size(width = 112.dp, height = FileCardHeight + 20.dp).pressScale(src).clip(RoundedCornerShape(14.dp)).background(ink.copy(alpha = 0.08f))
                        .clickable(interactionSource = src, indication = null) { onOpen(a) },
                ) { if (bmp != null) Image(bmp, a.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
        }
    }
}

/** Full-screen view of a picture or PDF, over a blurred note. Downloads the full file first when it is only a thumbnail here. */
@Composable
fun AttachmentViewer(a: Attachment, onClose: () -> Unit, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    OverlayLayer {
        BackHandler(onBack = onClose)
        var ready by remember(a.id) { mutableStateOf(Attach.fullFile(ctx, a).exists()) }
        var failed by remember(a.id) { mutableStateOf(false) }
        var say by remember(a.id) { mutableStateOf("") }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        LaunchedEffect(a.id) { if (!ready) { if (Sync.fetchFull(a)) ready = true else failed = true } }
        Box(Modifier.fillMaxSize().background(Color(0xEB0B0E13))) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(G.Back, Color.White, onClick = onClose)
                    Text(a.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconBtn(G.Share, Color.White) { scope.launch { if (!Attach.hand(ctx, a, share = true)) say = "Could not share this file" } }
                    IconBtn(G.Trash, Color.White, onClick = onRemove)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        !ready && failed -> Text("Could not download this file. Check your connection and try again.", color = Color.White, modifier = Modifier.padding(30.dp))
                        !ready -> {
                            val th = rememberThumb(a)
                            if (th != null) Image(th, a.name, Modifier.fillMaxSize().padding(16.dp), contentScale = ContentScale.Fit)
                            Text("Downloading…", color = Color.White, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp))
                        }
                        !a.isPdf && !a.isImage -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(30.dp)) {
                            FileTile(a.ext, big = true)
                            Text(a.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            Text(say.ifEmpty { fileLine(a) }, color = Color(0xFFB9C1CE), fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            PrimaryPill("Open", { scope.launch { if (!Attach.hand(ctx, a, share = false)) say = "No app on this phone opens this kind of file" } })
                        }
                        a.isPdf -> PdfPages(Attach.fullFile(ctx, a))
                        else -> {
                            val bmp by produceState<ImageBitmap?>(null, a.id) {
                                value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(Attach.fullFile(ctx, a).path)?.asImageBitmap() }
                            }
                            bmp?.let { Image(it, a.name, Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPages(file: File) {
    val pages = remember { androidx.compose.runtime.mutableStateListOf<ImageBitmap>() }
    LaunchedEffect(file.path) {
        withContext(Dispatchers.IO) {
            try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { r ->
                        for (i in 0 until r.pageCount) {
                            val bmp = r.openPage(i).use { p ->
                                val w = 1080
                                val b = Bitmap.createBitmap(w, (w * p.height / p.width.toFloat()).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                                b.eraseColor(AColor.WHITE)
                                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                b
                            }
                            withContext(Dispatchers.Main) { pages.add(bmp.asImageBitmap()) }
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        itemsIndexed(pages) { i, p ->
            Image(p, "Page ${i + 1}", Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.FillWidth)
        }
    }
}
