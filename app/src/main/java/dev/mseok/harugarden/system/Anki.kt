package dev.mseok.harugarden.system

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import dev.mseok.harugarden.data.DEFAULT_DAY_START
import dev.mseok.harugarden.data.Entry
import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.Marked
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.data.Store
import dev.mseok.harugarden.data.clock
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray

sealed interface AnkiStatus {
    /** Not installed, or its "Enable AnkiDroid API" switch is off. */
    data object Missing : AnkiStatus
    data object NeedsPermission : AnkiStatus
    /** Installed and allowed, but it did not answer. The habit can still be checked by hand. */
    data object Silent : AnkiStatus
    data class Ready(val due: Int, val reviewed: Int) : AnkiStatus {
        /** 2 = nothing left today, 1 = the personal minimum is reached, 0 = not yet. */
        fun level(habit: Habit): Int = when {
            reviewed > 0 && due == 0 -> 2
            reviewed >= habit.minCards -> 1
            else -> 0
        }
    }
}

/** What AnkiDroid said, and the days that were written down because of it. [cards] belong to [yesterday]. */
data class AnkiNews(val status: AnkiStatus, val today: Marked? = null, val yesterday: Marked? = null, val cards: Int = 0)

/** From this hour on Anki has certainly started its new day too, also when it does so later than this app. */
private const val MORNING = 5

/**
 * Whether AnkiDroid should be asked about yesterday, which happens when nobody looked again after the last cards.
 * Once it has answered, on [askedOn], yesterday belongs to the user: a check taken away by hand stays away.
 */
fun asksForYesterday(habit: Habit, entry: Entry?, start: Long?, today: Long, hour: Int, askedOn: Long?): Boolean =
    entry == null && start != null && today - 1 >= start && habit.activeOn(today - 1) && hour >= MORNING && askedOn != today

/** Reads the numbers of today and yesterday from AnkiDroid's public provider. It sends no signal, so it has to be asked. */
object Anki {
    const val PACKAGE = "com.ichi2.anki"
    const val PERMISSION = "com.ichi2.anki.permission.READ_WRITE_DATABASE"
    private const val AUTHORITY = "com.ichi2.anki.flashcards"
    private const val REVIEWED_TODAY = "rated:1"
    /** Yesterday's cards that were not seen again today. That can be too few, but never too many. */
    private const val REVIEWED_YESTERDAY = "rated:2 -rated:1"
    /** AnkiDroid may have to start first, but a reminder must not wait for it forever. */
    @Volatile internal var limitMillis = 8_000L
    private val oneAtATime = Mutex()

    suspend fun status(context: Context): AnkiStatus = when {
        context.packageManager.resolveContentProvider(AUTHORITY, 0) == null -> AnkiStatus.Missing
        context.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED -> AnkiStatus.NeedsPermission
        else -> ask { stop -> due(context, stop)?.let { AnkiStatus.Ready(it, count(context, REVIEWED_TODAY, stop)) } } ?: AnkiStatus.Silent
    }

    /** True when AnkiDroid keeps the record, so that nobody has to be asked about it. */
    fun linked(context: Context) = context.packageManager.resolveContentProvider(AUTHORITY, 0) != null &&
        context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Asks AnkiDroid and writes down what it says about today and, once in the morning, about yesterday. Records are only ever added or raised. */
    suspend fun sync(context: Context, store: Store): AnkiNews = oneAtATime.withLock {
        val now = LocalDateTime.now(clock)
        val today = store.today(now)
        val status = status(context)
        val habit = store.habits().firstOrNull { it.kind == Kind.ANKI && it.activeOn(today) }
        if (status !is AnkiStatus.Ready || habit == null) return@withLock AnkiNews(status)
        // Where the day begins at midnight, AnkiDroid still counts yesterday's cards until four.
        val turned = now.hour !in store.on(today).dayStartsAt until DEFAULT_DAY_START
        val marked = status.level(habit).takeIf { it > 0 && turned }?.let { store.mark(habit.id, today, it) }
        val cards = if (yesterdayIsOpen(store, habit, today, now.hour)) ask { stop -> count(context, REVIEWED_YESTERDAY, stop) } else null
        if (cards == null) return@withLock AnkiNews(status, marked)
        store.setPref(Prefs.ANKI_YESTERDAY, "$today")
        AnkiNews(status, marked, if (cards >= habit.minCards) store.mark(habit.id, today - 1, at = 0) else null, cards)
    }

    /** The same in the background, where AnkiDroid is only started when it could still tell something new. */
    suspend fun catchUp(context: Context, store: Store) {
        val now = LocalDateTime.now(clock)
        val today = store.today(now)
        val habit = store.habits().firstOrNull { it.kind == Kind.ANKI && it.activeOn(today) } ?: return
        if ((store.entry(habit.id, today)?.level ?: 0) < 2 || yesterdayIsOpen(store, habit, today, now.hour)) sync(context, store)
    }

    private suspend fun yesterdayIsOpen(store: Store, habit: Habit, today: Long, hour: Int): Boolean {
        val garden = store.on(today)
        return asksForYesterday(habit, store.entry(habit.id, today - 1), garden.start, today, hour, garden.prefs[Prefs.ANKI_YESTERDAY]?.toLongOrNull())
    }

    /** Null when AnkiDroid does not answer in time or cannot: its collection may be locked, syncing or not set up yet. */
    private suspend fun <T> ask(question: (CancellationSignal) -> T?): T? {
        val stop = CancellationSignal()
        // Not a child of the caller, because a call into another app cannot be interrupted, only left behind.
        val answer = CoroutineScope(Dispatchers.IO).async { runCatching { question(stop) }.getOrNull() }
        return withTimeoutOrNull(limitMillis) { answer.await() }.also { if (it == null) runCatching { stop.cancel() } }
    }

    private fun due(context: Context, stop: CancellationSignal): Int? =
        context.contentResolver.query(Uri.parse("content://$AUTHORITY/decks"), arrayOf("deck_name", "deck_count"), null, null, null, stop)?.use { decks ->
            var sum = 0
            while (decks.moveToNext()) {
                if ("::" in decks.getString(0)) continue // Already counted in its parent deck.
                val counts = JSONArray(decks.getString(1)) // [learning, review, new]
                for (i in 0 until counts.length()) sum += counts.getInt(i)
            }
            sum
        }

    private fun count(context: Context, search: String, stop: CancellationSignal): Int {
        fun count(path: String) = context.contentResolver.query(Uri.parse("content://$AUTHORITY/$path"), arrayOf("_id"), search, null, null, stop)!!.use { it.count }
        return try {
            count("cards")
        } catch (_: IllegalArgumentException) {
            count("notes") // Before AnkiDroid 2.24 there was no list of cards.
        }
    }

    fun launchIntent(context: Context): Intent? = context.packageManager.getLaunchIntentForPackage(PACKAGE)

    /** Opens AnkiDroid, and looks later at what was learned, in case nobody comes back here. */
    fun open(context: Context) {
        context.startActivity(launchIntent(context) ?: return)
        Reminders.lookLater(context)
    }
}

/** The way from a notification or the widget to AnkiDroid. It shows nothing itself. */
class AnkiDoor : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { Anki.open(this) }
        intent.getLongExtra(Reminders.HABIT, 0).takeIf { it != 0L }?.let { Reminders.cancel(this, it.toInt()) }
        finish()
    }
}
