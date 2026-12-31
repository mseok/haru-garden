package dev.mseok.harugarden.data

import android.content.Context
import android.util.AtomicFile
import androidx.room.withTransaction
import dev.mseok.harugarden.flora.Flora
import dev.mseok.harugarden.system.GardenWidget
import dev.mseok.harugarden.system.Reminders
import dev.mseok.harugarden.workout.SavedRun
import dev.mseok.harugarden.workout.SessionType
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Names of the settings kept in the Pref table, so that they travel with a backup. */
object Prefs {
    const val START = "start"
    const val DAY_STARTS_AT = "dayStartsAt"
    const val SEED = "seed"
    const val PAUSES = "pauses"
    const val SHOW_CHAIN = "showChain"
    const val SOUND = "sound"
    const val VOICE = "voice"
    const val DOCTOR_OK = "doctorOk"
    const val HAS_BAR = "hasBar"
    const val STOPPED_FOR_SYMPTOM = "stoppedForSymptom"
    const val LAST_ALARM = "lastAlarm"
    /** The day on which AnkiDroid last said how many cards had been reviewed the day before. */
    const val ANKI_YESTERDAY = "ankiYesterday"
    /** A workout that was left in the middle, in case Android closes the app before it is finished. */
    const val WORKOUT_DRAFT = "workoutDraft"
    /** The same workout with everything needed to go on with it. */
    const val WORKOUT_RUN = "workoutRun"
    /** The last day whose flower was shown opening. */
    const val SEEN_BLOOM = "seenBloom"
    /** The folder the user chose for the weekly copy, and the day of the last one. Both belong to this phone only. */
    const val BACKUP_FOLDER = "backupFolder"
    const val BACKUP_DAY = "backupDay"
    /** The day a copy was last saved by hand. */
    const val SAVED_DAY = "savedDay"
    /** When to ask in the evening about what is not recorded yet, in minutes after midnight, or "off". */
    const val EVENING = "evening"
    const val EVENING_ASKED = "eveningAsked"
    /** The last test alarm as "expected~rang", in milliseconds. "expected~0" while it has not rung yet. */
    const val TEST_ALARM = "testAlarm"
    /** The last day the user was asked whether the empty days before it were a rest. */
    const val REST_ASKED = "restAsked"
    /** One per finished week: fun:<monday> = 1..3 */
    const val FUN = "fun:"
}

/** One record that was just written, removed or replaced, with what stood there before, so that it can be taken back exactly. */
data class Change(val habit: Long, val day: Long, val before: Entry?, val written: Entry?)

/** What to celebrate after a check. */
data class Marked(val done: Int, val opened: Bloom? = null, val comeback: Boolean = false, val change: Change? = null)

