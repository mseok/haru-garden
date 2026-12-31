package dev.mseok.harugarden

import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import dev.mseok.harugarden.data.*
import dev.mseok.harugarden.flora.Flora
import dev.mseok.harugarden.system.*
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val UPRIGHT = arrayOf(328 to 164, 344 to 192, 158 to 164, 172 to 192)
private val STRETCHED = arrayOf(328 to 164, 328 to 110, 344 to 260, 172 to 300)

/** The widget as a home screen shows it. The pictures go to build/renders/widget. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetTest : Outside() {
    private val px = app.resources.displayMetrics.density
    private val today get() = runBlocking { store.today() }

    @Before fun demo() { GardenWidget.fresh = null; at(9, 10); runBlocking { store.import(Screen::class.java.getResource("/demo.json")!!.readText()) } }

    private fun at(now: LocalDateTime) = at(now.hour, now.minute, now.dayOfMonth, month = now.monthValue)
    private fun show(width: Int, height: Int): View = runBlocking {
        val frame = FrameLayout(app)
        frame.addView(GardenWidget.board(app, store).view(SizeF(width.toFloat(), height.toFloat())).apply(app, frame), FrameLayout.LayoutParams(-1, -1))
        frame.measure(View.MeasureSpec.makeMeasureSpec((width * px).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((height * px).toInt(), View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, frame.measuredWidth, frame.measuredHeight)
        frame
    }
    private fun Canvas.widget(view: View, x: Float, y: Float) {
        save(); translate(x, y)
        clipPath(Path().apply { addRoundRect(0f, 0f, view.width.toFloat(), view.height.toFloat(), 28 * px, 28 * px, Path.Direction.CW) })
        view.draw(this); restore()
    }
    private fun save(name: String, image: Bitmap) {
        File("build/renders/widget/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** One line of a sheet: the same moment in several sizes. */
    private inner class Sheet(val name: String) {
        private val lines = mutableListOf<List<View>>()
        fun add(vararg sizes: Pair<Int, Int> = UPRIGHT) { lines += sizes.map { show(it.first, it.second) } }
        fun save() {
            val gap = 16 * px
            val image = Bitmap.createBitmap(lines.maxOf { line -> line.sumOf { (it.width + gap).toInt() } + gap.toInt() }, lines.sumOf { line -> (line.maxOf { it.height } + gap).toInt() } + gap.toInt(), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image).apply { drawColor(0xFF5B6B80.toInt()) }
            var y = gap
            for (line in lines) { var x = gap; line.forEach { canvas.widget(it, x, y); x += it.width + gap }; y += line.maxOf { it.height } + gap }
            save(name, image)
        }
    }

    private fun day(name: String) = runBlocking {
        val sheet = Sheet(name); sheet.add(); sheet.add(*STRETCHED)
        store.dose(1, today, Dose.TAKEN); store.mark(2, today); sheet.add()
        store.mark(4, today, 2); sheet.add()
        store.save(walk("책 읽기").copy(icon = "📖")); store.save(walk("물 여덟 잔 마시기").copy(icon = "💧")); sheet.add(*STRETCHED)
        sheet.save()
    }
    @Test fun `a day`() = day("day")
    @Test @Config(qualifiers = NIGHT) fun `a day in the dark`() = day("day-night")

    private fun states(name: String) = runBlocking {
        val sheet = Sheet(name)
        at(LocalDateTime.of(2027, 1, 4, 8, 40)); GardenWidget.fresh = store.dose(1, today, Dose.TAKEN); sheet.add()
        store.dose(1, today, Dose.NOT_TAKEN, replace = true); store.pause(today, 3); sheet.add()
        store.resume(today); store.save(store.habit(4)!!.copy(archived = today)); store.save(store.habit(2)!!.copy(archived = today))
        at(LocalDateTime.of(2027, 1, 5, 8, 40)); store.dose(1, today, Dose.UNSURE); store.save(pill(null).copy(name = "고지혈증약 저녁")); sheet.add(); sheet.add(*STRETCHED)
        for (month in listOf(4, 7, 10)) { at(LocalDateTime.of(2027, month, 5, 8, 40)); store.dose(1, today, Dose.TAKEN); store.mark(3, today); sheet.add() }
        sheet.save()
    }
    @Test fun states() = states("states")
    @Test @Config(qualifiers = NIGHT) fun `states in the dark`() = states("states-night")
    @Test @Config(fontScale = 2f) fun `large letters`() = day("day-large")

    /** The source of res/drawable-nodpi/widget_preview.webp. */
    @Test fun `picture for the widget picker`() = runBlocking {
        at(8, 12, day = 6, month = 7)
        store.save(store.habit(3)!!.copy(archived = today)); store.dose(1, today, Dose.TAKEN); store.mark(2, today); store.mark(4, today)
        db.dao().run { put(bloomOn(today)!!.copy(species = Flora.species.first { it.name == "해바라기" }.id, variant = 0)) }
        val view = show(328, 192)
        val large = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888); Canvas(large).widget(view, 0f, 0f)
        save("preview", Bitmap.createScaledBitmap(large, 720, 720 * view.height / view.width, true))
    }

    private fun View.all(): List<View> = listOf(this) + if (this is ViewGroup) (0 until childCount).flatMap { getChildAt(it).all() } else emptyList()
    private fun View.targets() = all().filter { it.hasOnClickListeners() && it.isShown0() }
    private fun View.isShown0(): Boolean = visibility == View.VISIBLE && (parent as? View)?.isShown0() ?: true

    @Test fun `every target is large enough and says what it does`() = runBlocking {
        store.save(walk("책 읽기")); store.save(walk("물 여덟 잔 마시기")); store.save(walk("스트레칭"))
        for (written in listOf(false, true)) {
            if (written) { GardenWidget.fresh = store.dose(1, today, Dose.TAKEN); store.mark(2, today); store.mark(4, today) }
            for ((width, height) in UPRIGHT + STRETCHED) for (target in show(width, height).targets()) {
                val what = "${target.contentDescription} in $width x $height"
                assertFalse(what, target.contentDescription.isNullOrBlank())
                assertTrue("$what is ${target.width / px} x ${target.height / px}", target.width >= 47.5f * px && target.height >= 47.5f * px)
            }
        }
    }

    @Test fun `the pictures stay small`() {
        for (size in UPRIGHT + (411 to 800)) {
            val scene = (show(size.first, size.second).findViewById<ImageView>(R.id.scene).drawable as BitmapDrawable).bitmap
            assertTrue("$size: ${scene.byteCount}", scene.byteCount * 2 <= 4_100_000)
        }
    }

    // A widget on the home screen, touched like by a finger.
    private val widgets = AppWidgetManager.getInstance(app)
    private fun place() = shadowOf(widgets).createWidget(GardenWidgetReceiver::class.java, R.layout.widget)
    private fun screen(id: Int): View = shadowOf(widgets).getViewFor(id)
    /** Empty while another thread is drawing. */
    private fun labels(id: Int) = runCatching { screen(id).targets().map { it.contentDescription.toString() } }.getOrDefault(emptyList())
    private fun touch(id: Int, label: String) {
        until { label in labels(id) }
        val before = shadowOf(app).broadcastIntents.size
        screen(id).targets().single { it.contentDescription == label }.performClick(); shadowOf(Looper.getMainLooper()).idle()
        shadowOf(app).broadcastIntents.drop(before).forEach { GardenWidgetReceiver().onReceive(app, it) } // Robolectric does not deliver it.
    }

    @Test fun `a habit is checked, unchecked and never waits for the app`() {
        val id = place()
        touch(id, "10분 걷기, 아직 안 했어요. 체크하기"); until { entry(4) != null && "10분 걷기 체크 지우기" in labels(id) }
        at(9, 10, second = 5); touch(id, "10분 걷기 체크 지우기"); until { entry(4) == null && "10분 걷기, 아직 안 했어요. 체크하기" in labels(id) }
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun `a pill is written down once and can be taken back for a moment`() {
        val id = place(); val undo = "혈압약 기록 되돌리기"
        touch(id, "혈압약 먹었어요"); until { entry(1)?.at == clock.millis() && undo in labels(id) }
        assertTrue("혈압약, 09:10에 먹었어요" in labels(id))
        val twice = GardenWidget.press(app, GardenWidget.UNDO, 1, saturday, clock.millis()).let { shadowOf(it).savedIntent }
        at(9, 10, second = 1); runBlocking { GardenWidget.tap(app, twice) }; assertNotNull("a double tap takes nothing back", entry(1))
        at(9, 10, second = 6); touch(id, undo); until { entry(1) == null && "혈압약 먹었어요" in labels(id) }
        touch(id, "혈압약 먹었어요"); until { entry(1) != null && undo in labels(id) }
        at(9, 10, second = 25); runBlocking { GardenWidget.refresh(app, store) }; assertFalse(undo in labels(id)); assertNotNull(entry(1))
    }

    @Test fun `when a question is needed the button opens the app instead of guessing`() {
        val id = place(); val drawnEarly = GardenWidget.press(app, GardenWidget.CHECK, 1, saturday).let { shadowOf(it).savedIntent }
        for (night in listOf(false, true)) {
            if (night) at(0, 30, day = 3) else at(21, 5)
            runBlocking { GardenWidget.refresh(app, store) }; touch(id, "혈압약 먹었어요"); asked()
            runBlocking { GardenWidget.tap(app, drawnEarly) }; asked()
        }
        at(4, 2, day = 3); runBlocking { GardenWidget.tap(app, drawnEarly) } // The day changed, but the widget was not drawn again yet.
        assertNull(shadowOf(app).nextStartedActivity); assertNull(entry(1)); assertNull(entry(1, saturday + 1))
    }
    private fun asked() = shadowOf(app).nextStartedActivity.let {
        assertEquals(MainActivity::class.java.name, it.component!!.className); assertTrue(it.getBooleanExtra(Reminders.TAKE, false)); assertEquals(saturday, it.getLongExtra(Reminders.DAY, 0))
    }

    @Test fun `every size the launcher asks for is laid out`() = runBlocking {
        val sizes = arrayListOf(SizeF(328f, 164f), SizeF(158f, 164f), SizeF(600f, 110f))
        val views = GardenWidget.board(app, store).views(Bundle().apply { putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, sizes) })
        assertNotNull(views.apply(app, FrameLayout(app)))
        assertNotNull(GardenWidget.board(app, store).views(Bundle.EMPTY).apply(app, FrameLayout(app)))
    }

    @Test fun `rows are shared before anything is left out`() {
        val pills = listOf(pill().copy(id = 1)); val habits = (2L..7L).map { walk("$it").copy(id = it) }
        fun lines(count: Int, room: Int, columns: Int = 2, vararg done: Long) = widgetLines(pills, habits.take(count), room, columns) { it.id in done }.map { line -> line.map { it?.id } }
        assertEquals(listOf(listOf(1L), listOf(2L), listOf(3L)), lines(2, 3))
        assertEquals(listOf(listOf(1L), listOf(2L), listOf(3L, 4L)), lines(3, 3))
        assertEquals("what is done gives way first", listOf(listOf(1L), listOf(3L, 4L), listOf(5L, null)), lines(6, 3, 2, 2, 6, 7))
        assertEquals(listOf(listOf(1L), listOf(2L), listOf(null)), lines(3, 3, columns = 1))
        assertEquals("the pill stays in the lowest widget", listOf(listOf(1L)), lines(6, 1))
    }
}
