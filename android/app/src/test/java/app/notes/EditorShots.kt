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
import androidx.compose.ui.Modifier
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
}
