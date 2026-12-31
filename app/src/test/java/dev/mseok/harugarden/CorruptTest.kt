package dev.mseok.harugarden

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.mseok.harugarden.data.Db
import dev.mseok.harugarden.data.Dose
import dev.mseok.harugarden.data.Store
import java.io.RandomAccessFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CorruptTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    /** Android answers a damaged file with an empty database. The copy has to take over, with the pill of a moment ago. */
    @Test fun `a damaged database comes back from the copy`() = runBlocking {
        var db = Db.open(app); var store = Store(app, db); val today = 20_820L // The day after the last one in demo.json.
        store.import(Screen::class.java.getResource("/demo.json")!!.readText())
        val entries = store.snapshot().entries.size
        store.keepCopy(today, now = true); assertNotNull(store.dose(1, today, Dose.TAKEN, 123))
        for (i in 1..50) { if ("\"at\":123" in store.copy.readText()) break; delay(20) }
        shut(store, db)
        RandomAccessFile(app.getDatabasePath("garden.db"), "rw").use { it.write(ByteArray(200) { 7 }) }
        db = Db.open(app); store = Store(app, db)
        assertTrue(store.restoreCopy())
        assertEquals(entries + 1, store.snapshot().entries.size); assertEquals(123, store.entry(1, today)!!.at)
        shut(store, db)
    }
}
