package dev.mseok.harugarden

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.mseok.harugarden.data.*
import dev.mseok.harugarden.workout.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class StoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: Db
    private lateinit var store: Store
    private var today = 0L
    private val pill get() = id(Kind.MEDICATION)
    private val book get() = id(Kind.HABIT)
    private val gym get() = id(Kind.WORKOUT)
    private fun id(kind: Kind) = runBlocking { store.snapshot().habits.first { it.kind == kind }.id }

    @Before fun open() = runBlocking {
        db = Db.inMemory(context); store = Store(context, db); today = store.today()
        store.begin(listOf(
            Habit(kind = Kind.MEDICATION, name = "약", icon = "💊", reminder = 480, created = 0),
            Habit(kind = Kind.HABIT, name = "책", icon = "📖", created = 0),
            Habit(kind = Kind.WORKOUT, name = "운동", icon = "💪", created = 0),
        ), 7)
    }
    @After fun close() = shut(store, db)

    @Test fun `a dose is written once whatever is tapped`() = runBlocking {
        assertNotNull(store.dose(pill, today, Dose.TAKEN, 1000)); assertNull(store.dose(pill, today, Dose.TAKEN, 2000)); assertNull(store.dose(pill, today, Dose.NOT_TAKEN, 3000))
        assertEquals(1000, store.entry(pill, today)!!.at)
        assertNotNull(store.dose(pill, today, Dose.TAKEN, 500, replace = true)); assertEquals(500, store.entry(pill, today)!!.at)
        store.unmark(pill, today); assertNull(store.entry(pill, today))
        assertNotNull(store.dose(pill, today, Dose.UNSURE)); assertNotNull("a later 'taken' may replace 'not sure'", store.dose(pill, today, Dose.TAKEN, 9))
        assertTrue(store.snapshot().blooms.isEmpty())
    }

    @Test fun `a dose can be taken back with its time and never over something newer`() = runBlocking {
        val first = store.dose(pill, today, Dose.TAKEN, 1000)!!
        val fixed = store.dose(pill, today, Dose.TAKEN, 500, replace = true)!!
        assertFalse("the first change is no longer what is written", store.undo(first)); assertEquals(500, store.entry(pill, today)!!.at)
        assertTrue(store.undo(fixed)); assertEquals(1000, store.entry(pill, today)!!.at)
        assertTrue(store.undo(first)); assertNull(store.entry(pill, today))
        val gone = store.run { dose(pill, today, Dose.TAKEN, 700); unmark(pill, today)!! }
        assertTrue(store.undo(gone)); assertEquals(700, store.entry(pill, today)!!.at)
    }

    @Test fun `taking a check back closes the flower and doing it again opens the same one`() = runBlocking {
        store.mark(gym, today); val last = store.mark(book, today)!!
        assertTrue(store.undo(last.change!!)); assertFalse(store.snapshot().bloomByDay[today]!!.open)
        assertEquals(last.opened!!.species, store.mark(book, today)!!.opened!!.species)
        val removed = store.unmark(book, today)!!; assertFalse(store.snapshot().bloomByDay[today]!!.open)
        assertTrue(store.undo(removed)); assertTrue(store.snapshot().bloomByDay[today]!!.open)
    }

    @Test fun `medicine and habits cannot be written through each other's door`() = runBlocking {
        assertNull(store.mark(pill, today)); assertNull(store.entry(pill, today))
        assertNull(store.dose(book, today, Dose.TAKEN)); assertNull(store.entry(book, today))
    }

    @Test fun `the flower opens on the last habit and only once`() = runBlocking {
        val first = store.mark(book, today)!!; assertNull(first.opened); assertEquals(1, first.done)
        assertNull("same again", store.mark(book, today))
        val reserved = store.snapshot().blooms.single(); assertFalse(reserved.open)
        val last = store.finish(Session(day = today, at = 0, minutes = 20, type = SessionType.FULL, sets = emptyList()), emptyList())!!
        assertNotNull(last.opened); assertEquals(reserved.species, last.opened!!.species); assertEquals(2, last.done)
        assertEquals(2, store.entry(gym, today)!!.level)
        store.unmark(book, today); assertFalse(store.snapshot().blooms.single().open)
        assertEquals("the same flower returns", reserved.species, store.mark(book, today)!!.opened!!.species)
    }

    @Test fun `a new habit does not close today's flower`() = runBlocking {
        store.mark(book, today); store.mark(gym, today); assertTrue(store.snapshot().blooms.single().open)
        store.save(Habit(kind = Kind.HABIT, name = "물", icon = "💧", created = today)); assertTrue(store.snapshot().blooms.single().open)
        assertEquals(3, store.snapshot().habits.last().position)
    }

    @Test fun `an unopened plant does not become a duplicate`() = runBlocking {
        store.setPref(Prefs.START, "${today - 1}"); store.snapshot().habits.forEach { store.save(it.copy(created = today - 1)) }
        store.mark(book, today - 1); store.mark(book, today); store.mark(gym, today)
        store.mark(gym, today - 1)
        val blooms = store.snapshot().blooms; assertTrue(blooms.all { it.open }); assertEquals(2, blooms.map { it.species to it.variant }.toSet().size)
    }

    @Test fun `raising the level of a done habit keeps its time`() = runBlocking {
        store.mark(book, today, 1, 111); store.mark(book, today, 2, 222)
        store.entry(book, today)!!.let { assertEquals(2, it.level); assertEquals(111, it.at) }
        store.mark(book, today, 1, 333); assertEquals(2, store.entry(book, today)!!.level)
    }

    @Test fun `a backup brings everything back and a wrong file changes nothing`() = runBlocking {
        store.mark(book, today); store.dose(pill, today, Dose.TAKEN, 5); store.put(LadderState(LadderId.PUSH, 2, 9)); store.pause(today, 3)
        store.finish(Session(day = today, at = 1, minutes = 20, type = SessionType.FULL, sets = listOf(SetLog(LadderId.PUSH, Move.PUSHUP, 8, listOf(8, 7), Rating.HARD))), emptyList())
        val before = store.snapshot(); val text = store.export()
        for (bad in listOf("hello", "{}", """{"schema":9,"habits":[],"entries":[],"blooms":[],"ladders":[],"sessions":[],"prefs":[]}""", """{"habits":[],"entries":[],"blooms":[],"ladders":[],"sessions":[],"prefs":[]}""")) {
            assertTrue(runCatching { store.import(bad) }.isFailure); assertEquals(before, store.snapshot())
        }
        store.unmark(book, today); store.import(text); assertEquals(before, store.snapshot())
    }

    @Test fun `pausing covers today and can be ended early`() = runBlocking {
        store.pause(today, 7); assertEquals(listOf(today..today + 6), store.snapshot().pauses)
        store.resume(today + 2); assertEquals(listOf(today..today + 1), store.snapshot().pauses)
        store.resume(today); assertTrue(store.snapshot().pauses.isEmpty())
    }

    @Test fun `a plan that shrinks to what is done opens the flower`() = runBlocking {
        store.mark(book, today); assertFalse(store.snapshot().blooms.single().open)
        store.save(store.habit(gym)!!.copy(archived = today)); assertTrue(store.snapshot().blooms.single().open)
    }

    @Test fun `a habit taken up again has no missed days in between`() = runBlocking {
        val start = today - 10
        store.setPref(Prefs.START, "$start"); store.save(store.habit(gym)!!.copy(archived = start))
        store.save(store.habit(book)!!.copy(created = start, archived = today - 5)); for (day in start..<today - 5) store.mark(book, day)
        store.restart(store.habit(book)!!)
        val journey = store.snapshot().journey(today)
        assertNull(store.habit(book)!!.archived); assertEquals(5, journey.chain); assertEquals(Mark.REST, journey.marks[today - 1]); assertEquals(Mark.OPEN, journey.marks[today])
        assertEquals(listOf(book), store.snapshot().due(today).filter { it.kind == Kind.HABIT }.map { it.id })
    }

    @Test fun `after a symptom the flower does not wait for the workout`() = runBlocking {
        store.setPref(Prefs.STOPPED_FOR_SYMPTOM, "${today - 1}")
        assertTrue(store.mark(book, today)!!.opened != null)
        store.setPref(Prefs.STOPPED_FOR_SYMPTOM, "no"); assertTrue(store.snapshot().due(today).any { it.id == gym })
    }

    @Test fun `an interrupted workout is saved once`() = runBlocking {
        assertFalse(store.recover())
        store.keepDraft(Session(day = today, at = 3, minutes = 9, type = SessionType.SHORT, sets = listOf(SetLog(LadderId.PUSH, Move.PUSHUP, 8, listOf(8)))))
        assertFalse("not part of a backup", "workoutDraft" in store.export())
        assertTrue(store.recover()); assertFalse(store.recover())
        assertEquals(1, store.snapshot().sessions.size); assertEquals(1, store.entry(gym, today)!!.level)
    }

    @Test fun `a backup the app could not live with is refused`() = runBlocking {
        store.mark(book, today); store.setPref(Prefs.DAY_STARTS_AT, "4"); store.setPref(Prefs.PAUSES, "1~2"); store.put(LadderState(LadderId.PUSH, 2, 9))
        val before = store.snapshot(); val text = store.export()
        val broken = listOf("\"dayStartsAt\",\"value\":\"4\"" to "\"dayStartsAt\",\"value\":\"24\"", "1~2" to "1~", "\"level\":2" to "\"level\":7", "\"reminder\":480" to "\"reminder\":4800")
        for ((from, to) in broken) {
            assertTrue(from, from in text)
            assertTrue(to, runCatching { store.import(text.replace(from, to)) }.isFailure); assertEquals(before, store.snapshot())
        }
    }

    @Test fun `a new habit written twice stays one habit`() = runBlocking {
        val tea = Habit(id = 40, kind = Kind.HABIT, name = "차", icon = "🍵", created = today)
        store.save(tea); store.save(tea); store.save(tea.copy(name = "차 한 잔"))
        assertEquals(listOf("약", "책", "운동", "차 한 잔"), store.habits().map { it.name }); assertEquals(3, store.habit(40)!!.position)
        store.forget(40); assertNull(store.habit(40))
        store.save(tea); store.mark(40, today); store.forget(40)
        assertNotNull("what has a record stays", store.habit(40))
    }

    @Test fun `an old copy of a habit does not undo its order or its past`() = runBlocking {
        val old = store.habit(book)!!
        store.save(old.copy(days = 1)); store.reorder(store.habits().sortedBy { it.id != book })
        store.save(old.copy(days = 1, name = "소설"))
        val now = store.habit(book)!!
        assertEquals(0, now.position); assertEquals(EVERY_DAY, now.daysOn(today - 1)); assertEquals(1, now.daysOn(today))
        store.putBack(old); assertEquals(old, store.habit(book))
    }

    @Test fun `a rest planned for later leaves today alone`() = runBlocking {
        store.setPauses(listOf(today + 3..today + 9))
        assertTrue(store.snapshot().blooms.none { it.open || it.day != today }); assertEquals(listOf(today + 3..today + 9), store.snapshot().pauses)
        store.mark(book, today); assertFalse(store.snapshot().blooms.single().open)
    }

    @Test fun `looking into a backup changes nothing`() = runBlocking {
        val text = store.export(); store.save(store.habit(book)!!.copy(name = "소설"))
        assertEquals("책", store.read(text).habits.first { it.id == book }.name); assertEquals("소설", store.habit(book)!!.name)
    }
}
