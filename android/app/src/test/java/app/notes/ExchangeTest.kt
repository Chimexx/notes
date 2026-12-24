package app.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExchangeTest {
    private val b = "0123456789abcdef01234567"

    @Test fun roundTrip() {
        val d = NoteDoc("Rent: \"May\"", "Hello\n\n- [ ] one\n\n---\n\nend", listOf("home", "to do"), 1_766_000_000_000, 1_766_100_000_000, true, 3, 5, true, true)
        assertEquals(d.copy(tags = listOf("home", "to-do")), readDoc(writeDoc(d), "ignored"))
        // Going round twice changes nothing more.
        assertEquals(writeDoc(d), writeDoc(readDoc(writeDoc(d), "x")))
    }
    @Test fun bodyStartingWithHeadingSurvives() {
        val d = NoteDoc("Trip", "# Day one\ntext")
        assertEquals("# Day one\ntext", readDoc(writeDoc(d), "x").body)
    }
    @Test fun otherApps() {
        val o = readDoc("---\ntags: [work, \"big idea\"]\ndate: 2025-03-04\naliases:\n  - x\n---\nBody", "My file")
        assertEquals("My file", o.title); assertEquals(listOf("work", "big-idea"), o.tags); assertEquals("Body", o.body)
        assertEquals(parseWhen("2025-03-04"), o.created)
        assertEquals(NoteDoc("Head", "text"), readDoc("# Head\r\n\r\ntext\r\n", "f"))
        assertEquals("---\nnot properties at all\n---\nx", readDoc("---\nnot properties at all\n---\nx", "f").body)
        assertEquals("", readDoc("", "f").body)
    }
    @Test fun names() {
        assertEquals("a b c", safeFileName("a/b:c?")); assertEquals("Untitled", safeFileName("???"))
        val used = HashSet<String>()
        assertEquals(listOf("a.md", "A 2.md", "a 3.md"), listOf(freeName("a", ".md", used), freeName("A", ".md", used), freeName("a", ".md", used)))
        assertEquals("caf%C3%A9%20%281%29.png", encodePath("café (1).png"))
        assertEquals("café (1) 100%.png", decodePath("caf%C3%A9%20%281%29 100%.png"))
    }
    @Test fun linksOutAndIn() {
        val out = linkOut("x\n![p](att-$b.webp)\n[f](https://a.com)", mapOf(b to "My photo.webp"))
        assertEquals("x\n![p](attachments/My%20photo.webp)\n[f](https://a.com)", out)
        val r = localRefs(out).single()
        assertEquals("attachments/My photo.webp", r.path); assertEquals(true, r.image)
        val v = localRefs("![[Pasted image.png|200]] [[Other note]] [n](other.md) ![w](https://a.com/x.png) [d](../files/a.docx)")
        assertEquals(listOf("Pasted image.png", "../files/a.docx"), v.map { it.path })
        val files = listOf("Work/attachments/My photo.webp", "img/Pasted image.png", "files/a.docx")
        assertEquals(files[0], resolveRef("attachments/My photo.webp", "Work", files))
        assertEquals(files[1], resolveRef("Pasted image.png", "Work", files))
        assertEquals(files[2], resolveRef("../files/a.docx", "Work", files))
        assertNull(resolveRef("none.png", "", files))
    }
    @Test fun mediaInText() {
        val m = "![p](att-$b.webp)"
        assertEquals("a\n$m\n", insertMedia(Ed("a", 1), m).text)
        assertEquals("$m\n", insertMedia(Ed("", 0), m).text)
        assertEquals("a\n$m\nb", insertMedia(Ed("a\nb", 1), m).text)
        assertEquals("a\nb", removeMedia("a\n$m\nb", b))
        assertEquals(setOf(b), blobsIn("a\n$m"))
        assertEquals("a\nb", plainPreview("a\n$m\nb"))
        assertEquals("a\n\uD83D\uDCCE f.pdf", plainPreview("a\n[f.pdf](att-$b.pdf)"))
        // Backspace right after a picture takes the whole picture, and typing beside it starts a new line.
        val t = "a\n$m\nb"
        val end = 2 + m.length
        assertEquals("a\n\nb", mdInput(Ed(t, end), Ed(t.removeRange(end - 1, end), end - 1)).text)
        assertEquals("a\n$m\nz\nb", mdInput(Ed(t, end), Ed(t.substring(0, end) + "z" + t.substring(end), end + 1)).text)
        assertEquals(t, mdInput(Ed(t, end + 1), Ed(t.removeRange(end, end + 1), end)).text)
    }
    @Test fun missingFiles() {
        assertEquals(Gone.Delete, planGone(trashed = true, blank = false, missing = 1, synced = 20))
        assertEquals(Gone.Trash, planGone(trashed = false, blank = false, missing = 1, synced = 20))
        assertEquals(Gone.Reupload, planGone(trashed = false, blank = false, missing = 15, synced = 20))
    }
}
