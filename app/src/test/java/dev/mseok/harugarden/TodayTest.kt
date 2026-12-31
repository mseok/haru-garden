package dev.mseok.harugarden

import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.lifecycle.Lifecycle
import dev.mseok.harugarden.data.Dose
import org.junit.Assert.assertFalse
import org.robolectric.Shadows.shadowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

class TodayTest : Screen() {
    private val today get() = model.today.value

    @Test fun medicineThenHabitsThenUndo() {
        shot("today")
        tap("먹었어요")
        waitFor("오늘 먹었어요")
        assertEquals(Dose.TAKEN, garden.entry(1, today)!!.dose)
        shot("today-dose")
        tap("10분 걷기 체크")
        waitFor("되돌리기")
        assertNotNull(garden.entry(4, today))
        tap("되돌리기")
        rule.waitUntil(5_000) { garden.entry(4, today) == null }
        assertNull(garden.entry(4, today))
        tap("10분 걷기 체크"); rule.waitUntil(5_000) { garden.entry(4, today) != null }
        tap("Anki 체크")
        waitFor("만났어요")
        assertTrue(garden.bloomByDay[today]!!.open)
        shot("today-open")
    }
    /** The flower has much to say, but a second tap in the same place must not land on the row above. */
    @Test fun theRowsStayUnderTheFinger() {
        fun rows() = listOf("Anki 체크", "10분 걷기 체크").map { find(it).fetchSemanticsNode().positionInRoot }
        tap("Anki 체크"); rule.waitUntil(5_000) { garden.entry(2, today) != null }; rule.waitForIdle()
        val before = rows()
        tap("10분 걷기 체크"); waitFor("만났어요"); rule.waitForIdle(); assertEquals(before, rows())
        tap("10분 걷기 체크"); waitFor("하나만 더 하면"); rule.waitForIdle(); assertEquals(before, rows())
    }
    @Test @Config(qualifiers = NIGHT) fun night() { shot("today-night") }
    @Test @Config(qualifiers = SIDEWAYS) fun sideways() { shot("today-wide") }
    @Test @Config(qualifiers = SMALL) fun small() { shot("today-small") }

    @Test fun aSilentReminderComesFirst() {
        val phone = app.getSystemService(NotificationManager::class.java)
        fun back() { rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.waitForIdle() }
        phone.createNotificationChannel(NotificationChannel("evening", "e", NotificationManager.IMPORTANCE_NONE)); back()
        assertFalse("only what is in use matters", sees("알림이 꺼져 있어요"))
        shadowOf(phone).setNotificationsEnabled(false); back(); waitFor("알림이 꺼져 있어요"); shot("today-silent")
        shadowOf(phone).setNotificationsEnabled(true); back(); assertFalse(sees("알림이 꺼져 있어요"))
    }
}
