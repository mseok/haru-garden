package dev.mseok.harugarden

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import dev.mseok.harugarden.data.EVERY_DAY
import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.data.clock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

private fun Screen.habit(name: String): Habit? = garden.habits.find { it.name == name }
/** Waits for something in the database. The app has to be let run in between, or what it saves never gets its turn. */
private fun Screen.until(what: String, done: () -> Boolean) = rule.waitUntil(what, 5_000) { rule.waitForIdle(); done() }
private fun Screen.back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
private fun Screen.open(page: Page) { rule.runOnUiThread { model.open(page) }; rule.waitForIdle() }
/** Chooses a file with [text] in Android's file picker. */
private fun Screen.choose(text: String) {
    val file = Uri.parse("content://files/${text.hashCode()}")
    shadowOf(app.contentResolver).registerInputStreamSupplier(file) { text.byteInputStream() }
    shadowOf(rule.activity).run { receiveResult(nextStartedActivityForResult.intent, Activity.RESULT_OK, Intent().setData(file)) }
    rule.waitForIdle()
}
private fun Screen.name(text: String) = rule.onNode(hasContentDescription("이름") and hasSetTextAction()).performTextReplacement(text)

class HabitEditorTest : Screen() {
    @Test fun aMovedPillReminderIsSavedAtOnceAndCanBeTakenBack() {
        val before = habit("혈압약")!!
        open(Page.Edit(before.id))
        shot("edit-medicine")
        tap("알림"); waitFor("혈압약 알림"); shot("time"); tap("오후"); tap("확인")
        until("saved before leaving") { habit("혈압약")!!.reminder == 20 * 60 + 30 }
        back()
        waitFor("오후 8:30에 맞췄어요")
        tap("되돌리기")
        until("taken back") { habit("혈압약") == before }
    }

    @Test fun whateverWayItIsLeftItIsSavedOnce() {
        open(Page.Edit(4))
        name("  15분 걷기 "); tap("평일")
        shot("edit-habit")
        // A phone that turns dark builds the screen again. What was typed has to be there still.
        rule.activityRule.scenario.recreate(); rule.waitForIdle()
        assertEquals("nothing half done is written", "10분 걷기", garden.habits.single { it.id == 4L }.name)
        waitFor("15분 걷기")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        until("saved when the app is left") { habit("15분 걷기")?.days == 0b0011111 }
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        name(""); rule.runOnUiThread { model.goHome() }
        waitFor("고쳤어요")
        assertEquals("an emptied name keeps the old one", "10분 걷기", garden.habits.single { it.id == 4L }.name)
        assertEquals("the days before today keep their plan", EVERY_DAY, habit("10분 걷기")!!.daysOn(model.today.value - 1))
        tap("되돌리기")
        until("exactly as before") { habit("10분 걷기")!!.let { it.days == EVERY_DAY && it.pastDays == "" } }
    }

    @Test fun oneDayOfTheWeekAlwaysStays() {
        open(Page.Edit(3))
        tap("월목"); tap("월요일"); tap("목요일")
        waitFor("하루는 골라야 해요")
        rule.onNodeWithContentDescription("목요일").assertIsOn()
    }

    @Test fun addingTakesTwoTaps() {
        tap("설정"); tap("습관과 알림 시간"); tap("습관 더하기"); shot("add"); tap("물 한 잔")
        until("added") { habit("물 한 잔") != null }
        waitFor("물 한 잔을 더했어요")
        tap("되돌리기")
        until("gone without a trace") { habit("물 한 잔") == null }
    }

