package app.notes

import android.annotation.SuppressLint
import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import java.util.function.Consumer

/**
 * The blur behind the pop-ups that open over other apps and the home screen: share, quick note, quick reminder, snooze.
 *
 * Android's own window blur comes first. Samsung phones report it as switched off for good, even though One UI
 * blurs its own panels, so there the blur is asked for through Samsung's own View call instead.
 * When neither works (battery saver, "reduce transparency"), [on] is false and the pop-ups turn solid.
 */
object Backdrop {
    var on by mutableStateOf(false)
        internal set

    /** The panel colour. Mostly solid even over a blur, so the words on it always read clearly. */
    fun panel(pal: Pal): Color =
        if (pal.dark) Color(0xFF161A21).copy(alpha = if (on) 0.88f else 1f) else Color.White.copy(alpha = if (on) 0.88f else 1f)

    /** Laid over everything behind the panel. Darker when there is no blur to set the panel apart. */
    fun scrim(): Color = Color.Black.copy(alpha = if (on) 0.2f else 0.6f)
}

/** Blurs what is behind this see-through activity. Call it after setContent, which clears the content view. */
internal fun ComponentActivity.blurBehind() {
    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
    val p = window.attributes
    p.blurBehindRadius = 100
    window.attributes = p
    findViewById<ViewGroup>(android.R.id.content).addView(
        BackdropView(this), 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
    )
}

/** Fills the window behind the pop-up. It draws nothing itself; on Samsung phones it carries the blur. */
@SuppressLint("ViewConstructor")
private class BackdropView(private val activity: ComponentActivity) : View(activity) {
    private val listener = Consumer<Boolean> { refresh(it) }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refresh(activity.windowManager.isCrossWindowBlurEnabled)
        activity.windowManager.addCrossWindowBlurEnabledListener(activity.mainExecutor, listener)
    }

    override fun onDetachedFromWindow() {
        activity.windowManager.removeCrossWindowBlurEnabledListener(listener)
        super.onDetachedFromWindow()
    }

    private fun refresh(standard: Boolean) {
        if (!isAttachedToWindow) return
        Backdrop.on = standard || (blurAllowed(activity) && SamsungBlur.apply(this, 150))
    }
}

/** Samsung stops blurring in battery saver and when "Reduce transparency and blur" is on. */
private fun blurAllowed(ctx: Context): Boolean {
    if (ctx.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true) return false
    val key = "accessibility_reduce_transparency"
    fun set(read: () -> Int) = runCatching(read).getOrDefault(0) == 1
    return !set { Settings.System.getInt(ctx.contentResolver, key, 0) } && !set { Settings.Secure.getInt(ctx.contentResolver, key, 0) }
}

/** One UI's blur, found by name because it is not in the public Android SDK. Any miss simply returns false. */
private object SamsungBlur {
    private const val WINDOW = 0 // SemBlurInfo.BLUR_MODE_WINDOW: blur whatever is behind this window

    fun apply(view: View, radius: Int): Boolean = try {
        val int = Int::class.javaPrimitiveType!!
        val info = Class.forName("android.view.SemBlurInfo")
        val builder = Class.forName("android.view.SemBlurInfo\$Builder").getConstructor(int).newInstance(WINDOW)
        call(builder, "setRadius", int, radius)
        call(builder, "setBackgroundColor", int, 0)
        call(view, "semSetBlurInfo", info, builder.javaClass.getMethod("build").invoke(builder))
        true
    } catch (e: Throwable) {
        Log.i("NotesBlur", "Samsung blur is not available: $e")
        false
    }

    /** Newer One UI versions put "hidden_" before these names. */
    private fun call(target: Any, name: String, type: Class<*>, arg: Any?) {
        val m = try { target.javaClass.getMethod("hidden_$name", type) } catch (_: NoSuchMethodException) { target.javaClass.getMethod(name, type) }
        m.invoke(target, arg)
    }
}
