package app.notes

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareTest {
    private val url = "https://www.example.com/share/r/abc123/"
    private val link = "[example.com/share/r/abc123]($url)"

    @Test fun typedTitleWins() = assertEquals("Motion ideas" to link, composeShare(url, "Page name", " Motion ideas "))
    @Test fun subjectIsNext() = assertEquals("Page name" to link, composeShare(url, "Page name", ""))
    @Test fun linkAlone() = assertEquals("Link from example.com" to link, composeShare(url, "", ""))
    @Test fun wordsBesideTheLinkAreKept() = assertEquals("Mine" to "Look at this\n\n$link", composeShare("Look at this $url", "", "Mine"))
    @Test fun wordsBecomeTheTitle() = assertEquals("Look at this" to link, composeShare("Look at this $url", "", ""))
    @Test fun plainText() = assertEquals("Mine" to "Just some words", composeShare("Just some words", "", "Mine"))
    @Test fun bracketsInTheAddress() =
        assertEquals("[en.wikipedia.org/wiki/A_(b)](https://en.wikipedia.org/wiki/A_%28b%29)", composeShare("https://en.wikipedia.org/wiki/A_(b)", "", "x").second)
}