    @Test fun aNewHabitNeedsNoMoreThanAName() {
        val count = garden.habits.size
        open(Page.Edit(null)); tap("직접 적기"); shot("new"); tap("침대"); back()
        waitFor("이름이 없어서")
        assertEquals(count, garden.habits.size)
        open(Page.Edit(null)); tap("직접 적기"); name("낮잠"); tap("침대"); tap("월수금")
        // Android may close the app any time after this. Coming back must not add it a second time.
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); until("kept") { habit("낮잠") != null }
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); tap("자기 전에"); back()
        waitFor("낮잠을 더했어요")
        until("one habit") { habit("낮잠")?.anchor == "자기 전에" }
        assertEquals(count + 1, garden.habits.size)
        assertEquals(count, habit("낮잠")!!.position)
        assertEquals("🛏️" to 0b0010101, habit("낮잠")!!.let { it.icon to it.days })
    }

    @Test fun aMedicineWithATimeIsNeverDropped() {
        open(Page.Edit(null)); tap("약"); tap("알림"); tap("확인"); back()
        until("added") { garden.habits.any { it.kind == Kind.MEDICATION && it.name == "약" && it.reminder == 480 } }
    }

    @Test fun takingAHabitOffAsksOnce() {
        open(Page.Edit(4)); rule.onNodeWithText("목록에서 빼기").performScrollTo(); tap("목록에서 빼기"); waitFor("언제든 다시 시작"); shot("remove"); rule.onNodeWithText("빼기").performClick()
        until("off the list") { habit("10분 걷기")!!.archived == model.today.value }
        waitFor("10분 걷기를 목록에서 뺐어요")
        tap("되돌리기")
        until("back") { habit("10분 걷기")!!.archived == null }
    }
}

class HabitsTest : Screen(prepare = {
    add(Habit(kind = Kind.HABIT, name = "책 읽기", icon = "📖", days = 0b0011111, reminder = 750, created = 20800))
    add(Habit(kind = Kind.HABIT, name = "방 정리", icon = "🧹", created = 20800, archived = 20810))
}) {
    private fun order() = garden.habits.map { it.name }
    private val usual = listOf("혈압약", "Anki", "오늘의 운동", "10분 걷기", "책 읽기", "방 정리")

    @Test fun orderIsChangedByHandByTimeAndByVoice() {
        open(Page.Habits)
        rule.onNode(hasText("책 읽기")).performTouchInput { down(center); advanceEventTime(800); move(); repeat(8) { moveBy(Offset(0f, height * -0.27f)) } }
        shot("habits-drag")
        rule.onNode(hasText("책 읽기")).performTouchInput { up() }
        until("dropped") { order() == listOf("혈압약", "Anki", "책 읽기", "오늘의 운동", "10분 걷기", "방 정리") }
        tap("되돌리기"); until("taken back") { order() == usual }
        tap("알림 시간 순으로"); until("by time") { order() == listOf("혈압약", "책 읽기", "Anki", "오늘의 운동", "10분 걷기", "방 정리") }
        until("on the screen") { model.garden.value!!.habits.map { it.name } == order() }; rule.waitForIdle()
        val up = rule.onNode(hasText("10분 걷기")).fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "위로" }
        rule.runOnUiThread { up.action() }
        until("by voice") { order() == listOf("혈압약", "책 읽기", "Anki", "10분 걷기", "오늘의 운동", "방 정리") }
        assertEquals("the pill keeps its time", 510, habit("혈압약")!!.reminder)
    }

    @Test fun timesAndStoppedHabits() {
        open(Page.Habits)
        shot("habits")
        tap("오후 12:30"); tap("알림 끄기")
        until("off") { habit("책 읽기")!!.reminder == null }
        tap("되돌리기"); until("on") { habit("책 읽기")!!.reminder == 750 }
        tap("방 정리"); until("taken up again") { habit("방 정리")!!.archived == null }
    }
    @Test @Config(fontScale = 2f) fun large() { open(Page.Habits); shot("habits-large"); open(Page.Edit(4)); shot("edit-large") }
}

class SettingsTest : Screen(prepare = { setPref(Prefs.EVENING, "${21 * 60}") }) {
    private fun pref(name: String, value: String) = runBlocking { store.setPref(name, value) }
    private fun sheet(row: String) { rule.onNodeWithText(row).performScrollTo(); tap(row) }

