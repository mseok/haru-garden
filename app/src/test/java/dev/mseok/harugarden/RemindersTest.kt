package dev.mseok.harugarden

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import dev.mseok.harugarden.data.*
import dev.mseok.harugarden.system.AnkiDoor
import dev.mseok.harugarden.system.Reminders
import dev.mseok.harugarden.system.ReminderReceiver
import dev.mseok.harugarden.system.openTonight
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

private const val PILL = 1L
private const val EVENING = -2

@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RemindersTest : Outside() {
    @Test fun `medicine rings, turns into a receipt, and comes back when that is undone`() {
        plant(pill()); ring(PILL); at(8, 31)
        val reminder = shown(PILL)!!
        assertEquals("혈압약", reminder.title); assertEquals("아침 먹고 나서 챙겨요.", reminder.text)
        assertEquals(listOf("먹었어요", "15분 뒤"), reminder.buttons)
        assertEquals("a reminder about medicine stays until there is a record", 0, reminder.flags and Notification.FLAG_AUTO_CANCEL)
        assertEquals("it leaves with its day at the latest", 19.5 * 3_600_000, reminder.timeoutAfter.toDouble(), 1.0)
        assertEquals(60L, followUp()?.plus(1))
        press(PILL, "먹었어요")
        assertEquals(clock.millis(), entry(PILL)!!.at)
        val receipt = shown(PILL)!!
        assertEquals("08:31에 먹었다고 적었어요", receipt.text); assertEquals(listOf("되돌리기"), receipt.buttons)
        assertEquals(15_000, receipt.timeoutAfter); assertNotEquals("it makes no sound", 0, receipt.flags and Notification.FLAG_ONLY_ALERT_ONCE)
        assertNull("nothing left to ask in an hour", followUp())
        press(PILL, "되돌리기")
        assertNull(entry(PILL)); assertEquals(listOf("먹었어요", "15분 뒤"), shown(PILL)!!.buttons); assertEquals(60L, followUp())
        assertTrue("the short timer of the receipt is replaced", shown(PILL)!!.timeoutAfter > 3_600_000)
    }

    @Test fun `the locked screen says nothing about health`() {
        plant(pill()); ring(PILL)
        val reminder = shown(PILL)!!
        assertEquals(Notification.VISIBILITY_PRIVATE, reminder.visibility)
        val outside = reminder.publicVersion
        assertEquals("하루정원", outside.title); assertEquals("알림이 있어요.", outside.extras.getCharSequence(Notification.EXTRA_TEXT)); assertEquals(0, outside.buttons.size)
        assertEquals(R.drawable.ic_leaf, reminder.smallIcon.resId); assertNull(outside.getLargeIcon())
        assertNotEquals("not even by the blue of medicine", reminder.color, outside.color)
    }

    @Test fun `after an hour it asks once more, now or earlier`() {
        plant(pill()); ring(PILL); assertEquals(60L, followUp())
        at(9, 30); shadowOf(alarms).scheduledAlarms.toList().forEach { alarms.cancel(it.operation!!) }
        ring(PILL, second = true)
        assertEquals(listOf("방금 먹었어요", "아까 먹었어요", "15분 뒤"), shown(PILL)!!.buttons); assertEquals("아직 오늘 기록이 없어요.", shown(PILL)!!.text)
        assertEquals("it has to be heard", 0, shown(PILL)!!.flags and Notification.FLAG_ONLY_ALERT_ONCE)
        assertNull("and then never again", followUp())
        press(PILL, "아까 먹었어요")
        assertEquals("a time nobody knows is not invented", 0L, entry(PILL)!!.at); assertEquals("먹었다고 적었어요", shown(PILL)!!.text)
    }

    @Test fun `later rings in 15 minutes and then after an hour again`() {
        plant(pill()); ring(PILL); press(PILL, "15분 뒤")
        assertNull(shown(PILL)); assertEquals(15L, followUp())
        ring(PILL, second = true, snoozed = true); assertNotNull(shown(PILL)); assertEquals(60L, followUp())
    }

    @Test fun `long after its time the notification asks when`() {
        plant(pill()); ring(PILL); at(21, 2)
        press(PILL, "먹었어요")
        assertNull(entry(PILL)); assertEquals("혈압약을 언제 먹었나요?", shown(PILL)!!.title)
        assertEquals(listOf("방금 먹었어요", "아까 먹었어요", "시간 고르기"), shown(PILL)!!.buttons)
        shown(PILL)!!.intent("시간 고르기").let { assertEquals(MainActivity::class.java.name, it.component!!.className); assertTrue(it.getBooleanExtra(Reminders.TAKE, false)); assertEquals(saturday, it.getLongExtra(Reminders.DAY, 0)) }
        press(PILL, "방금 먹었어요"); assertEquals(clock.millis(), entry(PILL)!!.at)
    }

    @Test fun `after midnight the notification asks for the day`() {
        plant(pill()); ring(PILL); at(0, 30, day = 3)
        press(PILL, "먹었어요")
        assertNull(entry(PILL)); assertEquals("어느 날 혈압약인가요?", shown(PILL)!!.title)
        assertEquals(listOf("토요일 약 (1월 2일)", "일요일 약 (1월 3일)"), shown(PILL)!!.buttons)
        press(PILL, "일요일 약 (1월 3일)")
        assertNull(entry(PILL)); assertEquals(Dose.TAKEN, entry(PILL, saturday + 1)!!.dose); assertEquals("1월 3일 혈압약, 00:30에 먹었다고 적었어요", shown(PILL)!!.text)
        press(PILL, "되돌리기"); assertNull(entry(PILL, saturday + 1)); assertNotNull("Saturday is still open", shown(PILL))
        ring(PILL, second = true); press(PILL, "아까 먹었어요"); assertNull(entry(PILL))
        press(PILL, "토요일 약 (1월 2일)"); assertEquals("the answer about the time is kept", 0L, entry(PILL)!!.at)
    }

    @Test fun `a notification from another day writes nothing and says so`() {
        plant(pill(), walk(reminder = 600)); ring(PILL); ring(2); at(9, 0, day = 3)
        press(PILL, "먹었어요"); press(2, "했어요")
        for (day in listOf(saturday, saturday + 1)) { assertNull(entry(PILL, day)); assertNull(entry(2, day)) }
        assertEquals("하루가 바뀌어서 적지 않았어요. 눌러서 어느 날인지 골라 주세요.", shown(PILL)!!.text); assertEquals("하루가 바뀌어서 적지 않았어요. 눌러서 1월 2일에 적어 주세요.", shown(2)!!.text)
        assertEquals(saturday, shadowOf(shown(PILL)!!.contentIntent).savedIntent.getLongExtra(Reminders.DAY, 0))
        ring(PILL, second = true, day = saturday); assertEquals("and a second reminder is not about yesterday", 0, shown(PILL)!!.buttons.size)
    }

    @Test fun `taken is silent, not taken still reminds`() = runBlocking {
        plant(pill())
        store.dose(PILL, saturday, Dose.TAKEN); ring(PILL); assertNull(shown(PILL))
        store.dose(PILL, saturday, Dose.NOT_TAKEN, replace = true); ring(PILL); assertNotNull(shown(PILL))
        store.dose(PILL, saturday, Dose.UNSURE, replace = true); assertNull(shown(PILL)); ring(PILL); assertNull("not sure must never lead to a second pill", shown(PILL))
    }

    @Test fun `writing down yesterday leaves today's reminder alone`() = runBlocking {
        plant(pill()); ring(PILL); store.dose(PILL, saturday - 1, Dose.TAKEN); assertNotNull(shown(PILL))
        store.dose(PILL, saturday, Dose.TAKEN); assertNull(shown(PILL))
    }

    @Test fun `catching up counts from the start of the day`() = runBlocking {
        plant(pill()); at(8, 0); Reminders.catchUp(app, store); assertNull("still to come", shown(PILL))
        at(1, 0, day = 3); Reminders.catchUp(app, store); assertNotNull("17 hours late, not 7 hours early", shown(PILL))
    }

    @Test fun `a habit is checked from its notification and the flower opens`() {
        plant(pill(), walk(reminder = 600)); at(10, 0); ring(2)
        assertEquals(listOf("했어요", "15분 뒤"), shown(2)!!.buttons); assertEquals("habits", shown(2)!!.channelId)
        press(2, "했어요"); assertNotNull(entry(2)); assertEquals("체크했어요. 오늘 꽃이 피었어요", shown(2)!!.text)
        press(2, "되돌리기"); assertNull(entry(2)); assertEquals(listOf("했어요", "15분 뒤"), shown(2)!!.buttons)
    }

    @Test fun `Anki and the workout open where they belong`() {
        val gym = Habit(kind = Kind.WORKOUT, name = "오늘의 운동", icon = "💪", reminder = 600, created = 0)
        val provider = installAnki().apply { due = 24 }
        shadowOf(app.packageManager).run {
            val main = ComponentName("com.ichi2.anki", "com.ichi2.anki.IntentHandler")
            addActivityIfNotPresent(main); addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        }
        plant(anki().copy(reminder = 600), gym); ring(1); ring(2)
        assertEquals("카드 24장 · 10장이면 충분해요", shown(1)!!.text); assertEquals(listOf("Anki 열기", "15분 뒤"), shown(1)!!.buttons)
        assertEquals(AnkiDoor::class.java.name, shown(1)!!.intent("Anki 열기").component!!.className)
        Robolectric.buildActivity(AnkiDoor::class.java, shown(1)!!.intent("Anki 열기")).create()
        assertEquals("com.ichi2.anki", shadowOf(app).nextStartedActivity.component!!.packageName); assertNull(shown(1))
        assertEquals("the cards are looked at later, without waking the phone", listOf(10L, 30L), shadowOf(alarms).scheduledAlarms.filter { it.type == AlarmManager.RTC }.map { (it.triggerAtMs - clock.millis()) / 60_000 }.filter { it in 1..60 }.sorted())
        assertEquals(listOf("운동 열기", "15분 뒤"), shown(2)!!.buttons); assertEquals(2L, shown(2)!!.intent("운동 열기").getLongExtra(Reminders.HABIT, 0))
        notifications.cancelAll(); provider.due = 0; provider.today = 12
        ring(1); assertNull("done already", shown(1)); assertEquals(2, entry(1)!!.level)
    }

    @Test fun `the evening asks for the pill first, then for habits, in one quiet notification`() {
        plant(pill(), walk(), walk("책 읽기"), walk("물 마시기")); ring(PILL)
        runBlocking { store.setPref(Prefs.EVENING, "1260"); Reminders.rescheduleAll(app, store) }
        at(21, 0); evening()
        assertNull("one question about one pill", shown(PILL))
        assertEquals("오늘 혈압약 기록이 비어 있어요", shown(EVENING)!!.title); assertEquals(listOf("아까 먹었어요", "안 먹었어요", "모르겠어요"), shown(EVENING)!!.buttons)
        assertNull(notifications.getNotificationChannel(shown(EVENING)!!.channelId).sound)
        press(EVENING, "안 먹었어요"); assertEquals(Dose.NOT_TAKEN, entry(PILL)!!.dose)
        assertEquals("오늘 한 것, 적어둘까요?", shown(EVENING)!!.title)
        assertEquals("혈압약, 안 먹은 것으로 적었어요.\n10분 걷기, 책 읽기, 물 마시기 · 안 한 건 그냥 두면 돼요.", shown(EVENING)!!.text)
        assertEquals(listOf("10분 걷기 했어요", "책 읽기 했어요", "되돌리기"), shown(EVENING)!!.buttons)
        press(EVENING, "되돌리기"); assertNull(entry(PILL)); assertEquals("오늘 혈압약 기록이 비어 있어요", shown(EVENING)!!.title); assertNull(shown(PILL))
        press(EVENING, "아까 먹었어요"); press(EVENING, "10분 걷기 했어요"); press(EVENING, "책 읽기 했어요"); press(EVENING, "물 마시기 했어요")
        assertEquals("체크했어요. 오늘 꽃이 피었어요", shown(EVENING)!!.text); assertEquals(listOf("되돌리기"), shown(EVENING)!!.buttons); assertEquals(15_000, shown(EVENING)!!.timeoutAfter)
    }
    private fun evening() = runBlocking { Reminders.onEvening(app, store, Intent(Reminders.EVENING).putExtra("expected", clock.millis())) }

    @Test fun `the evening is silent when nothing is open or it comes too late`() {
        plant(pill(), walk(reminder = 1320)); at(21, 0)
        runBlocking { store.dose(PILL, saturday, Dose.TAKEN) }; evening()
        assertNull("the walk has a reminder of its own at 22:00", shown(EVENING))
        runBlocking { store.unmark(PILL, saturday) }
        val expected = clock.millis(); at(9, 0, day = 3)
        runBlocking { Reminders.onEvening(app, store, Intent(Reminders.EVENING).putExtra("expected", expected)) }; assertNull("the next morning is no evening", shown(EVENING))
    }

    @Test fun `what is open tonight`() = runBlocking {
        plant(pill(), anki(), walk(), Habit(kind = Kind.WORKOUT, name = "운동", icon = "💪", created = 0))
        fun open(minute: Int, linked: Boolean) = runBlocking { openTonight(store.on(saturday), saturday, minute, linked).map { it.id } }
        assertEquals("Anki and the workout write themselves down", listOf(1L, 3L), open(1260, linked = true)); assertEquals(listOf(1L, 2L, 3L), open(1260, linked = false))
        assertEquals("the reminder is less than an hour ago", listOf(3L), open(560, linked = true))
        store.pause(saturday, 3); assertEquals("a rest is for habits, not for medicine", listOf(1L), open(1260, linked = true))
    }

    @Test fun `alarms wake the phone a few times a day and follow the settings`() = runBlocking {
        plant(pill()); fun local(ms: Long) = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms), ZoneId.systemDefault()).toString().drop(5)
        at(9, 0); Reminders.rescheduleAll(app, store); assertEquals(listOf("01-03T03:59:40", "01-03T08:30"), wakeUps().map(::local))
        store.setPref(Prefs.EVENING, "1260"); Reminders.rescheduleAll(app, store); assertEquals(listOf("01-02T21:00", "01-03T03:59:40", "01-03T08:30"), wakeUps().map(::local))
        store.setPref(Prefs.EVENING, "off"); Reminders.rescheduleAll(app, store); assertEquals(2, wakeUps().size)
        at(3, 59, day = 3, second = 41); Reminders.rescheduleAll(app, store); assertEquals("not twice for the same day", listOf("01-03T08:30", "01-04T03:59:40"), wakeUps().map(::local))
    }

    @Test fun `the day is closed just before it ends`() = runBlocking {
        val provider = installAnki().apply { due = 5; today = 12 }
        plant(pill(), anki()); ring(PILL); at(3, 59, day = 3, second = 59); provider.asked.clear()
        Reminders.onNewDay(app, store)
        assertEquals("AnkiDroid was asked while it still was Saturday", 1, entry(2)!!.level); assertNull(shown(PILL))
        assertFalse(provider.asked.any { "rated:2" in it })
    }

    @Test fun `a test alarm takes the way of a reminder and touches no record`() {
        plant(pill()); val before = pref(Prefs.LAST_ALARM)
        Reminders.test(app, 5)
        val expected = clock.millis() + 5_000
        until { expected in wakeUps() }
        assertEquals("$expected~0", pref(Prefs.TEST_ALARM))
        val alarm = shadowOf(alarms).scheduledAlarms.single { it.triggerAtMs == expected }
        at(8, 30, second = 6)
        ReminderReceiver().onReceive(app, shadowOf(alarm.operation).savedIntent)
        until { shown(-1) != null }
        assertEquals("$expected~${expected + 1_000}", pref(Prefs.TEST_ALARM)); assertEquals("medicine", shown(-1)!!.channelId)
        assertEquals(before, pref(Prefs.LAST_ALARM)); assertNull(entry(PILL)); assertNull(shown(PILL))
    }

    @Test fun `channels have names, and nothing is shown without permission`() {
        Reminders.channels(app)
        assertEquals(listOf("약 알림", "습관 알림", "저녁에 한 번 묻기"), listOf("medicine", "habits", "evening").map { notifications.getNotificationChannel(it).name })
        assertEquals(NotificationManager.IMPORTANCE_HIGH, notifications.getNotificationChannel("medicine").importance)
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS); plant(pill()); ring(PILL); assertNull(shown(PILL))
    }
}
