package app.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

/** Renders the editor with a sample note, so its look can be checked without a phone. */
class EditorShots {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, theme = "android:Theme.Material.Light.NoActionBar")

    private val sample = """
        # Weekend plan
        Pick up **groceries** and call *Mum* before noon. ==Don't forget== the `receipts`.
        ## Shopping
        - [x] Milk
        - [ ] Bread, and a long item that wraps onto a second line to check that the text hangs beside its box
          - [ ] Brown rice
        - Eggs
          - Free range
        1. Book the car
        2. Fill the tank
        > Little by little, one travels far.
        ```kotlin
        fun main() = println("hi")
        ```
        ---
        Back to <u>normal</u> text with ~~old~~ new ideas and a [link](https://example.com).
    """.trimIndent()

    private fun shot(dark: Boolean, panel: Boolean) {
        val ink = if (dark) DarkInk else CardInk
        val paper = editorPaper(1, dark)
        val v = TextFieldValue(sample, TextRange(sample.length))
        paparazzi.snapshot {
            Column(Modifier.fillMaxSize().background(paper).padding(top = 24.dp)) {
                Box(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                    MarkdownBody(v, { _, _ -> }, Modifier.fillMaxWidth(), "Start writing", ink = ink)
                }
                Box(Modifier.padding(12.dp)) {
                    FormatBar(
                        value = v, ink = ink, onChange = {}, canUndo = true, canRedo = false, onUndo = {}, onRedo = {},
                        barStyle = Modifier.fillMaxWidth().background(if (dark) Color(0xEB24282F) else Color(0xE6FFFFFF), RoundedCornerShape(28.dp)).padding(horizontal = 4.dp, vertical = 5.dp),
                        panelStyle = Modifier.fillMaxWidth().background(if (dark) Color(0xEB24282F) else Color(0xE6FFFFFF), RoundedCornerShape(24.dp)),
                        onImage = {}, startOpen = panel,
                    )
                }
            }
        }
    }

    @Test fun light() = shot(dark = false, panel = false)
    @Test fun dark() = shot(dark = true, panel = false)
    @Test fun panel() = shot(dark = false, panel = true)

    /** The editor's three-dot menu with long folder names: the card grows, and very long names wrap. */
    private fun menu(dark: Boolean) {
        val pal = if (dark) DarkPal else LightPal
        formatInk = if (dark) DarkInk else CardInk
        paparazzi.snapshot {
            Box(Modifier.fillMaxSize().background(editorPaper(1, dark)).padding(10.dp), contentAlignment = Alignment.TopEnd) {
                PopupCard(pal, min = 264.dp, maxHeight = 500.dp, padding = PaddingValues(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
                    header = { Text("Move to folder", color = pal.muted, modifier = Modifier.padding(vertical = 12.dp)) }) {
                    PopupItem("No folder") {}
                    PopupItem("Pin checklist to home screen") {}
                    PopupItem("Kitchen renovation quotes and receipts for the landlord, 2026") {}
                    repeat(9) { PopupItem("Folder ${it + 1}") {} }
                }
            }
        }
    }

    /** The share pop-up over a busy page. This phone-less render has no blur, so it shows the solid fallback. */
    private fun share(dark: Boolean) {
        val pal = if (dark) DarkPal else LightPal
        val back = object : androidx.activity.OnBackPressedDispatcherOwner {
            override val lifecycle = androidx.lifecycle.LifecycleRegistry(this)
            override val onBackPressedDispatcher = androidx.activity.OnBackPressedDispatcher()
        }
        paparazzi.snapshot {
            CompositionLocalProvider(LocalPal provides pal, androidx.activity.compose.LocalOnBackPressedDispatcherOwner provides back) {
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    Text((sample + "\n").repeat(3), color = Color.Black)
                    ShareSheet("https://example.com/article", "An article worth keeping for later", emptyList(), startShown = true) {}
                }
            }
        }
    }

    @Test fun menuLight() = menu(false)
    @Test fun menuDark() = menu(true)
    @Test fun shareLight() = share(false)
    @Test fun shareDark() = share(true)

    /** A note that was just opened: the cursor sits at the start, on the link, and no marks may show. */
    @Test fun openedLink() {
        val body = composeShare("https://www.example.com/share/r/abc123/", "", "Motion ideas").second + "\n\nSee www.example.org/a_b_c, or [https://www.example.com/old/](https://www.example.com/old/)\n\n**Bold**, ***both***, __bold__ and _italic_ at once\n#### Small heading\n> > Nested quote\n![A photo](https://example.com/p.jpg) beside text\n\n| Item | Qty | Price |\n|---|:-:|--:|\n| Rice | 2 | 9,500 |\n| **Palm oil** | 1 | 4,200 |\n\nAfter the table"
        paparazzi.snapshot {
            Box(Modifier.fillMaxSize().background(editorPaper(1, true)).padding(20.dp)) {
                Column { MarkdownBody(TextFieldValue(body), { _, _ -> }, Modifier.fillMaxWidth(), "Start writing", ink = DarkInk, media = MediaHost("n1", false) {}) }
            }
        }
    }
}
