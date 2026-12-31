package dev.mseok.harugarden

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dev.mseok.harugarden.data.*
import dev.mseok.harugarden.system.Anki
import dev.mseok.harugarden.system.Reminders
import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The app without a window: a garden that began yesterday, a clock that stands still, and what reaches the user. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = PHONE)
abstract class Outside {
    protected val app: Application = ApplicationProvider.getApplicationContext()
    protected val notifications = app.getSystemService(NotificationManager::class.java)
    protected val alarms = app.getSystemService(AlarmManager::class.java)
    protected lateinit var db: Db
    protected lateinit var store: Store
    /** Saturday, 2 January 2027. */
    protected val saturday = DEMO_DAY.toLocalDate().toEpochDay()

    @Before fun open() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Reminders.answered = 0 to 0L
        db = Db.inMemory(app); store = Store(app, db); keep(store)
        at(9, 0, day = 1)
    }
    @After fun close() { shut(store, db); keep(null); clock = Clock.systemDefaultZone() }
    private fun keep(store: Store?) = Store::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, store)

    protected fun at(hour: Int, minute: Int, day: Int = 2, second: Int = 0, month: Int = 1) {
        clock = Clock.fixed(LocalDateTime.of(2027, month, day, hour, minute, second).atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault())
    }
    protected fun plant(vararg habits: Habit) = runBlocking { store.begin(habits.toList(), 7); at(8, 30) }
    protected fun entry(habit: Long, day: Long = saturday) = runBlocking { store.entry(habit, day) }
    protected fun pref(name: String) = runBlocking { store.snapshot().prefs[name] }

    protected fun ring(habit: Long, second: Boolean = false, day: Long = saturday, snoozed: Boolean = false) = runBlocking {
        Reminders.onRing(app, store, Intent(Reminders.RING).putExtra(Reminders.HABIT, habit).putExtra("second", second).putExtra(Reminders.DAY, day).putExtra("snoozed", snoozed).putExtra("expected", clock.millis()))
    }
    protected fun shown(id: Number): Notification? = shadowOf(notifications).getNotification(id.toInt())
    protected val Notification.title get() = extras.getString(Notification.EXTRA_TITLE)
    protected val Notification.text get() = extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
    protected val Notification.buttons get() = actions.orEmpty().map { it.title.toString() }
    protected fun Notification.intent(label: String): Intent = shadowOf(actions.single { it.title == label }.actionIntent).savedIntent
    protected fun press(id: Number, label: String) { clock = Clock.offset(clock, Duration.ofSeconds(2)); shown(id)!!.intent(label).let { runBlocking { Reminders.onAction(app, store, it) } } } // Nobody answers faster.

    /** The alarms that wake the phone, by the time of day they are set for. */
    protected fun wakeUps() = shadowOf(alarms).scheduledAlarms.filter { it.type == AlarmManager.RTC_WAKEUP }.map { it.triggerAtMs }.sorted()
    /** Minutes until the next follow-up alarm, or null. */
    protected fun followUp(): Long? = shadowOf(alarms).scheduledAlarms.firstOrNull { shadowOf(it.operation).savedIntent.getBooleanExtra("second", false) }
        ?.let { Math.round((it.triggerAtMs - clock.millis()) / 60_000.0) }

    /** For what happens on another thread, as it does in a receiver. */
    protected fun until(done: () -> Boolean) { val end = System.nanoTime() + 5_000_000_000; while (!done()) { check(System.nanoTime() < end) { "timeout" }; Thread.sleep(10) } }

    protected fun installAnki(): FakeAnki {
        val info = ProviderInfo().apply { authority = "com.ichi2.anki.flashcards"; name = "FakeAnki"; packageName = Anki.PACKAGE; applicationInfo = app.applicationInfo }
        shadowOf(app.packageManager).addOrUpdateProvider(info)
        shadowOf(app).grantPermissions(Anki.PERMISSION)
        return Robolectric.buildContentProvider(FakeAnki::class.java).create("com.ichi2.anki.flashcards").get()
    }
}

/** Answers like AnkiDroid does. */
class FakeAnki : ContentProvider() {
    var due = 0
    var today = 0
    var yesterday = 0
    /** Done before every answer: wait, or fail. */
    var first: () -> Unit = {}
    var hasCards = true
    val asked = mutableListOf<String>()

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor? {
        asked += "${uri.path}?$selection"
        first()
        if (uri.path == "/decks") return MatrixCursor(arrayOf("deck_name", "deck_count")).apply { addRow(arrayOf("영어", "[0,$due,0]")); addRow(arrayOf("영어::단어", "[0,$due,0]")) }
        if (uri.path == "/cards" && !hasCards) throw IllegalArgumentException("unknown uri")
        val count = when (selection) { "rated:1" -> today; "rated:2 -rated:1" -> yesterday; else -> error("unexpected search $selection") }
        return MatrixCursor(arrayOf("_id")).apply { repeat(count) { addRow(arrayOf(it)) } }
    }
    override fun onCreate() = true
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}

fun pill(reminder: Int? = 510) = Habit(kind = Kind.MEDICATION, name = "혈압약", icon = "💊", anchor = "아침 먹고 나서", reminder = reminder, created = 0)
fun anki(minCards: Int = 10) = Habit(kind = Kind.ANKI, name = "Anki", icon = "🧠", minCards = minCards, created = 0)
fun walk(name: String = "10분 걷기", reminder: Int? = null) = Habit(kind = Kind.HABIT, name = name, icon = "🚶", reminder = reminder, created = 0)
