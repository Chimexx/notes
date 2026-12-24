package app.notes

import android.content.ClipData
import android.content.ClipDescription
import android.net.Uri
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString
import app.cash.paparazzi.Paparazzi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** What pasting does with a picture, a file, some text, and a mix. Paparazzi supplies the real Android classes. */
class PasteTest {
    @get:Rule val paparazzi = Paparazzi()

    private val pic = Uri.parse("content://media/external/images/7")
    private class Plain(val s: String?) : ClipboardManager {
        override fun setText(annotatedString: AnnotatedString) {}
        override fun getText() = s?.let { AnnotatedString(it) }
        override fun hasText() = s != null
    }
    private fun clip(vararg mime: String, item: ClipData.Item) = ClipData(ClipDescription("", arrayOf(*mime)), item)

    @Test fun picture() {
        val c = clip("image/png", item = ClipData.Item(pic)); var got = emptyList<Uri>()
        val b = FileClipboard(Plain(null), { c.description }, { c }) { got = it }
        assertTrue(b.hasText()); assertNull(b.getText()); assertEquals(listOf(pic), got)
    }

    @Test fun text() {
        val c = clip("text/plain", item = ClipData.Item("hello")); var got = emptyList<Uri>()
        val b = FileClipboard(Plain("hello"), { c.description }, { c }) { got = it }
        assertEquals("hello", b.getText()?.text); assertTrue(got.isEmpty())
    }

    @Test fun kinds() {
        assertEquals(listOf(pic), filesOn(clip("text/html", "image/jpeg", item = ClipData.Item("alt", null, pic))))
        assertEquals(listOf(pic), filesOn(clip("text/plain", "text/uri-list", item = ClipData.Item(pic))))   // a .txt file
        assertTrue(filesOn(clip("text/uri-list", item = ClipData.Item(Uri.parse("https://example.com")))).isEmpty())
        assertTrue(filesOn(null).isEmpty()); assertFalse(holdsFiles(null))
    }
}
