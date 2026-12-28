package app.notes

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.hazeChild
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text

/** The design's glass: a translucent fill, a hairline border and a soft shadow. */
fun Modifier.glass(shape: Shape, pal: Pal, fill: Color = pal.glass, elevation: Dp = 14.dp): Modifier =
    this.shadow(elevation, shape, ambientColor = pal.shadow, spotColor = pal.shadow)
        .clip(shape)
        .background(fill, shape)
        .border(1.dp, pal.glassBorder, shape)

/** Like [glass], but the panel blurs whatever scrolls underneath it. [base] is the colour of the page below. */
fun Modifier.frosted(shape: Shape, pal: Pal, haze: dev.chrisbanes.haze.HazeState, elevation: Dp = 14.dp, base: Color = pal.screen, fill: Color = pal.glass): Modifier =
    this.shadow(elevation, shape, ambientColor = pal.shadow, spotColor = pal.shadow)
        .clip(shape)
        .hazeChild(
            state = haze,
            style = dev.chrisbanes.haze.HazeStyle(
                backgroundColor = base,
                tints = listOf(dev.chrisbanes.haze.HazeTint(fill.copy(alpha = fill.alpha * 0.75f))),
                blurRadius = 22.dp,
                noiseFactor = 0f,
            ),
        )
        .border(1.dp, pal.glassBorder, shape)

/** Press feedback from the design: everything shrinks to 94% while it is held. */
@Composable
fun Modifier.pressScale(source: InteractionSource, to: Float = 0.94f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) to else 1f, tween(180), label = "press")
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

/** A 44 dp icon button with the design's per-icon press animation. */
@Composable
fun IconBtn(g: G, tint: Color, size: Dp = 24.dp, filled: Boolean = false, label: String = spokenName(g), onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier.size(44.dp).pressScale(source).clip(RoundedCornerShape(22.dp))
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Glyph(g, tint, size, pressed, filled) }
}

/** What a screen reader says for an icon-only button. */
private fun spokenName(g: G): String = when (g) {
    G.Cal -> "Calendar"
    G.ChevL -> "Previous"
    G.ChevR -> "Next"
    G.Clip -> "Attach"
    G.Gear -> "Settings"
    G.Trash -> "Delete"
    else -> g.name
}

/** The small pill button used on cards: Sync now, Restore, Import. */
@Composable
fun SmallPill(text: String, pal: Pal, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.pressScale(source).height(44.dp).clip(RoundedCornerShape(22.dp)).background(pal.btn)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = pal.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
}


/** Layers drawn above the whole app. The app underneath blurs while any of them is open. */
object Overlay {
    val layers = androidx.compose.runtime.mutableStateMapOf<Int, @Composable () -> Unit>()
    val blurState = androidx.compose.runtime.mutableIntStateOf(0)
    /** How many of the blurring layers want only a light blur. */
    val softState = androidx.compose.runtime.mutableIntStateOf(0)
    /** The layers that are open and want a blur behind them, by id. */
    val open = androidx.compose.runtime.mutableStateMapOf<Int, Boolean>()
    var nextId = 0
}

/** Draws the layers, newest on top. A sheet opened from a menu blurs that menu too, not just the app below. */
@Composable
fun OverlayHost() {
    val top = Overlay.open.keys.maxOrNull() ?: -1
    Overlay.layers.keys.sorted().forEach { id ->
        androidx.compose.runtime.key(id) {
            val r by androidx.compose.animation.core.animateDpAsState(if (id < top) 24.dp else 0.dp, tween(240), label = "layerBlur")
            Box(Modifier.fillMaxSize().blur(r)) { Overlay.layers[id]?.invoke() }
        }
    }
}

/**
 * The card behind every small menu. It starts at [min] wide, grows to fit its longest line, and stops short of the
 * screen edges, where long lines wrap instead. Too tall for [maxHeight], it scrolls below the fixed [header].
 */
@Composable
fun PopupCard(pal: Pal, min: Dp, maxHeight: Dp, padding: PaddingValues, header: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val max = (LocalConfiguration.current.screenWidthDp.dp - 28.dp).coerceAtLeast(min)
    Column(
        Modifier.glass(RoundedCornerShape(26.dp), pal, fill = pal.glassMenu)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .animateContentSize(tween(200))
            .widthIn(min = min, max = max).width(IntrinsicSize.Max).heightIn(max = maxHeight).padding(padding),
    ) {
        header?.invoke()
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()), content = content)
    }
}

/** Draws [content] in the overlay host so the app behind it can blur. [blur] says whether it should. */
@Composable
fun OverlayLayer(blur: Boolean = true, soft: Boolean = false, content: @Composable () -> Unit) {
    val id = remember { Overlay.nextId++ }
    val body = remember { androidx.compose.runtime.mutableStateOf<@Composable () -> Unit>({}) }
    androidx.compose.runtime.SideEffect { body.value = content }
    androidx.compose.runtime.DisposableEffect(Unit) {
        Overlay.layers[id] = { body.value() }
        onDispose { Overlay.layers.remove(id) }
    }
    androidx.compose.runtime.DisposableEffect(blur) {
        if (blur) { Overlay.open[id] = true; Overlay.blurState.intValue++; if (soft) Overlay.softState.intValue++ }
        onDispose { if (blur) { Overlay.open.remove(id); Overlay.blurState.intValue--; if (soft) Overlay.softState.intValue-- } }
    }
}
