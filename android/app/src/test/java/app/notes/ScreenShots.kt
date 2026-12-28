package app.notes

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.LifecycleRegistry
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

/** Whole screens with sample notes. */
class ScreenShots {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6_PRO, theme = "android:Theme.Material.Light.NoActionBar")

    private val blob = "0123456789abcdef01234567"
    private val now = System.currentTimeMillis()
    private fun note(id: String, title: String, body: String, paper: Int, nb: String? = null, label: Int = 0, days: Int = 0, fav: Boolean = false, quick: Boolean = false) =
        Note(id, title, body, nb, label, paper, fav, quick, null, now, now - days * 86_400_000L)

    private fun sample() {
        val file = Attachment("a1", "n2", blob, "Budget 2027.xlsx", "application/vnd.ms-excel", 48_213, 0, 0, 0, "xlsx", now)
        val pic = Attachment("a2", "n2", "fedcba9876543210fedcba98", "Living room.jpg", "image/webp", 480_213, 0, 1600, 900, "webp", now)
        Store.show(
            listOf(
                note("n1", "Weekend plan", "- [x] Milk\n- [ ] Bread\n- [ ] Call Mum", 1, fav = true, label = 2),
                note("n2", "Flat viewing", "Two bedrooms, quiet street.\n![Living room.jpg](${pic.file})\n[Budget 2027.xlsx](${file.file})\nhttps://www.example.com/flats/12\nAsk about parking.", 0, days = 1),
                note("n3", "", "Remember the **charger**", 2, quick = true, days = 3), note("n4", "Recipes", "| Item | Qty |\n|---|---|\n| Rice | 2 |", 4, days = 40, label = 4),
            ),
            listOf(Notebook("b1", "Work", false, 1), Notebook("b2", "Banking", true, 3)), listOf(file, pic),
        )
    }

    private val back = object : OnBackPressedDispatcherOwner {
        override val lifecycle = LifecycleRegistry(this)
        override val onBackPressedDispatcher = OnBackPressedDispatcher()
    }
    private val results = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {}
        }
    }

    private fun shot(dark: Boolean, content: @Composable (Pal) -> Unit) {
        sample()
        val pal = if (dark) DarkPal else LightPal
        paparazzi.snapshot {
            CompositionLocalProvider(LocalPal provides pal, androidx.compose.material3.LocalContentColor provides pal.text, LocalOnBackPressedDispatcherOwner provides back, LocalActivityResultRegistryOwner provides results) {
                Box(Modifier.fillMaxSize().background(pal.screen)) { content(pal) }
            }
        }
    }

    @Test fun homeLight() = shot(false) { Home({}, {}, {}, {}) }
    @Test fun homeDark() = shot(true) { Home({}, {}, {}, {}) }
    /** Every tile layout with a picture: the folded corner must stay on top. */
    @Test fun tiles() = shot(false) { p ->
        Column(Modifier.padding(24.dp)) {
            ViewMode.entries.forEach { view -> NoteTile(Store.get("n2")!!, p, "tiles", 0, view) {} }
        }
    }
    @Test fun settings() = shot(false) { SettingsScreen {} }
    @Test fun media() = shot(false) {
        Box(Modifier.fillMaxSize().background(PaperColors[0]).padding(20.dp)) {
            MarkdownBody(TextFieldValue(Store.get("n2")!!.body), { _, _ -> }, Modifier.fillMaxWidth(), "", media = MediaHost("n2", false) {})
        }
    }
    @Test fun datePicker() = shot(false) { p -> Column(Modifier.padding(16.dp)) { CalendarPicker(now + 3 * 86_400_000L, p) { _, _, _ -> }; TimePicker(now, p) { _, _ -> } } }
    @Test fun datePickerDark24() { Dates.h24 = true; try { shot(true) { p -> Column(Modifier.padding(16.dp)) { CalendarPicker(now, p) { _, _, _ -> }; TimePicker(now, p) { _, _ -> } } } } finally { Dates.h24 = false } }
    @Test fun reminderEditor() = shot(false) { p -> Box(Modifier.padding(20.dp)) { ReminderEditor(p, Reminder(title = "Pay the rent"), false, {}, {}, {}) } }
}
