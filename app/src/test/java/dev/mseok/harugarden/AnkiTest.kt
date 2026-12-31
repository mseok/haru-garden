package dev.mseok.harugarden

import dev.mseok.harugarden.data.*
import dev.mseok.harugarden.system.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

private const val CARDS = 1L

class AnkiTest : Outside() {
    private fun sync() = runBlocking { Anki.sync(app, store) }
    private val friday get() = saturday - 1
    @After fun patient() { Anki.limitMillis = 8_000 }

    @Test fun `without AnkiDroid nothing happens`() { plant(anki()); assertEquals(AnkiNews(AnkiStatus.Missing), sync()); assertNull(entry(CARDS)) }

    @Test fun `today is written down, raised and never lowered`() {
        val phone = installAnki().apply { due = 30; today = 4 }; plant(anki())
        assertEquals(AnkiStatus.Ready(30, 4), sync().status); assertNull("fewer than the minimum", entry(CARDS))
        phone.today = 10; assertNotNull(sync().today); assertEquals(1, entry(CARDS)!!.level)
        phone.due = 0; sync(); assertEquals(2, entry(CARDS)!!.level)
        phone.due = 8; phone.today = 2; assertNull(sync().today); assertEquals(2, entry(CARDS)!!.level)
    }

    @Test fun `yesterday is filled in once, and only in the morning`() = runBlocking {
        val phone = installAnki().apply { due = 30; yesterday = 32 }; plant(anki())
        at(4, 10); assertNull("Anki may not have turned the page yet", sync().yesterday)
        at(8, 0); val news = sync()
        assertEquals(32, news.cards); assertEquals(Entry(CARDS, friday, 1), entry(CARDS, friday)); assertNotNull("the flower of that day opens", news.yesterday!!.opened)
        store.unmark(CARDS, friday); assertNull("taken away by hand", sync().yesterday); assertNull(entry(CARDS, friday))
        phone.asked.clear(); store.mark(CARDS, saturday, 2); Anki.catchUp(app, store); assertEquals("nothing new to learn", 0, phone.asked.size)
    }

    @Test fun `too few cards yesterday stay unmentioned`() { installAnki().yesterday = 9; plant(anki()); at(8, 0); assertNull(sync().yesterday); assertNull(entry(CARDS, friday)) }

    @Test fun `when to ask about yesterday`() {
        fun asks(entry: Entry? = null, start: Long? = 5, today: Long = 10, hour: Int = 8, askedOn: Long? = 9, created: Long = 0) = asksForYesterday(anki().copy(created = created), entry, start, today, hour, askedOn)
        assertTrue(asks()); assertTrue(asks(askedOn = null))
        assertFalse(asks(entry = Entry(1, 9, 1))); assertFalse(asks(start = 10)); assertFalse(asks(start = null)); assertFalse(asks(hour = 4)); assertFalse(asks(askedOn = 10)); assertFalse(asks(created = 10))
    }

    @Test fun `a slow or locked AnkiDroid is left alone`() {
        val phone = installAnki(); plant(anki()); Anki.limitMillis = 200
        phone.first = { Thread.sleep(3_000) }
        val began = System.nanoTime(); assertEquals(AnkiStatus.Silent, sync().status); assertTrue((System.nanoTime() - began) / 1e9 < 2)
        phone.first = { throw IllegalStateException("collection is locked") }; assertEquals(AnkiStatus.Silent, sync().status)
        assertNull(entry(CARDS)); assertNull("and asked again later", pref(Prefs.ANKI_YESTERDAY))
    }

    @Test fun `an AnkiDroid without a list of cards counts notes`() { installAnki().apply { hasCards = false; today = 11; due = 3 }; plant(anki()); sync(); assertEquals(1, entry(CARDS)!!.level) }
}