data class Garden(
    val habits: List<Habit>,
    val entries: List<Entry>,
    val blooms: List<Bloom>,
    val ladders: List<LadderState>,
    val sessions: List<Session>,
    val prefs: Map<String, String>,
) {
    val strengthDays: Set<Long> = sessions.filter { it.type != SessionType.LIGHT }.map { it.day }.toSet()
    val dayStartsAt: Int get() = prefs[Prefs.DAY_STARTS_AT]?.toIntOrNull() ?: DEFAULT_DAY_START
    val start: Long? get() = prefs[Prefs.START]?.toLongOrNull()
    val pauses: List<LongRange> get() = parsePauses(prefs[Prefs.PAUSES])
    /** The day a workout was stopped because of a symptom, until the user says a doctor cleared them. */
    val stoppedOn: Long? get() = prefs[Prefs.STOPPED_FOR_SYMPTOM]?.toLongOrNull()
    /** What the plan is made of. Workouts are not asked for while they are stopped, so the flowers do not wait for them. */
    val plan: List<Habit> = stoppedOn?.let { day -> habits.map { if (it.kind == Kind.WORKOUT && it.archived == null) it.copy(archived = day + 1) else it } } ?: habits
    fun due(day: Long): List<Habit> = dueOn(day, plan, strengthDays)
    /** A workout that was left in the middle and can still go on. */
    fun interrupted(): SavedRun? = prefs[Prefs.WORKOUT_RUN]?.let(SavedRun::read)?.takeIf { it.recent(clock.millis()) }
    fun flag(name: String, default: Boolean = true) = prefs[name]?.toBoolean() ?: default
    /** Worked out once per change, away from the main thread, and then shared by every screen. */
    fun journey(today: Long): Journey = known?.takeIf { it.today == today } ?: journey(plan, entries, strengthDays, pauses, start ?: today, today).also { known = it }
    @Volatile private var known: Journey? = null
    val entriesByDay: Map<Long, List<Entry>> by lazy { entries.groupBy { it.day } }
    val bloomByDay: Map<Long, Bloom> by lazy { blooms.associateBy { it.day } }
    fun entry(habit: Long, day: Long): Entry? = entriesByDay[day]?.find { it.habitId == habit }
    fun found(): List<Bloom> = blooms.filter { it.open }
    /** How many things other than medicine were done on [day]. */
    fun activeOn(day: Long): Int = entriesByDay[day].orEmpty().count { e -> e.level > 0 && habits.none { it.id == e.habitId && it.kind == Kind.MEDICATION } }
}

const val DEFAULT_DAY_START = 4

fun parsePauses(text: String?): List<LongRange> = text.orEmpty().split(',').filter { it.contains('~') }.map {
    val (from, to) = it.split('~')
    from.toLong()..to.toLong()
}

fun List<LongRange>.asText() = joinToString(",") { "${it.first}~${it.last}" }

class Store(private val context: Context, private val db: Db) {
    private val dao = db.dao()

    /** The whole garden, once per change however many tables it touched. Only the changed tables are read again. */
    val garden: Flow<Garden> = flow {
        restoreCopy()
        var last: Garden? = null
        db.invalidationTracker.createFlow("Habit", "Entry", "Bloom", "LadderState", "Session", "Pref").collect { changed ->
            emit(read(last, changed).also { last = it; it.journey(logicalDay(LocalDateTime.now(clock), it.dayStartsAt)) })
        }
    }.flowOn(Dispatchers.Default)

    suspend fun snapshot() = read(null, emptySet())

    private suspend fun read(last: Garden?, changed: Set<String>) = db.withTransaction {
        fun kept(table: String) = last?.takeIf { table !in changed }
        Garden(
            kept("Habit")?.habits ?: dao.allHabits(),
            kept("Entry")?.entries ?: dao.allEntries(),
            kept("Bloom")?.blooms ?: dao.allBlooms(),
            kept("LadderState")?.ladders ?: dao.allLadders(),
            kept("Session")?.sessions ?: dao.allSessions(),
            kept("Pref")?.prefs ?: prefs(),
        )
    }

    /** A garden that holds only what the rules need to judge [day]. Its size does not grow with the years. */
    suspend fun on(day: Long) = Garden(dao.allHabits(), dao.entriesOn(day), listOfNotNull(dao.bloomOn(day)), emptyList(), dao.sessionsOn(day - 1), prefs())
    private suspend fun prefs() = dao.allPrefs().associate { it.name to it.value }

    suspend fun today(now: LocalDateTime = LocalDateTime.now(clock)): Long =
        logicalDay(now, dao.pref(Prefs.DAY_STARTS_AT)?.toIntOrNull() ?: DEFAULT_DAY_START)

