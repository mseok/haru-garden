package dev.mseok.harugarden

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import dev.mseok.harugarden.data.*
import dev.mseok.harugarden.system.*
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

private const val PILL = 1L
private const val EVENING = -2

@GraphicsMode(GraphicsMode.Mode.NATIVE)
/** Second taps, late alarms, flights and full disks, as they reach the widget and the notifications. */
class OutsideTest : Outside() {
    private val px = app.resources.displayMetrics.density
    private fun View.all(): List<View> = listOf(this) + if (this is ViewGroup) (0 until childCount).flatMap { getChildAt(it).all() } else emptyList()
    private fun show(width: Int, height: Int): View = runBlocking {
        val frame = FrameLayout(app)
        frame.addView(GardenWidget.board(app, store).view(SizeF(width.toFloat(), height.toFloat())).apply(app, frame), FrameLayout.LayoutParams(-1, -1))
        frame.measure(View.MeasureSpec.makeMeasureSpec((width * px).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((height * px).toInt(), View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, frame.measuredWidth, frame.measuredHeight); frame
    }
    /** What a finger at this point of the widget hits, and does it. */
    private fun finger(view: View, x: Float, y: Float): String {
        fun View.hit(x: Float, y: Float): View? {
            if (visibility != View.VISIBLE || x < 0 || y < 0 || x >= width || y >= height) return null
            if (this is ViewGroup) for (i in childCount - 1 downTo 0) getChildAt(i).let { c -> c.hit(x - c.left, y - c.top)?.let { return it } }
            return takeIf { hasOnClickListeners() }
        }
        val hit = view.hit(x, y)!!
        val before = shadowOf(app).broadcastIntents.size
        hit.performClick(); shadowOf(android.os.Looper.getMainLooper()).idle()
        shadowOf(app).broadcastIntents.drop(before).forEach { runBlocking { GardenWidget.tap(app, it) } }
        return hit.contentDescription.toString()
    }
    private fun twice(width: Int, height: Int): List<String> {
        plant(pill().copy(name = "아침 약"), pill(1260).copy(name = "저녁 약"), walk())
        GardenWidget.fresh = null
        val first = show(width, height)
        val target = first.all().first { it.hasOnClickListeners() && it.contentDescription == "아침 약 먹었어요" }
        var x = target.width / 2f; var y = target.height / 2f; var v = target; while (v !== first) { x += v.left; y += v.top; v = v.parent as View }
        val said = mutableListOf(finger(first, x, y))
        at(8, 30, second = 1)
        said += finger(show(width, height), x, y)
        return said
    }
    @Test fun small() { val said = twice(158, 164); assertNull("$said wrote ${entry(2)}", entry(2)) }
    @Test fun low() { val said = twice(328, 110); assertNull("$said wrote ${entry(2)}", entry(2)) }
    @Test fun normal() { val said = twice(328, 164); assertNull("$said wrote ${entry(2)}", entry(2)); assertNotNull(entry(1)) }

    @Test fun habitDoubleTap() {
        plant(walk(), walk("책 읽기")); GardenWidget.fresh = null
        val first = show(328, 164); val y = 41 * px; val x = 300 * px // The blossom of the first row.
        val said = mutableListOf(finger(first, x, y)); assertNotNull(entry(1))
        clock = Clock.offset(clock, java.time.Duration.ofMillis(400)); said += finger(show(328, 164), x, y)
        assertNotNull("$said", entry(1))
    }
    /** What the home screen is sent while the pill is being written. */
    @Test fun neverTheNextPillInBetween() {
        plant(pill().copy(name = "아침 약"), pill(1260).copy(name = "저녁 약")); GardenWidget.fresh = null
        val seen = mutableSetOf<List<String>>()
        store.refreshes.launch { while (true) { seen += show(158, 164).all().filter { it.hasOnClickListeners() }.map { it.contentDescription.toString() }.drop(1); kotlinx.coroutines.yield() } }
        Thread.sleep(300); runBlocking { GardenWidget.tap(app, shadowOf(GardenWidget.press(app, GardenWidget.CHECK, 1, saturday)).savedIntent) }; Thread.sleep(300)
        assertFalse("$seen", seen.any { line -> line.any { "저녁 약" in it } })
    }
    @Test fun weeklyCopyWithoutOpeningTheApp() = runBlocking {
        val folder = java.io.File(app.cacheDir, "chosen2").apply { mkdirs() }
        org.robolectric.Robolectric.buildContentProvider(FakeDocuments::class.java).create("docs").get().folder = folder
        plant(pill()); store.setPref(Prefs.BACKUP_FOLDER, android.provider.DocumentsContract.buildTreeDocumentUri("docs", "root").toString())
        for (day in 3..12) { at(3, 59, day = day, second = 59); Reminders.onNewDay(app, store) }
        assertTrue("${folder.list()!!.toList()}", folder.list()!!.isNotEmpty())
    }
    private fun firstButton(id: Number) = shown(id)!!.actions[0]
    @Test fun doubleTap() {
        plant(pill()); ring(PILL); at(8, 31)
        press(PILL, "먹었어요"); assertNotNull(entry(PILL))
        clock = Clock.offset(clock, java.time.Duration.ofMillis(300))
        val b = firstButton(PILL); runBlocking { Reminders.onAction(app, store, shadowOf(b.actionIntent).savedIntent) }
        assertNotNull("second tap hit ${b.title}", entry(PILL))
    }
    @Test fun doubleTapAfterMidnight() {
        plant(pill()); ring(PILL); at(0, 30, day = 3)
        press(PILL, "먹었어요")
        clock = Clock.offset(clock, java.time.Duration.ofMillis(300))
        val b = firstButton(PILL); runBlocking { Reminders.onAction(app, store, shadowOf(b.actionIntent).savedIntent) }
        assertNull("second tap hit ${b.title}", entry(PILL))
    }
    @Test fun doubleTapTonight() {
        plant(pill(), pill(1140).copy(name = "저녁 약")); at(21, 0); evening()
        press(EVENING, "안 먹었어요")
        clock = Clock.offset(clock, java.time.Duration.ofMillis(300))
        val b = shown(EVENING)!!.actions[1]; runBlocking { Reminders.onAction(app, store, shadowOf(b.actionIntent).savedIntent) }
        assertNull("second tap hit ${b.title} and wrote ${entry(2)}", entry(2))
    }
    private fun evening() = runBlocking { Reminders.onEvening(app, store, Intent(Reminders.EVENING).putExtra("expected", clock.millis())) }

    @Test fun alarmsAfterFlight() {
        val home = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"))
            plant(pill(12 * 60)); at(19, 0) // 19:00 in Seoul is 11:00 in Paris. The process is alive and its clock was made in Seoul.
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"))
            val now = clock.instant(); clock = object : Clock() { override fun getZone() = ZoneId.systemDefault(); override fun withZone(zone: ZoneId) = this; override fun instant() = now } // As in Rules.kt now.
            ReminderReceiver().onReceive(app, Intent(Intent.ACTION_TIMEZONE_CHANGED)); Thread.sleep(1500)
            val next = shadowOf(alarms).scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == Reminders.RING }.map { LocalDateTime.ofInstant(Instant.ofEpochMilli(it.triggerAtMs), ZoneId.systemDefault()) }
            assertEquals("the pill of 12:00 in Paris, one hour away (shown already: ${shown(PILL) != null})", listOf(LocalDateTime.of(2027, 1, 2, 12, 0)), next)
        } finally { TimeZone.setDefault(home) }
    }