    @Test fun oneThingToFixAtATime() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        shadowOf(app.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, false)
        tap("설정"); waitFor("알림이 늦게 올 수 있어요"); assertFalse(sees("끊길 수")); assertFalse(sees("울려보기"))
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED); ShadowAlarmManager.setCanScheduleExactAlarms(true)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor("끊길 수"); shot("settings-trouble"); tap("풀기")
        assertEquals("android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", shadowOf(rule.activity).nextStartedActivity.action)
    }

    @Test fun aTestAlarmCountsDownAndAnswers() {
        tap("설정"); waitFor("알림이 잘 와요"); shot("settings")
        val now = clock.millis()
        pref(Prefs.TEST_ALARM, "${now + 8_000}~0"); waitFor("곧 울려요"); assertTrue(sees("8"))
        pref(Prefs.TEST_ALARM, "${now - 100_000}~0"); waitFor("오지 않았어요"); shot("settings-lost")
        pref(Prefs.TEST_ALARM, "${now - 9_000}~${now - 8_000}"); waitFor("제시간에 울렸어요")
        pref(Prefs.TEST_ALARM, "${now - 60_000}~${now - 20_000}"); waitFor("40초 늦게 울렸어요")
    }

    @Test fun aTripIsPlannedChangedAndCancelled() {
        val today = model.today.value
        tap("설정"); sheet("쉬어가기"); shot("rest")
        tap("1월 8일 금요일"); tap("1월 12일 화요일"); tap("5일 쉬어가기")
        until("planned") { garden.pauses == listOf(today + 6..today + 10) }
        assertNull("no plant for a day to come", garden.bloomByDay[today + 6])
        waitFor("1월 8일부터"); sheet("쉬어가기"); tap("1월 10일 일요일"); tap("3일로 바꾸기")
        until("shorter") { garden.pauses == listOf(today + 6..today + 8) }
        tap("되돌리기"); until("longer again") { garden.pauses == listOf(today + 6..today + 10) }
        sheet("쉬어가기"); tap("쉬어가기 취소"); until("cancelled") { garden.pauses.isEmpty() }
    }

    @Test fun aRunningRestKeepsItsPast() {
        val today = model.today.value
        runBlocking { store.setPauses(listOf(today - 2..today + 3)) }
        tap("설정"); sheet("쉬어가기"); shot("rest-running"); tap("오늘부터 다시 시작")
        until("over") { garden.pauses == listOf(today - 2..today - 1) }
    }

    @Test fun aBackupIsLookedIntoBeforeItReplacesAnything() {
        val old = garden
        val file = runBlocking { store.export() }
        runBlocking { store.unmark(4, garden.entries.last { it.habitId == 4L }.day); store.save(garden.habits.first { it.id == 4L }.copy(name = "산책")) }
        tap("설정"); sheet("백업 불러오기"); choose(file); waitFor("백업으로 바꿀까요?"); waitFor("1월 1일까지"); shot("restore")
        assertNotNull(habit("산책")); tap("바꾸기")
        until("replaced") { garden.habits == old.habits && garden.entries.toSet() == old.entries.toSet() }
        waitFor("백업을 불러왔어요"); tap("되돌리기"); until("and back") { habit("산책") != null }
    }

    @Test fun aFolderThatCannotBeWrittenToIsNotKept() {
        tap("설정"); sheet("매주 저절로 저장"); shot("backup"); tap("폴더 고르기")
        shadowOf(rule.activity).run { receiveResult(nextStartedActivityForResult.intent, Activity.RESULT_OK, Intent().setData(Uri.parse("content://nowhere/tree/x"))) }
        waitFor("이 폴더에는 저장할 수 없어요"); assertNull(garden.prefs[Prefs.BACKUP_FOLDER])
        pref(Prefs.BACKUP_FOLDER, "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2Fgarden"); pref(Prefs.BACKUP_DAY, "${model.today.value - 3}")
        waitFor("마지막 저장 12월 30일"); pref(Prefs.BACKUP_DAY, "${model.today.value - 20}"); waitFor("저장하지 못하고")
    }

    @Test fun otherSheets() {
        tap("설정"); tap("저녁에 한 번 묻기"); tap("끄기"); until("off") { garden.prefs[Prefs.EVENING] == "off" }
        sheet("앱 정보"); waitFor("의료 조언이 아니에요"); shot("about"); tap("글꼴"); waitFor("Kil Hyung-jin"); shot("font")
    }
    @Test fun theDayStart() { tap("설정"); sheet("하루가 바뀌는 시간"); shot("day-start"); tap("새벽 3시"); until("changed") { garden.dayStartsAt == 3 }; tap("되돌리기"); until("back") { garden.dayStartsAt == 4 } }
    @Test @Config(qualifiers = NIGHT) fun night() { tap("설정"); shot("settings-night"); sheet("쉬어가기"); shot("rest-night") }
    @Test @Config(qualifiers = SMALL, fontScale = 2f) fun smallAndLarge() { tap("설정"); shot("settings-large"); sheet("쉬어가기"); shot("rest-large") }
}

