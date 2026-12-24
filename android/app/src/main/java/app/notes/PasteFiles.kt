package app.notes

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.net.Uri
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.compose.ui.text.AnnotatedString
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat

/** Whether a clip says it holds a picture or file. Reading only the description shows no "pasted from" message. */
fun holdsFiles(d: ClipDescription?): Boolean =
    d != null && (0 until d.mimeTypeCount).any { !d.getMimeType(it).startsWith("text/") }

/** The pictures and files in a clip. An ordinary text copy gives none, so it is pasted as text. */
fun filesOn(clip: ClipData?): List<Uri> {
    if (clip == null) return emptyList()
    val files = holdsFiles(clip.description)
    return (0 until clip.itemCount).mapNotNull { i ->
        val item = clip.getItemAt(i)
        item.uri?.takeIf { it.scheme == "content" && (files || item.text.isNullOrBlank()) }
    }
}

/** The clipboard as the note's text field sees it: a copied file also counts as something to paste, and goes to [onFiles]. */
class FileClipboard(
    private val base: ClipboardManager,
    private val describe: () -> ClipDescription?,
    private val read: () -> ClipData?,
    private val onFiles: (List<Uri>) -> Unit,
) : ClipboardManager by base {
    override fun hasText(): Boolean = base.hasText() || holdsFiles(describe())
    override fun getText(): AnnotatedString? {
        val files = filesOn(read())
        if (files.isEmpty()) return base.getText()
        onFiles(files)
        return null
    }
}

/** Offers pictures and PDFs to the keyboard, whose own clipboard and GIF panels hand files over this way. */
@OptIn(ExperimentalComposeUiApi::class)
private class KeyboardFiles(private val onFiles: (List<Uri>) -> Unit) : PlatformTextInputInterceptor {
    // The right to read a file lasts as long as this object is kept.
    private val held = ArrayDeque<InputContentInfoCompat>()

    override suspend fun interceptStartInputMethod(request: PlatformTextInputMethodRequest, nextHandler: PlatformTextInputSession): Nothing {
        nextHandler.startInputMethod(object : PlatformTextInputMethodRequest {
            override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
                val real = request.createInputConnection(outAttributes)
                EditorInfoCompat.setContentMimeTypes(outAttributes, arrayOf("image/*", "application/pdf"))
                @Suppress("DEPRECATION")
                return InputConnectionCompat.createWrapper(real, outAttributes) { info, flags, _ ->
                    val ok = flags and InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION == 0 ||
                        runCatching { info.requestPermission() }.isSuccess
                    if (ok) {
                        held.addLast(info)
                        if (held.size > 20) held.removeFirst()
                        onFiles(listOf(info.contentUri))
                    }
                    ok
                }
            }
        })
    }
}

/** Lets the text field in [content] take pasted pictures and files, from the Paste menu, a keyboard or Ctrl+V. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FilePaste(onFiles: (List<Uri>) -> Unit, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val base = LocalClipboardManager.current
    val now by rememberUpdatedState(onFiles)
    val clipboard = remember(base, ctx) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        FileClipboard(base, { cm?.primaryClipDescription }, { cm?.primaryClip }) { now(it) }
    }
    val keyboard = remember { KeyboardFiles { now(it) } }
    CompositionLocalProvider(LocalClipboardManager provides clipboard) {
        InterceptPlatformTextInput(keyboard, content)
    }
}
