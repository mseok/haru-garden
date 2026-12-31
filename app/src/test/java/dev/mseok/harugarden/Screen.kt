package dev.mseok.harugarden

import android.content.Context
import android.os.PowerManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import dev.mseok.harugarden.data.Db
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Store
import dev.mseok.harugarden.data.clock
import java.io.File
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlarmManager

/** Ends what a store still does in the background before its database is closed. */
fun shut(store: Store, db: Db) = runBlocking { store.refreshes.coroutineContext.job.cancelAndJoin(); db.close() }

const val PHONE = "ko-rKR-w411dp-h866dp-port-420dpi"
const val SMALL = "ko-rKR-w360dp-h640dp-port-320dpi"
const val SIDEWAYS = "ko-rKR-w866dp-h411dp-land-420dpi"
const val NIGHT = "ko-rKR-w411dp-h866dp-port-night-420dpi"

/** 2 January 2027, a Saturday: the last day in demo.json is the one before. */
val DEMO_DAY: LocalDateTime = LocalDateTime.of(2027, 1, 2, 9, 10)

/**
 * The real app on a pretend phone, with the garden from demo.json (75 days old; none when [demo] is off).
 * [tap] works like a finger, [shot] writes what is on the screen, sheets included, to build/renders/screens/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
abstract class Screen(demo: Boolean = true, now: LocalDateTime = DEMO_DAY, prepare: suspend Store.() -> Unit = {}) {
    val app: Context get() = ApplicationProvider.getApplicationContext()
    val store: Store get() = Store.get(app)
    /** Read directly: the flow waits for the daily copy, and that waits for the main thread, which this line blocks. */
    val garden: Garden get() = runBlocking { store.snapshot() }
    val model: AppModel get() = ViewModelProvider(rule.activity)[AppModel::class.java]

    @get:Rule(order = 0) val prepared = object : ExternalResource() {
        override fun before() {
            at(now)
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            shadowOf(app.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, true)
            if (demo) runBlocking { store.import(Screen::class.java.getResource("/demo.json")!!.readText()); store.prepare() }
        }
        override fun after() {
            clock = Clock.systemDefaultZone()
            Store::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    @get:Rule(order = 2) val loaded = object : ExternalResource() { override fun before() = rule.waitUntil("the garden is read", 5_000) { model.garden.value != null } }

    fun at(now: LocalDateTime) { clock = Clock.fixed(now.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault()) }

    /** Something that can be tapped and shows or says [label]. */
    fun find(label: String): SemanticsNodeInteraction {
        val match = (hasText(label, substring = true) or hasContentDescription(label, substring = true)) and hasClickAction()
        rule.waitUntil(5_000) { rule.onAllNodes(match).fetchSemanticsNodes().isNotEmpty() }
        return rule.onAllNodes(match).onFirst()
    }
    fun tap(label: String) { find(label).performClick(); rule.waitForIdle() }
    fun sees(text: String): Boolean = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    fun waitFor(text: String) = rule.waitUntil("\"$text\" on the screen", 5_000) { sees(text) }

    fun shot(name: String): File {
        rule.waitForIdle()
        val file = File("build/renders/screens/$name.png").apply { parentFile!!.mkdirs() }
        rule.runOnUiThread {
            val base = rule.activity.window.decorView
            val image = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            for (view in WindowInspector.getGlobalWindowViews()) {
                val at = IntArray(2).also(view::getLocationOnScreen)
                canvas.save(); canvas.translate(at[0].toFloat(), at[1].toFloat()); view.draw(canvas); canvas.restore()
            }
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return file
    }
}
