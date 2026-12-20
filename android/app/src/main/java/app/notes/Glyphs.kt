package app.notes

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How an icon moves while it is pressed (the design's hover and press animations). */
enum class Move { None, Rotate, ShiftX, ShiftY }

/**
 * The outline icons from the design, on a 24 x 24 grid with a 1.8 stroke.
 * [part] is a piece that moves on its own: the trash lid or the lock shackle.
 */
enum class G(val d: String, val move: Move = Move.None, val amount: Float = 0f, val part: String? = null, val stroke: Float = 1.8f) {
    Menu("M 4 6 h 16 M 4 12 h 16 M 4 18 h 16"),
    Search("M 18.5 11 a 7.5 7.5 0 1 1 -15 0 a 7.5 7.5 0 1 1 15 0 z M 16.6 16.6 l 3 3"),
    Pen("M 4 20 l 1 -4.5 L 16.5 4 a 2.1 2.1 0 0 1 3 3 L 8 18.5 z", Move.Rotate, -12f),
    Back("M 15 5 l -7 7 l 7 7", Move.ShiftX, -3f),
    Clip("M 20 11.5 l -8 8 a 5 5 0 0 1 -7 -7 l 8.5 -8.5 a 3.4 3.4 0 0 1 4.8 4.8 L 10 17 a 1.7 1.7 0 0 1 -2.4 -2.4 l 7.4 -7.4", Move.Rotate, 10f),
    More("M 12 5 v 0.01 M 12 12 v 0.01 M 12 19 v 0.01", stroke = 3.0f),
    Close("M 6 6 l 12 12 M 18 6 L 6 18"),
    Check("M 8 4 h 8 a 4 4 0 0 1 4 4 v 8 a 4 4 0 0 1 -4 4 h -8 a 4 4 0 0 1 -4 -4 v -8 a 4 4 0 0 1 4 -4 z M 8 12.2 l 3 3 l 5 -6"),
    List("M 9 6 h 11 M 9 12 h 11 M 9 18 h 11 M 4.5 6 v 0.01 M 4.5 12 v 0.01 M 4.5 18 v 0.01"),
    Image("M 6.0 4.5 h 12.0 a 2.5 2.5 0 0 1 2.5 2.5 v 10.0 a 2.5 2.5 0 0 1 -2.5 2.5 h -12.0 a 2.5 2.5 0 0 1 -2.5 -2.5 v -10.0 a 2.5 2.5 0 0 1 2.5 -2.5 z M 10.7 10 a 1.7 1.7 0 1 1 -3.4 0 a 1.7 1.7 0 1 1 3.4 0 z M 4 17 l 5 -4 l 3.5 3 l 3 -2.5 l 5 4"),
    Undo("M 8 5 L 4 9 l 4 4 M 4 9 h 10 a 6 6 0 0 1 0 12 h -3"),
    Redo("M 16 5 l 4 4 l -4 4 M 20 9 H 10 a 6 6 0 0 0 0 12 h 3"),
    Star("M 12 3.5 l 2.6 5.4 l 5.9 0.8 l -4.3 4.1 l 1 5.9 L 12 16.9 l -5.2 2.8 l 1 -5.9 L 3.5 9.7 l 5.9 -0.8 z"),
    Lock("M 7.5 10.5 h 9.0 a 2.5 2.5 0 0 1 2.5 2.5 v 5.0 a 2.5 2.5 0 0 1 -2.5 2.5 h -9.0 a 2.5 2.5 0 0 1 -2.5 -2.5 v -5.0 a 2.5 2.5 0 0 1 2.5 -2.5 z M 12 14.5 v 2", part = "M 8 10.5 V 8 a 4 4 0 0 1 8 0 v 2.5"),
    Trash("M 6 7 l 1 13 h 10 l 1 -13 M 10 11 v 5 M 14 11 v 5", part = "M 4 7 h 16 M 9 7 V 4.5 h 6 V 7"),
    Bolt("M 13 3 L 5 13.5 h 6 L 10 21 l 8.5 -11 H 12.5 z"),
    Note("M 7.5 3.5 h 9.0 a 2.5 2.5 0 0 1 2.5 2.5 v 12.0 a 2.5 2.5 0 0 1 -2.5 2.5 h -9.0 a 2.5 2.5 0 0 1 -2.5 -2.5 v -12.0 a 2.5 2.5 0 0 1 2.5 -2.5 z M 9 8.5 h 6 M 9 12 h 6 M 9 15.5 h 3"),
    Sync("M 20 11 a 8 8 0 0 0 -14.5 -3.5 L 4 9 M 4 4 v 5 h 5 M 4 13 a 8 8 0 0 0 14.5 3.5 L 20 15 M 20 20 v -5 h -5"),
    Gear("M 10.14 4.53 L 10.44 2.12 L 13.56 2.12 L 13.86 4.53 L 15.97 5.4 L 17.88 3.91 L 20.09 6.12 L 18.6 8.03 L 19.47 10.14 L 21.88 10.44 L 21.88 13.56 L 19.47 13.86 L 18.6 15.97 L 20.09 17.88 L 17.88 20.09 L 15.97 18.6 L 13.86 19.47 L 13.56 21.88 L 10.44 21.88 L 10.14 19.47 L 8.03 18.6 L 6.12 20.09 L 3.91 17.88 L 5.4 15.97 L 4.53 13.86 L 2.12 13.56 L 2.12 10.44 L 4.53 10.14 L 5.4 8.03 L 3.91 6.12 L 6.12 3.91 L 8.03 5.4 Z M 15.2 12 C 15.2 13.77 13.77 15.2 12 15.2 C 10.23 15.2 8.8 13.77 8.8 12 C 8.8 10.23 10.23 8.8 12 8.8 C 13.77 8.8 15.2 10.23 15.2 12 Z", Move.Rotate, 60f),
    Up("M 12 16 V 4.5 M 7.5 9 L 12 4.5 L 16.5 9 M 5 20 h 14", Move.ShiftY, -2f),
    Down("M 12 4 v 11 M 7.5 11 l 4.5 4.5 L 16.5 11 M 5 20 h 14", Move.ShiftY, 2f),
    Clock("M 20.5 12 a 8.5 8.5 0 1 1 -17.0 0 a 8.5 8.5 0 1 1 17.0 0 z M 12 7 v 5.5 l 3.5 2"),
    Code("M 8 7 l -5 5 l 5 5 M 16 7 l 5 5 l -5 5 M 14 4 l -4 16"),
    NumList("M 10 6 L 20 6 M 10 12 L 20 12 M 10 18 L 20 18 M 4.2 4.6 L 5.6 3.8 L 5.6 8.2 M 3.9 10.6 C 4.3 9.7 6.3 9.7 6.4 10.9 C 6.5 11.9 4.3 12.6 3.9 13.9 L 6.6 13.9 M 3.9 16.3 C 4.5 15.4 6.4 15.6 6.3 16.8 C 6.2 17.6 5.3 17.8 4.9 17.8 C 5.5 17.8 6.6 18.1 6.5 19.2 C 6.3 20.4 4.4 20.4 3.9 19.5", stroke = 1.6f),
    Highlight("M 14.5 4 L 20 9.5 L 11.5 18 L 6 12.5 Z M 6 12.5 L 4.2 17.8 L 6.2 19.8 L 11.5 18 M 4 22 L 20 22"),
    Indent("M 11 6 L 20 6 M 11 12 L 20 12 M 11 18 L 20 18 M 4 8.5 L 7.5 12 L 4 15.5"),
    Outdent("M 11 6 L 20 6 M 11 12 L 20 12 M 11 18 L 20 18 M 7.5 8.5 L 4 12 L 7.5 15.5"),
    Divider("M 5 4 L 5 8 L 19 8 L 19 4 M 3 12 L 21 12 M 5 20 L 5 16 L 19 16 L 19 20"),
    Export("M 12 15 L 12 4 M 8 8 L 12 4 L 16 8 M 5 12 L 5 19 L 19 19 L 19 12"),
    Share("M 20.5 5.5 A 2.5 2.5 0 1 1 15.5 5.5 A 2.5 2.5 0 1 1 20.5 5.5 Z M 8.5 12 A 2.5 2.5 0 1 1 3.5 12 A 2.5 2.5 0 1 1 8.5 12 Z M 20.5 18.5 A 2.5 2.5 0 1 1 15.5 18.5 A 2.5 2.5 0 1 1 20.5 18.5 Z M 8.2 10.8 L 15.8 6.7 M 8.2 13.2 L 15.8 17.3"),
    MoveTo("M 3 7 L 3 18 C 3 18.55 3.45 19 4 19 L 20 19 C 20.55 19 21 18.55 21 18 L 21 9 C 21 8.45 20.55 8 20 8 L 11 8 L 9 5.5 L 4 5.5 C 3.45 5.5 3 6 3 6.5 Z M 9 13.5 L 15 13.5 M 13 11.5 L 15 13.5 L 13 15.5"),
    GridLarge("M 4 4 h 7 v 7 h -7 Z M 13 4 h 7 v 7 h -7 Z M 4 13 h 7 v 7 h -7 Z M 13 13 h 7 v 7 h -7 Z"),
    GridSmall("M 4 4 h 4 v 4 h -4 Z M 10 4 h 4 v 4 h -4 Z M 16 4 h 4 v 4 h -4 Z M 4 10 h 4 v 4 h -4 Z M 10 10 h 4 v 4 h -4 Z M 16 10 h 4 v 4 h -4 Z M 4 16 h 4 v 4 h -4 Z M 10 16 h 4 v 4 h -4 Z M 16 16 h 4 v 4 h -4 Z"),
    ListThumb("M 4 5 h 5 v 5 h -5 Z M 12 6.5 h 8 M 12 8.5 h 5 M 4 14 h 5 v 5 h -5 Z M 12 15.5 h 8 M 12 17.5 h 5"),
    ListCard("M 4 4 h 16 v 7 h -16 Z M 4 13 h 16 v 7 h -16 Z"),
    Plus("M 12 5 L 12 19 M 5 12 L 19 12"),
    Folder("M 3 7.5 C 3 6.4 3.9 5.5 5 5.5 L 9 5.5 L 11 8 L 19 8 C 20.1 8 21 8.9 21 10 L 21 17 C 21 18.1 20.1 19 19 19 L 5 19 C 3.9 19 3 18.1 3 17 Z"),
    Tag("M 3 12 V 4 a 1 1 0 0 1 1 -1 h 8 l 9 9 a 1.5 1.5 0 0 1 0 2 l -6 6 a 1.5 1.5 0 0 1 -2 0 z M 8 8 v 0.01"),
    Tick("M 5 12.5 L 9.5 17 L 19 7.5"),
    Bell("M 6 17 V 11 a 6 6 0 0 1 12 0 v 6 l 1.5 1.5 h -15 Z M 10 20.5 a 2 2 0 0 0 4 0", Move.Rotate, 12f),
    Cal("M 5 6 h 14 a 1 1 0 0 1 1 1 v 12 a 1 1 0 0 1 -1 1 h -14 a 1 1 0 0 1 -1 -1 v -12 a 1 1 0 0 1 1 -1 Z M 4 10 h 16 M 8 4 v 4 M 16 4 v 4"),
    Pin("M 9 4 h 6 l -1 6 l 3 3 h -10 l 3 -3 Z M 12 13 v 7"),
    Cycle("M 4 12 a 7 7 0 0 1 12.5 -4.3 M 17 4 v 4 h -4 M 20 12 a 7 7 0 0 1 -12.5 4.3 M 7 20 v -4 h 4"),
    ChevL("M 15 5 L 8 12 L 15 19"),
    ChevR("M 9 5 L 16 12 L 9 19"),
    Sparkle("M 12 3 L 13.8 10.2 L 21 12 L 13.8 13.8 L 12 21 L 10.2 13.8 L 3 12 L 10.2 10.2 Z"),
    SortLines("M 4 7 h 16 M 7 12 h 10 M 10 17 h 4"),
    Sort("M 7 5 L 7 19 M 3.5 15.5 L 7 19 L 10.5 15.5 M 17 19 L 17 5 M 13.5 8.5 L 17 5 L 20.5 8.5"),
    Phone("M 8 3 h 8 a 1.5 1.5 0 0 1 1.5 1.5 v 15 a 1.5 1.5 0 0 1 -1.5 1.5 h -8 a 1.5 1.5 0 0 1 -1.5 -1.5 v -15 a 1.5 1.5 0 0 1 1.5 -1.5 z M 11 18 h 2"),
    Laptop("M 5 6 h 14 a 1 1 0 0 1 1 1 v 8 a 1 1 0 0 1 -1 1 h -14 a 1 1 0 0 1 -1 -1 v -8 a 1 1 0 0 1 1 -1 z M 2.5 19 h 19");
}

/** [pressed] plays the press animation; [filled] fills the shape (used for a favorite star). */
@Composable
fun Glyph(g: G, color: Color, size: Dp = 24.dp, pressed: Boolean = false, filled: Boolean = false) {
    val main = remember(g) { PathParser().parsePathString(g.d).toPath() }
    val part = remember(g) { g.part?.let { PathParser().parsePathString(it).toPath() } }
    val p by animateFloatAsState(
        if (pressed) 1f else 0f,
        spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow),
        label = "glyph",
    )
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            val style = Stroke(width = g.stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val whole: DrawScope.() -> Unit = {
                if (filled) drawPath(main, color, style = Fill)
                drawPath(main, color, style = style)
                if (part != null) {
                    if (g == G.Trash) {
                        rotate(-14f * p, pivot = Offset(4f, 7f)) { translate(0f, -1f * p) { drawPath(part, color, style = style) } }
                    } else {
                        translate(0f, -1.5f * p) { drawPath(part, color, style = style) }
                    }
                }
            }
            when (g.move) {
                Move.Rotate -> rotate(g.amount * p, pivot = Offset(12f, 12f), block = whole)
                Move.ShiftX -> translate(g.amount * p, 0f, block = whole)
                Move.ShiftY -> translate(0f, g.amount * p, block = whole)
                Move.None -> whole()
            }
        }
    }
}