/** Five empty days in a row that nobody announced. */
class UnannouncedRestTest : Screen(prepare = { snapshot().entries.filter { it.day in 20815L..20819L && it.habitId != 1L }.forEach { unmark(it.habitId, it.day) } }) {
    @Test fun askedOnceAndWrittenDown() {
        waitFor("12월 28일부터 1월 1일까지 쉬었나요?"); shot("today-rest"); tap("아니에요")
        until("asked") { !sees("쉬었나요") }
        tap("설정"); rule.onNodeWithText("쉬어가기").performScrollTo(); tap("쉬어가기"); tap("쉬었나요")
        until("written") { garden.pauses == listOf(20815L..20819L) }
        assertEquals("a rest leaves no plants behind", emptyList<Long>(), garden.blooms.map { it.day }.filter { it in 20815L..20819L && garden.bloomByDay[it]!!.open })
    }
}

class OnboardingTest : Screen(demo = false) {
    @Test fun threeTapsWithTheDefaults() {
        waitFor("씨앗 심기"); shot("first"); tap("씨앗 심기")
        waitFor("언제 알려드릴까요?"); shot("first-times"); tap("시작하기")
        until("planted") { garden.start != null }
        assertEquals(listOf("혈압약" to 510, "Anki" to null, "오늘의 운동" to null), garden.habits.map { it.name to it.reminder })
        waitFor("아침 먹고 나서"); shot("first-today")
    }

    @Test fun choicesAndTimesAreKept() {
        tap("혈압약"); tap("10분 걷기"); tap("씨앗 심기"); assertFalse(sees("혈압약")); tap("10분 걷기"); tap("확인"); waitFor("오후 8:00")
        back(); waitFor("무엇을 챙길까요?"); tap("씨앗 심기"); waitFor("오후 8:00"); tap("시작하기")
        until("planted") { garden.habits.map { it.name to it.reminder } == listOf("Anki" to null, "오늘의 운동" to null, "10분 걷기" to 1200) }
    }

    @Test fun aBackupBringsTheOldGardenBack() {
        val file = Screen::class.java.getResource("/demo.json")!!.readText()
        tap("백업 불러오기"); choose(file.dropLast(9)); waitFor("백업 파일이 아니에요"); shot("first-wrong"); assertNull(garden.start)
        rule.waitUntil("the message is gone", 20_000) { !sees("백업 파일이 아니에요") }
        tap("백업 불러오기"); choose(file)
        until("restored") { garden.start == 20745L }
        waitFor("백업을 불러왔어요"); assertFalse(sees("되돌리기"))
    }
    @Test @Config(qualifiers = NIGHT) fun night() { waitFor("씨앗 심기"); shot("first-night") }
    @Test @Config(qualifiers = SMALL, fontScale = 2f) fun smallAndLarge() { waitFor("씨앗 심기"); shot("first-large"); tap("씨앗 심기"); waitFor("시작하기"); shot("first-times-large") }
    @Test @Config(qualifiers = SIDEWAYS) fun sideways() { waitFor("씨앗 심기"); shot("first-wide") }
}