    suspend fun setPref(name: String, value: String) = dao.put(Pref(name, value))
    suspend fun clearPref(name: String) = dao.removePref(name)
    suspend fun habit(id: Long) = dao.habit(id)
    suspend fun habits() = dao.allHabits()
    /** The newest flower up to [today] that has not been shown opening yet. */
    suspend fun unseenBloom(today: Long): Bloom? = dao.newestOpen(dao.pref(Prefs.SEEN_BLOOM)?.toLongOrNull() ?: 0, today)
    suspend fun entry(habit: Long, day: Long) = dao.entry(habit, day)
    suspend fun put(ladder: LadderState) = dao.put(ladder)
    /** The answers before the first strength workout, all at once so that no half of a plan is ever shown. */
    suspend fun begin(ladders: List<LadderState>, hasBar: Boolean) = db.withTransaction { dao.put(Pref(Prefs.HAS_BAR, "$hasBar")); ladders.forEach { dao.put(it) } }

    /** First run: plants the chosen habits and starts the garden today. */
    suspend fun begin(habits: List<Habit>, seed: Long) {
        val today = today()
        db.withTransaction {
            if (dao.pref(Prefs.START) != null) return@withTransaction // Tapped twice.
            habits.forEachIndexed { i, habit -> dao.put(habit.copy(created = today, position = i)) }
            dao.put(Pref(Prefs.SEED, seed.toString()))
            dao.put(Pref(Prefs.START, today.toString()))
        }
        changed(reschedule = true)
    }

    suspend fun save(habit: Habit) {
        val today = today()
        db.withTransaction {
            val before = dao.habit(habit.id)
            dao.put(
                when {
                    before == null -> habit.copy(position = (dao.allHabits().maxOfOrNull { it.position } ?: -1) + 1)
                    before.days != habit.days -> habit.copy(pastDays = "${before.pastDays}$today:${before.days},", position = before.position)
                    else -> habit.copy(pastDays = before.pastDays, position = before.position)
                },
            )
            settle(today) // A smaller plan may already be complete.
        }
        changed(reschedule = true)
    }

    /** Plants a new habit at the end of the list and returns its id. */
    suspend fun add(habit: Habit): Long {
        val id = db.withTransaction {
            dao.put(habit.copy(id = 0, position = (dao.allHabits().maxOfOrNull { it.position } ?: -1) + 1)).also { settle(today()) }
        }
        changed(reschedule = true)
        return id
    }

    /** Puts a habit back exactly as it was before a change, its past weekdays included. */
    suspend fun putBack(habit: Habit) {
        db.withTransaction { dao.put(habit); settle(today()) }
        changed(reschedule = true)
    }

    /** Takes back a habit that was just added. One that has records already stays. */
    suspend fun forget(id: Long) {
        db.withTransaction { dao.removeUnusedHabit(id); settle(today()) }
        changed(reschedule = true)
    }

    /** Takes up a stopped habit again. The time in between counts as days without a plan, not as missed days. */
    suspend fun restart(habit: Habit) {
        val until = habit.archived ?: return
        dao.put(habit.copy(archived = null, pastDays = "${habit.pastDays}$until:${habit.days},${today()}:0,"))
        changed(reschedule = true)
    }

    suspend fun reorder(habits: List<Habit>) {
        db.withTransaction { habits.forEachIndexed { i, habit -> dao.put(habit.copy(position = i)) } }
        changed()
    }

    /**
     * Records a habit that is not medicine. A second call for the same day changes nothing unless it raises the
     * level, and then it returns null so that nothing is celebrated twice.
     */
    suspend fun mark(habitId: Long, day: Long, level: Int = 1, at: Long = clock.millis(), keepNotice: Boolean = false): Marked? {
        val marked = db.withTransaction {
            val habit = dao.habit(habitId)?.takeIf { it.kind != Kind.MEDICATION } ?: return@withTransaction null
            val before = dao.entry(habit.id, day)
            if (before != null && before.level >= level) return@withTransaction null
            val entry = Entry(habit.id, day, level, at = before?.at ?: at)
            dao.put(entry)
            val garden = on(day)
            val opened = settle(day, garden)
            if (before != null && opened == null) return@withTransaction null
            val done = garden.activeOn(day)
            // Someone who was here the day before cannot be coming back, so the whole history is rarely needed.
            val comeback = before == null && done == 1 && on(day - 1).activeOn(day - 1) == 0 && day in snapshot().journey(maxOf(day, today())).comebacks
            Marked(done, opened, comeback, Change(habit.id, day, before, entry))
        }
        changed(finished = habitId.takeIf { day == today() && !keepNotice })
        return marked
    }

