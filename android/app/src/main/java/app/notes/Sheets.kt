package app.notes

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A bottom sheet in the design's glass. There are no system dialogs anywhere in the app. */
@Composable
fun GlassSheet(pal: Pal, onDismiss: () -> Unit, scroll: Boolean = true, content: @Composable () -> Unit) {
    // Long content scrolls inside the sheet. Pass scroll = false when the content already scrolls by itself.
    OverlayLayer { SheetBody(pal, onDismiss, scroll, content) }
}

@Composable
private fun SheetBody(pal: Pal, onDismiss: () -> Unit, scroll: Boolean, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    BackHandler(onBack = onDismiss)
    Box(
        Modifier.fillMaxSize().background(Color(0x26000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
    ) {
        AnimatedVisibility(
            visible = shown,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween<IntOffset>(300)) { 60 } + fadeIn(tween(240)),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 18.dp).statusBarsPadding().navigationBarsPadding().imePadding()
                    .glass(RoundedCornerShape(30.dp), pal, fill = pal.glassMenu)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(20.dp),
            ) { content() }
        }
    }
}

@Composable
fun SheetTitle(text: String, pal: Pal) {
    Text(text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.padding(bottom = 14.dp))
}

@Composable
fun PrimaryPill(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.pressScale(source).height(48.dp).clip(RoundedCornerShape(24.dp))
            .background(NotesBlue.copy(alpha = if (enabled) 1f else 0.4f))
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
}

@Composable
fun GhostPill(text: String, pal: Pal, color: Color = pal.text, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.pressScale(source).height(48.dp).clip(RoundedCornerShape(24.dp)).background(pal.btn)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = color, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
}

@Composable
fun ManageNotebooks(pal: Pal, onClose: () -> Unit, onEdit: (Notebook) -> Unit) {
    GlassSheet(pal, onClose) {
        SheetTitle("Manage folders", pal)
        if (Store.notebooks.isEmpty()) {
            Text("You have no folders yet.", color = pal.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 12.dp))
        }
        Store.notebooks.forEach { nb ->
            val src = remember { MutableInteractionSource() }
            Row(
                Modifier.fillMaxWidth().pressScale(src).clip(RoundedCornerShape(14.dp))
                    .clickable(interactionSource = src, indication = null) { onEdit(nb) }
                    .padding(vertical = 12.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(G.Folder, folderColor(nb), 21.dp)
                Spacer(Modifier.width(16.dp))
                Text(nb.name, color = pal.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Text("Edit", color = pal.muted, fontSize = 14.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        PrimaryPill("New folder", onClick = { onEdit(Notebook("", "")) })
    }
}

@Composable
fun EditNotebook(pal: Pal, nb: Notebook, onClose: () -> Unit, onDeleted: () -> Unit) {
    var name by remember(nb.id) { mutableStateOf(nb.name) }
    var askDelete by remember { mutableStateOf(false) }
    if (askDelete) {
        ConfirmSheet(pal, "Delete ${nb.name}?", "Its notes stay in All notes, outside any folder.", "Delete",
            onConfirm = { Store.deleteNotebook(nb.id); onDeleted(); onClose() }, onDismiss = { askDelete = false })
        return
    }
    GlassSheet(pal, onClose) {
        SheetTitle(if (nb.id.isEmpty()) "New folder" else "Edit folder", pal)
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(pal.btnSoft).padding(16.dp)) {
            BasicTextField(
                value = name, onValueChange = { name = it }, singleLine = true,
                textStyle = TextStyle(color = pal.text, fontSize = 18.sp), cursorBrush = SolidColor(NotesBlue),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (name.isEmpty()) Text("Folder name", color = pal.muted, fontSize = 18.sp)
                    inner()
                },
            )
        }
        if (nb.id.isNotEmpty()) {
            val cur = Store.notebooks.firstOrNull { it.id == nb.id } ?: nb
            Spacer(Modifier.height(12.dp))
            GhostPill(if (cur.locked) "Remove folder lock" else if (Gate.available()) "Lock folder" else "Set a phone lock first", pal) {
                if (cur.locked) Gate.require("Remove lock") { Store.setNotebookLocked(nb.id, false); onClose() }
                else if (Gate.available()) { Store.setNotebookLocked(nb.id, true); onClose() }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryPill("Save", enabled = name.isNotBlank(), onClick = {
                if (nb.id.isEmpty()) Store.addNotebook(name) else Store.renameNotebook(nb.id, name)
                onClose()
            })
            if (nb.id.isNotEmpty()) {
                GhostPill("Delete", pal, color = pal.danger) { askDelete = true }
            }
        }
    }
}

@Composable
fun ConfirmSheet(pal: Pal, title: String, body: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    GlassSheet(pal, onDismiss) {
        SheetTitle(title, pal)
        Text(body, color = pal.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostPill(action, pal, color = pal.danger) { onConfirm(); onDismiss() }
            GhostPill("Cancel", pal) { onDismiss() }
        }
    }
}

@Composable
fun MoveSheet(pal: Pal, onClose: () -> Unit, onPick: (String?) -> Unit) {
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    GlassSheet(pal, onClose) {
        SheetTitle(if (creating) "New folder" else "Move to folder", pal)
        if (creating) {
            val focus = remember { androidx.compose.ui.focus.FocusRequester() }
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(pal.btnSoft).padding(16.dp)) {
                BasicTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    textStyle = TextStyle(color = pal.text, fontSize = 18.sp), cursorBrush = SolidColor(NotesBlue),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    decorationBox = { inner ->
                        if (name.isEmpty()) Text("Folder name", color = pal.muted, fontSize = 18.sp)
                        inner()
                    },
                )
            }
            LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) {} }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryPill("Create and move", enabled = name.isNotBlank(), onClick = { onPick(Store.addNotebook(name)) })
                GhostPill("Back", pal) { creating = false; name = "" }
            }
            return@GlassSheet
        }
        @Composable
        fun row(label: String, id: String?, tint: Color, g: G = G.Folder, onClick: () -> Unit = { onPick(id) }) {
            val src = remember { MutableInteractionSource() }
            Row(
                Modifier.fillMaxWidth().pressScale(src).clip(RoundedCornerShape(14.dp))
                    .clickable(interactionSource = src, indication = null, onClick = onClick)
                    .padding(vertical = 12.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(g, tint, 21.dp)
                Spacer(Modifier.width(16.dp))
                Text(label, color = pal.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
            }
        }
        row("New folder", null, NotesBlue, G.Plus) { creating = true }
        row("No folder", null, pal.muted)
        Store.notebooks.forEach { row(it.name, it.id, folderColor(it)) }
    }
}