    @Test fun eveningPillQuestionSurvivesOtherChecks() = runBlocking {
        plant(pill(), walk(), walk("책 읽기")); ring(PILL); at(21, 0); evening()
        assertEquals("오늘 혈압약 기록이 비어 있어요", shown(EVENING)!!.title)
        store.mark(2, saturday)
        assertNotNull("pill open: ${entry(PILL) == null}, own notice: ${shown(PILL)}", shown(EVENING))
        assertEquals("오늘 혈압약 기록이 비어 있어요", shown(EVENING)!!.title)
    }
    @Test fun twoQuestionsAtNine() = runBlocking {
        plant(pill(1200), walk()); at(20, 0); ring(PILL); assertEquals(60L, followUp())
        at(21, 0); evening(); ring(PILL, second = true)
        assertFalse("both: ${shown(EVENING)?.title} / ${shown(PILL)?.text}", shown(PILL) != null && shown(EVENING)?.title?.contains("혈압약") == true)
    }
    @Test fun habitNoticeStays() {
        plant(walk(reminder = 1140)); at(19, 0); ring(1); at(21, 0); evening()
        press(EVENING, "10분 걷기 했어요"); assertNotNull(entry(1))
        assertNull("still asks: ${shown(1)?.buttons}", shown(1))
    }
    @Test fun erasedPillIsAskedAgain() = runBlocking {
        plant(pill()); ring(PILL); press(PILL, "먹었어요"); assertNull(followUp())
        at(8, 40); store.unmark(PILL, saturday); assertNull(entry(PILL))
        assertTrue("notice ${shown(PILL)?.buttons}, follow-up ${followUp()}", followUp() != null)
    }
    @Test fun notTakenAndTheSecond() = runBlocking {
        plant(pill()); ring(PILL); at(8, 35); store.dose(PILL, saturday, Dose.NOT_TAKEN, 0, replace = true); assertNull(shown(PILL))
        at(9, 30); ring(PILL, second = true)
        assertNull("says: ${shown(PILL)?.text}", shown(PILL))
    }
    @Test fun secondAfterBoot() = runBlocking {
        plant(pill()); at(9, 0); Reminders.rescheduleAll(app, store); Reminders.catchUp(app, store)
        assertNotNull(shown(PILL)); assertEquals(60L, followUp())
    }
    @Test fun fullDisk() {
        plant(pill()); db.openHelper.writableDatabase.execSQL("CREATE TRIGGER full BEFORE INSERT ON Pref BEGIN SELECT RAISE(ABORT, 'database or disk is full'); END")
        val r = runCatching { ring(PILL) }
        assertNotNull("${r.exceptionOrNull()}", shown(PILL))
    }
    @Test fun lateNewDay() = runBlocking {
        plant(pill()); val anki = installAnki().apply { first = { Thread.sleep(300) } }; store.add(anki())
        at(8, 30)
        val night = async(Dispatchers.Default) { Reminders.onNewDay(app, store) } // Held back since 03:59 and delivered together with the reminder.
        delay(50); ring(PILL); assertNotNull(shown(PILL)); night.await()
        assertNotNull("the reminder was swept away", shown(PILL))
    }
    @Test fun reminderAtTheStartOfTheDay() = runBlocking {
        plant(pill(300)); store.setPref(Prefs.DAY_STARTS_AT, "5"); at(4, 59, day = 3, second = 59)
        val night = async(Dispatchers.Default) { Reminders.onNewDay(app, store) }
        delay(1_020); at(5, 0, day = 3); ring(PILL, day = saturday + 1); assertNotNull(shown(PILL)); night.await()
        assertNotNull("the reminder was swept away", shown(PILL))
    }
    @Test fun movedLater() = runBlocking {
        plant(pill()); ring(PILL); at(8, 32); store.save(store.habit(PILL)!!.copy(reminder = 1260))
        assertNull("rings at 09:30 although it was moved to 21:00", followUp())
    }
    @Test fun yesterdaysAlarm() = runBlocking {
        plant(pill(1380)); val expected = LocalDateTime.of(2027, 1, 2, 23, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        at(7, 0, day = 3); Reminders.onRing(app, store, Intent(Reminders.RING).putExtra(Reminders.HABIT, PILL).putExtra("expected", expected))
        assertNull("rings at 07:00 for the pill of 23:00: ${shown(PILL)?.text} ${shown(PILL)?.buttons}", shown(PILL))
    }
    @Test fun ankiTurnsLater() = runBlocking {
        installAnki().apply { due = 5; today = 30 }; plant(anki()); store.setPref(Prefs.DAY_STARTS_AT, "0"); at(0, 0, day = 3)
        Anki.catchUp(app, store)
        assertNull("Sunday has just begun and is checked already", entry(1, saturday + 1))
    }
}

class ChannelTest : Screen() {
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private fun channel(id: String, importance: Int) { manager.deleteNotificationChannel(id); manager.createNotificationChannel(NotificationChannel(id, id, importance)) }
    @Test fun silentMedicineChannel() {
        channel("medicine", NotificationManager.IMPORTANCE_LOW)
        rule.runOnUiThread { model.open(Page.Settings) }; rule.waitForIdle()
        shot("sys-silent"); assertFalse("says all is well", sees("알림이 잘 와요")); assertTrue(sees("약 알림이 소리 없이 와요"))
    }
    @Test fun eveningChannelOff() {
        channel("evening", NotificationManager.IMPORTANCE_NONE)
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED); rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); rule.waitForIdle()
        shot("sys-evening-off"); assertFalse("the pill would ring", sees("정해둔 시간에 알려드릴 수 없어요"))
    }
}