    /** Removes a record. Returns null when there was none. */
    suspend fun unmark(habitId: Long, day: Long): Change? {
        val change = db.withTransaction {
            val before = dao.entry(habitId, day) ?: return@withTransaction null
            dao.removeEntry(habitId, day)
            if (dao.habit(habitId)?.kind != Kind.MEDICATION) close(day)
            Change(habitId, day, before, null)
        }
        changed()
        if (change != null) reopened(change)
        return change
    }

    /**
     * Records what happened with a day's medicine. "Taken" is written once: repeated taps, an old notification or
     * the widget return null and change nothing. Only [replace], used for corrections, overwrites it.
     */
    suspend fun dose(habitId: Long, day: Long, dose: Dose, at: Long = clock.millis(), replace: Boolean = false, keepNotice: Boolean = false): Change? {
        val change = db.withTransaction {
            val before = dao.entry(habitId, day)
            if (dao.habit(habitId)?.kind != Kind.MEDICATION || (before?.dose == Dose.TAKEN && !replace)) return@withTransaction null
            val entry = Entry(habitId, day, if (dose == Dose.TAKEN) 1 else 0, dose, at)
            dao.put(entry)
            Change(habitId, day, before, entry)
        }
        changed(finished = habitId.takeIf { day == today() && !keepNotice })
        // A restored garden must never have forgotten a pill, or it would invite a second one.
        if (change != null) refreshes.launch { keepCopy(today(), now = true) }
        return change
    }

    /** Takes a [change] back, the time included. It does nothing when something newer has been written since. */
    suspend fun undo(change: Change): Boolean {
        val medicine = dao.habit(change.habit)?.kind == Kind.MEDICATION
        val undone = db.withTransaction {
            if (dao.entry(change.habit, change.day) != change.written) return@withTransaction false
            if (change.before == null) dao.removeEntry(change.habit, change.day) else dao.put(change.before)
            if (!medicine) { close(change.day); settle(change.day) }
            true
        }
        changed(finished = change.habit.takeIf { undone && change.before?.dose == Dose.TAKEN && change.day == today() })
        if (undone) reopened(change)
        return undone
    }

    /** A pill that is not written down any more is asked about again, and the copy must not claim that it was taken. */
    private suspend fun reopened(change: Change) {
        if (dao.habit(change.habit)?.kind != Kind.MEDICATION) return
        refreshes.launch { keepCopy(today(), now = true) }
        if (change.day == today() && dao.entry(change.habit, change.day) == null) Reminders.catchUp(context, this, only = change.habit)
    }

    /** Closes the day's flower when the day is no longer complete. It opens as the same plant later. */
    private suspend fun close(day: Long) {
        val garden = on(day)
        val bloom = garden.bloomByDay[day] ?: return
        if (bloom.open && !shouldOpen(day, garden.plan, garden.entries, garden.strengthDays, garden.pauses)) dao.put(bloom.copy(open = false))
    }

    /** Saves a finished or stopped session, and counts it for the day's workout habit. Saved again after a correction, it stays one session. */
    suspend fun finish(session: Session, ladders: List<LadderState>): Marked? {
        db.withTransaction {
            dao.put(session.copy(id = dao.sessionId(session.day, session.at) ?: session.id))
            ladders.forEach { dao.put(it) }
            dao.removePref(Prefs.WORKOUT_DRAFT)
            dao.removePref(Prefs.WORKOUT_RUN)
        }
        val workout = dao.allHabits().firstOrNull { it.kind == Kind.WORKOUT && it.activeOn(session.day) } ?: return null
        return mark(workout.id, session.day, if (session.type == SessionType.FULL) 2 else 1)
    }

