package app.notes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.haze
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Lines that were added to, and removed from, the older text to get the newer one. */
fun lineChanges(older: String, newer: String): Pair<List<String>, List<String>> {
    fun lines(s: String) = s.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val o = lines(older).toMutableList()
    val added = ArrayList<String>()
    for (l in lines(newer)) { if (!o.remove(l)) added.add(l) }
    return added to o
}

fun whenText(at: Long): String {
    val now = Calendar.getInstance()
    val c = Calendar.getInstance().apply { timeInMillis = at }
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at))
    val sameDay = { a: Calendar, b: Calendar -> a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR) }
    val yest = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    return when {
        sameDay(now, c) -> "Today, $time"
        sameDay(yest, c) -> "Yesterday, $time"
        else -> SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(at))
    }
}

/** The design's version history: what changed at the top, the list of versions in a glass sheet. */
@Composable
fun HistoryScreen(id: String, onBack: () -> Unit) {
    val pg = PaperGlass
    val note = Store.get(id)
    val versions = remember(Store.notes) { Store.versions(id) }
    var sel by remember { mutableIntStateOf(0) }
    var restored by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    val paper = PaperColors[(note?.paper ?: 0) % PaperColors.size]
    val cur = versions.getOrNull(sel)
    val older = versions.getOrNull(sel + 1)
    val (added, removed) = if (cur != null) lineChanges(older?.body ?: "", cur.body) else (emptyList<String>() to emptyList())

    val haze = remember { dev.chrisbanes.haze.HazeState() }
    Box(Modifier.fillMaxSize().background(paper)) {
        Column(Modifier.fillMaxSize().haze(haze).background(paper).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(G.Back, CardInk, onClick = onBack)
                Text(note?.title?.ifBlank { "Untitled" } ?: "Untitled", color = CardInk, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 380.dp)) {
                Text("${cur?.let { whenText(it.at) } ?: ""}: what changed", color = Color(0xFF42506A), fontSize = 15.sp, modifier = Modifier.padding(bottom = 12.dp))
                if (removed.isNotEmpty()) {
                    Text(
                        removed.joinToString("\n"), color = CardInk, fontSize = 17.sp, lineHeight = 29.sp,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFF6CFC9)).padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                if (added.isNotEmpty()) {
                    Text(
                        added.joinToString("\n"), color = CardInk, fontSize = 17.sp, lineHeight = 29.sp,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Color(0xFFBFE3C9)).padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                if (added.isEmpty() && removed.isEmpty()) Text("No text changed.", color = CardInk.copy(alpha = 0.6f), fontSize = 17.sp)
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).padding(start = 10.dp, end = 10.dp, bottom = 14.dp).navigationBarsPadding()
                .fillMaxWidth().frosted(RoundedCornerShape(34.dp), pg, haze, base = paper, fill = pg.glassMenu).padding(start = 12.dp, end = 12.dp, top = 18.dp, bottom = 14.dp),
        ) {
            Text("Version history", color = CardInk, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 14.dp))
            Text("Kept for 30 days on both devices", color = HistMuted, fontSize = 14.sp, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 10.dp))
            Column(Modifier.heightIn(max = 250.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                versions.forEachIndexed { i, v ->
                    val src = remember { MutableInteractionSource() }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 60.dp).pressScale(src).clip(RoundedCornerShape(16.dp))
                            .background(if (i == sel) Color(0x29257DE0) else Color.Transparent)
                            .clickable(interactionSource = src, indication = null) { sel = i; restored = false }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp),
                    ) {
                        Glyph(if (v.device == "phone") G.Phone else G.Laptop, CardInk, 26.dp)
                        Column {
                            Text(whenText(v.at), color = CardInk, fontWeight = FontWeight.SemiBold)
                            Text(if (v.device == "phone") "This phone" else "MacBook Air", color = HistMuted, fontSize = 13.sp)
                        }
                    }
                }
            }
            Box(Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp).fillMaxWidth().height(52.dp), contentAlignment = Alignment.Center) {
                val isNow = sel == 0
                val src = remember { MutableInteractionSource() }
                when {
                    restored -> Text("Restored. The newer copy is still here.", color = CardInk, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    isNow || cur == null -> Text("This is the current version", color = CardInk, fontWeight = FontWeight.SemiBold)
                    else -> Box(
                        Modifier.fillMaxWidth().height(52.dp).pressScale(src).clip(RoundedCornerShape(26.dp)).background(Color(0xFFFFD95E))
                            .clickable(interactionSource = src, indication = null) { Store.restoreVersion(id, cur); sel = 0; restored = true },
                        contentAlignment = Alignment.Center,
                    ) { Text("Restore this version", color = CardInk, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                }
            }
        }
    }
}
private val HistMuted = Color(0xFF48525F)
