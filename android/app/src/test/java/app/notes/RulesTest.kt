package app.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The same cases as mac/checks/main.swift, so the two apps cannot drift apart. */
class RulesTest {
    private fun see(want: String, md: String) = assertEquals(want, plainPreview(md))
    private fun urls(md: String) = parseMd(md).flatMap { inlineSpans(md, it) }.mapNotNull { it.url }

    @Test fun shown() {
        see("example.com/share/r/1/", "[https://www.example.com/share/r/1/](https://www.example.com/share/r/1/)")
        see("both bold it a_b_c", "***both*** __bold__ _it_ a_b_c")
        see("x and y", "**x** and *y*")
        see("bold code", "**bold `code`**")
        see("2 * 3 * 4", "2 * 3 * 4")
        see("*not*", "\\*not\\*")
        see("Deep", "#### Deep")
        see("nested", "> > nested")
        see("A photo", "![A photo](https://example.com/p.jpg)")
        see("Item   Qty\nRice   2", "| Item | Qty |\n|---|--:|\n| **Rice** | 2 |")
        see("a | b", "a | b")
        see("example.com/?a==b&c=**d", "https://example.com/?a==b&c=**d")
    }
    @Test fun links() {
        assertEquals(listOf("https://en.wikipedia.org/wiki/A_(b)"), urls("(see https://en.wikipedia.org/wiki/A_(b))."))
        assertEquals(listOf("https://en.wikipedia.org/wiki/A_(b)"), urls("[a](https://en.wikipedia.org/wiki/A_(b))"))
        assertEquals(listOf("https://www.a.com"), urls("go to www.a.com, now"))
        assertEquals(listOf("https://a.com/?x=MTI=="), urls("https://a.com/?x=MTI=="))
        assertEquals(listOf("https://a.com"), urls("==https://a.com=="))
        assertEquals(listOf("https://a.com"), urls("<https://a.com>"))
        assertEquals(emptyList<String>(), urls("`https://a.com` me@www.a.com"))
        assertEquals(listOf("https://a.com/1", "https://a.com/2"), cardLinks("https://a.com/1\ntext https://a.com/3\n- [two](https://a.com/2)\nhttps://a.com/1"))
        assertEquals(false, canOpen("javascript:alert(1)"))
        assertNull(firstUrl("nothing here"))
    }
    @Test fun toggles() {
        assertEquals("**x**", toggleInline(Ed("***x***", 3, 4), Inline.Italic).text)
        assertEquals("*x*", toggleInline(Ed("***x***", 4), Inline.Bold).text)
        assertEquals("x", toggleInline(Ed("_x_", 1), Inline.Italic).text)
        assertEquals(setOf(Inline.Bold, Inline.Italic), activeInline(Ed("***x***", 4)))
    }
    @Test fun pads() {
        val t = "|a|bb|\n|-|-|\n|ccc|d|"
        assertEquals(mapOf(1 to 2, 17 to 1), tablePads(t, parseMd(t)))
    }
    @Test fun pages() {
        val html = "<title>x</title><meta property=\"og:title\" content=\"Tom &amp; Jerry&#39;s\"><meta content='https://a.com/p.jpg' property='og:image'>"
        assertEquals(PageInfo("Tom & Jerry's", "", "https://a.com/p.jpg"), parsePage(html, "https://a.com/x"))
        assertEquals(PageInfo("", "", ""), parsePage("<title>Log in to Facebook</title>", "https://www.facebook.com/x"))
        assertEquals("", parsePage("<title>Facebook</title>", "https://www.facebook.com/share/r/1/").title)
    }
}