    /** Keeps a workout that is still going on. It is saved for real by [finish], or by [recover] after the app was closed. */
    suspend fun keepDraft(session: Session, run: SavedRun? = null) = db.withTransaction {
        dao.put(Pref(Prefs.WORKOUT_DRAFT, Json.encodeToString(session)))
        if (run != null) dao.put(Pref(Prefs.WORKOUT_RUN, Json.encodeToString(run)))
    }

    /** True while the user can still go on with an interrupted workout. */
    suspend fun canGoOn(): Boolean = dao.pref(Prefs.WORKOUT_RUN)?.let(SavedRun::read)?.recent(clock.millis()) == true

    /** Saves what was left of an interrupted workout. Returns false when there was none. */
    suspend fun recover(): Boolean {
        val draft = dao.pref(Prefs.WORKOUT_DRAFT) ?: return false
        finish(Json.decodeFromString<Session>(draft), emptyList())
        return true
    }

    suspend fun pause(from: Long, days: Int) {
        db.withTransaction {
            dao.put(Pref(Prefs.PAUSES, (parsePauses(dao.pref(Prefs.PAUSES)) + listOf(from..<from + days)).asText()))
            today().let { if (it in from..<from + days) settle(it) } // A day still to come gets its plant when it comes.
        }
        changed(reschedule = true)
    }

    /** Replaces all rests at once, to cancel a planned one or to take a change back. */
    suspend fun setPauses(pauses: List<LongRange>) {
        db.withTransaction { dao.put(Pref(Prefs.PAUSES, pauses.asText())); settle(today()) }
        changed(reschedule = true)
    }

    /** Ends a running pause so that the plan starts again on [today]. */
    suspend fun resume(today: Long) {
        val pauses = parsePauses(dao.pref(Prefs.PAUSES)).mapNotNull { if (today in it) (it.first..<today).takeIf { p -> !p.isEmpty() } else it }
        dao.put(Pref(Prefs.PAUSES, pauses.asText()))
        changed(reschedule = true)
    }

    suspend fun export(): String = withContext(Dispatchers.Default) {
        val all = snapshot()
        backupFormat.encodeToString(
            Snapshot(1, all.habits, all.entries, all.blooms, all.ladders, all.sessions, all.prefs.filterKeys { it !in HERE_ONLY }.map { Pref(it.key, it.value) }),
        )
    }

    /** A second copy next to the database, renewed once a day. */
    val copy = File(context.filesDir, "garden.json")
    private val copying = Mutex()

    /** Never on the caller's thread: a screen being left must not hold up whoever waits for the garden. */
    suspend fun keepCopy(today: Long, now: Boolean = false) = withContext(Dispatchers.IO) {
        copying.withLock {
            val written = Instant.ofEpochMilli(copy.lastModified()).atZone(ZoneId.systemDefault()).toLocalDateTime()
            if (dao.pref(Prefs.START) == null || !now && copy.exists() && today(written) >= today) return@withLock
            val text = export()
            // A full phone must not keep anyone from the list. The last copy stays, and the next visit tries again.
            AtomicFile(copy).run { runCatching { val out = startWrite(); runCatching { out.write(text.toByteArray()); finishWrite(out) }.onFailure { failWrite(out) } } }
        }
    }

    /** Android quietly swaps a damaged database for an empty one. If that happened, the last copy takes its place. */
    suspend fun restoreCopy(): Boolean = copying.withLock {
        dao.pref(Prefs.START) == null && copy.exists() && runCatching { import(copy.readText()) }.isSuccess
    }

