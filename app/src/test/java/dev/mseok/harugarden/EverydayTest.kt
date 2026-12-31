package dev.mseok.harugarden

import android.app.NotificationManager
import android.content.Context
import androidx.compose.ui.test.*
import androidx.test.core.app.ApplicationProvider
import dev.mseok.harugarden.data.*
import dev.mseok.harugarden.ui.josa
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.Shadows.shadowOf

private const val SATURDAY = 20_820L
private val MONDAY = LocalDateTime.of(2027, 1, 4, 7, 5)

/** Five days in bed. AnkiDroid was opened first on the subway, as every morning, and checked itself. */
class BackAgainTest : Screen(now = LocalDateTime.of(2027, 1, 7, 8, 0), prepare = { mark(2, SATURDAY + 5) }) {
    @Test fun theRestIsStillOffered() { waitFor("쉬었나요"); tap("쉬었어요"); waitFor("되돌리기"); rule.waitUntil(5_000) { garden.pauses.isNotEmpty() }; assertFalse(sees("쉬었나요")) }
}

/** The message with "되돌리기" must not lie on what is checked next. */
class NextRowTest : Screen(now = MONDAY, prepare = { setPref(Prefs.REST_ASKED, "20822") }) {
    @Test fun today() {
        tap("먹었어요"); waitFor("되돌리기")
        rule.onAllNodes(hasText("10분 걷기") and hasClickAction()).onFirst().performTouchInput { click(center) }
        rule.waitUntil("the walk is written", 5_000) { garden.entry(4, model.today.value) != null }
    }
    @Test fun anOlderDay() {
        val yesterday = model.today.value - 1; rule.runOnUiThread { model.look = Look.Day(yesterday) }; rule.waitForIdle()
        fun row(name: String) = rule.onAllNodes(hasText(name) and hasClickAction() and hasAnyAncestor(isDialog())).onLast()
        row("Anki").performClick(); rule.waitForIdle(); row("10분 걷기").performTouchInput { click(center) }
        rule.waitUntil("the walk of yesterday is written", 5_000) { garden.entry(4, yesterday) != null }
    }
}

class RefusedTest : Screen(now = MONDAY, prepare = { shadowOf(ApplicationProvider.getApplicationContext<Context>().getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false) }) {
    @Test fun noReminderIsPromised() {
        rule.runOnUiThread { model.open(Page.Habits) }; rule.waitForIdle(); tap("오전 8:30"); tap("오후"); tap("확인"); Thread.sleep(100); rule.waitForIdle()
        val asked = shadowOf(rule.activity).lastRequestedPermission
        rule.runOnUiThread { rule.activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED)) }; Thread.sleep(100); rule.waitForIdle()
        assertTrue(sees("아직 알려드릴 수 없어요")); assertFalse(sees("알려드릴게요"))
    }
}

class DoctorTest : Screen(now = MONDAY) {
    @Test fun theAnswerCanBeTakenBack() {
        rule.runOnUiThread { model.open(Page.Workout); model.open(Page.Ladders) }; rule.waitForIdle()
        rule.onAllNodes(hasScrollAction()).onLast().performTouchInput { swipeUp() }; rule.waitForIdle(); tap("의사가 근력 운동을")
        rule.waitUntil(5_000) { garden.prefs[Prefs.DOCTOR_OK] == "false" }; rule.runOnUiThread { model.close() }; waitFor("의사 확인 뒤에 열려요")
    }
}

class JosaTest {
    @Test fun names() {
        val right = mapOf("혈압약" to "을", "오메가3" to "을", "오메가 6" to "을", "비타민 B2" to "를", "코엔자임 Q10" to "을", "혈압약(아침)" to "을", "비타민 D (밤)" to "를", "Anki" to "를", "TOEFL" to "을", "영어 듣기!" to "를", "물 마시기 💧" to "를")
        assertEquals(right.map { it.key + it.value }, right.map { josa(it.key, "을", "를") })
    }
}
