package dev.mseok.harugarden

import androidx.lifecycle.Lifecycle
import dev.mseok.harugarden.data.*
import java.io.File
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/** What is asked and kept after a mistake, and with many hands at once. */
class KeptTest : Outside() {
    @Test fun `a pill taken by mistake is asked about again`() {
        plant(pill()); ring(1); at(8, 31); press(1, "먹었어요"); assertNull(followUp()); notifications.cancelAll(); at(8, 40)
        runBlocking { store.unmark(1, saturday) }; assertNull(entry(1)); assertNotNull(shown(1)); assertNotNull(followUp())
    }
    @Test fun `and so it is after an undo`() {
        plant(pill()); ring(1); at(8, 31); press(1, "먹었어요"); notifications.cancelAll(); at(8, 40)
        runBlocking { store.undo(Change(1, saturday, null, entry(1))) }; assertNull(entry(1)); assertNotNull(shown(1)); assertNotNull(followUp())
    }
    @Test fun `many writers leave one dose and one plant`() = runBlocking {
        plant(pill(), anki(), walk(), walk("책"))
        val doses = java.util.concurrent.atomic.AtomicInteger()
        (1..300).map { n -> launch(Dispatchers.Default) {
            when (n % 6) {
                0 -> if (store.dose(1, saturday, Dose.TAKEN, n.toLong()) != null) doses.incrementAndGet()
                1 -> store.mark(2, saturday, 1 + n % 2); 2 -> store.mark(3, saturday); 3 -> store.unmark(3, saturday); 4 -> store.mark(4, saturday); 5 -> store.unmark(4, saturday)
            }
        } }.joinAll()
        store.mark(3, saturday); store.mark(4, saturday); val end = store.snapshot()
        assertEquals(1, doses.get()); assertEquals(4, end.entries.size); assertTrue(end.blooms.single().open)
    }
    @Test fun `Saturday's pill written down after midnight has no invented time`() {
        plant(pill()); ring(1); at(0, 30, day = 3); press(1, "먹었어요"); press(1, "토요일 약 (1월 2일)")
        assertEquals(0L, entry(1)!!.at); assertTrue("시간 적기" in shown(1)!!.buttons)
    }
    @Test fun `the alarms of the old phone stay there`() { plant(pill()); ring(1); assertFalse("lastAlarm" in runBlocking { store.export() }) }
}

class FullDiskTest : Screen() {
    @Test fun theAppOpensWithoutItsCopy() {
        File(app.filesDir, "garden.json").delete(); File(app.filesDir, "garden.json.new").mkdirs() // Nothing can be written there now.
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); Thread.sleep(500); rule.waitForIdle()
        assertFalse(store.copy.exists()); tap("먹었어요"); rule.waitUntil(5_000) { model.question != null || garden.entry(1, model.today.value) != null }
    }
}