    /** Reads a backup without changing anything. It throws when the file is not one. */
    fun read(text: String): Snapshot {
        val snapshot = backupFormat.decodeFromString<Snapshot>(text)
        require(snapshot.schema == 1) { "unknown backup version ${snapshot.schema}" }
        // Anything the app could not live with has to be found here, before the current data is replaced.
        val prefs = snapshot.prefs.associate { it.name to it.value }
        requireNotNull(prefs[Prefs.START]?.toLongOrNull()) { "not a garden backup" }
        require((prefs[Prefs.DAY_STARTS_AT] ?: "$DEFAULT_DAY_START").toInt() in 0..23)
        parsePauses(prefs[Prefs.PAUSES])
        snapshot.habits.forEach { it.daysOn(0) }
        require(snapshot.habits.all { it.reminder == null || it.reminder in 0 until 24 * 60 })
        require(snapshot.ladders.all { it.level in it.ladder.rungs.indices })
        require(snapshot.blooms.all { it.species in Flora.species.indices && it.variant in 0..2 })
        return snapshot
    }

    /** Replaces everything with a backup. A file that cannot be read leaves the current data untouched. */
    suspend fun import(text: String, undo: Boolean = false) = withContext(Dispatchers.Default) {
        val snapshot = read(text)
        db.withTransaction {
            val here = listOf(Prefs.BACKUP_FOLDER, Prefs.BACKUP_DAY, Prefs.SAVED_DAY, Prefs.LAST_ALARM, Prefs.TEST_ALARM).mapNotNull { name -> dao.pref(name)?.let { Pref(name, it) } } +
                listOfNotNull(dao.pref(Prefs.STOPPED_FOR_SYMPTOM)?.takeIf { !undo && it.toLongOrNull() != null }?.let { Pref(Prefs.STOPPED_FOR_SYMPTOM, it) }) // An older file knows nothing of the symptom.
            dao.clearHabits(); dao.clearEntries(); dao.clearBlooms(); dao.clearLadders(); dao.clearSessions(); dao.clearPrefs()
            dao.putAll(snapshot.habits, snapshot.entries, snapshot.blooms, snapshot.ladders, snapshot.sessions, snapshot.prefs.filter { it.name !in HERE_ONLY } + here)
        }
        changed(reschedule = true)
    }

    /** Gives the day its plant and opens it when the day is complete. Returns the plant only when it opens now. */
    private suspend fun settle(day: Long, garden: Garden? = null): Bloom? {
        val garden = garden ?: on(day)
        val open = shouldOpen(day, garden.plan, garden.entries, garden.strengthDays, garden.pauses)
        val before = garden.bloomByDay[day]
        if (before != null && (before.open || !open)) return null
        val found = dao.foundPlants().map { it.species to it.variant }.toSet()
        val keep = before?.takeIf { it.species to it.variant !in found }
        val (species, variant) = keep?.let { it.species to it.variant } ?: nextPlant(found, garden.prefs[Prefs.SEED]?.toLongOrNull() ?: 0, day)
        val bloom = Bloom(day, species, variant, open)
        dao.put(bloom)
        return bloom.takeIf { open }
    }

    private suspend fun changed(finished: Long? = null, reschedule: Boolean = false) {
        if (finished != null) Reminders.dismiss(context, this, finished)
        if (reschedule) Reminders.rescheduleAll(context, this)
        // Nobody should wait for the home screen: the check is celebrated first.
        refreshing = refreshes.launch { GardenWidget.refresh(context, this@Store) }
    }
    /** The last redraw of the widget. A receiver waits for it, because its process may end right after. */
    @Volatile var refreshing: Job? = null
        private set
    internal val refreshes = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    companion object {
        /** What only makes sense on this phone and stays out of a backup. */
        private val HERE_ONLY = setOf(Prefs.WORKOUT_DRAFT, Prefs.WORKOUT_RUN, Prefs.BACKUP_FOLDER, Prefs.BACKUP_DAY, Prefs.SAVED_DAY, Prefs.LAST_ALARM, Prefs.TEST_ALARM)
        private val backupFormat = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        @Volatile private var instance: Store? = null
        fun get(context: Context): Store = instance ?: synchronized(this) {
            instance ?: context.applicationContext.let { Store(it, Db.open(it)) }.also { instance = it }
        }
    }
}
