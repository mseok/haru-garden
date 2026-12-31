package dev.mseok.harugarden

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.mseok.harugarden.data.Change
import dev.mseok.harugarden.data.DEFAULT_DAY_START
import dev.mseok.harugarden.data.Dose
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.Marked
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.data.Snapshot
import dev.mseok.harugarden.data.Store
import dev.mseok.harugarden.data.clock
import dev.mseok.harugarden.data.logicalDay
import dev.mseok.harugarden.flora.Flora
import dev.mseok.harugarden.system.Anki
import dev.mseok.harugarden.system.AnkiStatus
import dev.mseok.harugarden.system.Chime
import dev.mseok.harugarden.system.GardenWidget
import dev.mseok.harugarden.system.Reminders
import dev.mseok.harugarden.system.WeeklyBackup
import dev.mseok.harugarden.ui.DoseQuestion
import dev.mseok.harugarden.ui.checked
import dev.mseok.harugarden.ui.doseReceipt
import dev.mseok.harugarden.ui.josa
import dev.mseok.harugarden.ui.questionBefore
import dev.mseok.harugarden.ui.removed
import dev.mseok.harugarden.ui.shortDate
import dev.mseok.harugarden.workout.GO_ON_WITHIN
import dev.mseok.harugarden.workout.WorkoutRun
import java.time.Duration
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A flower or a return to celebrate. [id] makes two equal celebrations in a row distinct. */
data class Celebration(val id: Int, val marked: Marked)

/** [take] when "먹었어요" was already pressed there but the day or the time has to be asked. */
data class Wanted(val habit: Long, val day: Long?, val take: Boolean)

/** One line at the bottom of the screen, with at most one thing to do about it. */
data class Toast(val text: String, val action: String? = null, val onAction: () -> Unit = {})

/** What is looked at more closely in a sheet over the current screen. */
sealed interface Look {
    data class Day(val day: Long) : Look
    /** In the newest colour it was met in, unless [variant] asks for another. */
    data class Flower(val species: Int, val variant: Int? = null) : Look
}

class AppModel(app: Application) : AndroidViewModel(app) {
    val store = Store.get(app)
    val garden: StateFlow<Garden?> = store.garden.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val today = MutableStateFlow(logicalDay(LocalDateTime.now(clock), DEFAULT_DAY_START))
    val anki = MutableStateFlow<AnkiStatus?>(null)
    val celebration = MutableStateFlow<Celebration?>(null)
    /** What the user came for from a notification or the widget. */
    val wanted = MutableStateFlow<Wanted?>(null)
    private val said = Channel<Toast?>(Channel.CONFLATED)
    /** What to say at the bottom of the screen. Null takes away what is still there. */
    val toasts = said.receiveAsFlow()
    /** Kept here so that turning the phone does not replay a celebration. */
    var lastCelebrated = 0
    private var backupFailed = 0L

    var tab by mutableStateOf(Tab.TODAY)
    val pages = mutableStateListOf<Page>()
    fun open(page: Page) { look = null; pages += page }
    fun close() { pages.removeLastOrNull() }

    var look by mutableStateOf<Look?>(null)
    /** Something about a dose that only the user can answer. */
    var question by mutableStateOf<DoseQuestion?>(null)

    /** The workout in progress. It stays until its summary is closed. */
    var run by mutableStateOf<WorkoutRun?>(null)

    /** Back to today's list, unless a workout is running. */
    fun goHome() {
        if (Page.Workout in pages && run != null && run?.summary == null) return
        pages.clear()
        look = null
        tab = Tab.TODAY
    }

    fun say(text: String, action: String? = null, onAction: () -> Unit = {}) { said.trySend(Toast(text, action, onAction)) }
    private fun say(text: String, change: Change) = say(text, "되돌리기") { act { undo(change) } }

    init {
        viewModelScope.launch {
            today.value = store.today()
            closeOldWorkout()
        }
        // Turns the page while the app is left open over the start of a day. Every return to the app checks it too.
        viewModelScope.launch {
            garden.filterNotNull().map { it.dayStartsAt }.distinctUntilChanged().collectLatest { hour ->
                while (true) {
                    val now = LocalDateTime.now(clock)
                    today.value = logicalDay(now, hour)
                    delay(Duration.between(now, now.minusHours(hour.toLong()).toLocalDate().plusDays(1).atTime(hour, 0)).toMillis() + 500)
                }
            }
        }
    }

    /** A workout left more than two hours ago is over, and what was done is saved. Until then it waits, even after Android closed the app. */
    private suspend fun closeOldWorkout() {
        if (store.canGoOn()) return
        val left = run?.takeIf { it.summary == null }
        if (left != null && (left.leftAt == 0L || clock.millis() - left.leftAt < GO_ON_WITHIN)) return // Too short to be kept, but still on the screen.
        run = run?.takeIf { it.summary != null }
        if (!store.recover()) return
        say("지난번에 하다 만 운동을 기록해 뒀어요.")
        revealUnseen()
    }

    /** Writes down a workout that is still going on, in case Android closes the app. */
    fun keep(run: WorkoutRun) { run.draft()?.let { draft -> val all = run.save(clock.millis()); viewModelScope.launch { store.keepDraft(draft, all) } } }

    fun refresh() = viewModelScope.launch {
        today.value = store.today()
        closeOldWorkout()
        syncAnki()
        revealUnseen()
        store.keepCopy(today.value)
        val prefs = garden.value?.prefs.orEmpty()
        if (backupFailed != today.value && WeeklyBackup.run(getApplication(), store, prefs[Prefs.BACKUP_FOLDER], prefs[Prefs.BACKUP_DAY]?.toLongOrNull() ?: 0, today.value) == false) {
            backupFailed = today.value // Said once a day, not on every visit.
            say("백업 폴더에 저장하지 못했어요. 설정에서 폴더를 다시 골라 주세요.")
        }
    }

    /** A flower opened by the widget, a notification button or a change of plan still gets its moment, even the day after. */
    private suspend fun revealUnseen() {
        store.unseenBloom(today.value)?.let { celebrate(Marked(0, it), it.day) }
    }

    private suspend fun syncAnki() {
        val news = Anki.sync(getApplication(), store)
        anki.value = news.status
        celebrate(news.today)
        val filled = news.yesterday ?: return
        celebrate(filled, today.value - 1)
        if (filled.opened == null) say("어제 Anki ${news.cards}장을 적어뒀어요", filled.change ?: return)
    }

    /** For one-off changes that need no answer. */
    fun act(change: suspend Store.() -> Unit) = viewModelScope.launch { store.change(); revealUnseen() }

    /** "먹었어요" was pressed. It is written down at once, unless the hour leaves open which day or what time is meant. */
    fun take(habit: Habit) {
        val garden = garden.value ?: return
        if (garden.entry(habit.id, today.value)?.dose == Dose.TAKEN) { look = Look.Day(today.value); return }
        question = questionBefore(habit, today.value, garden.dayStartsAt, LocalDateTime.now(clock))
        if (question == null) dose(habit, today.value, Dose.TAKEN)
    }

    fun dose(habit: Habit, day: Long, dose: Dose, at: Long = clock.millis(), replace: Boolean = false) = viewModelScope.launch {
        store.dose(habit.id, day, dose, at, replace)?.let { say(doseReceipt(habit.name, day, today.value, dose, if (dose == Dose.TAKEN) at else 0), it) }
    }

    fun check(habit: Habit, day: Long = today.value) = viewModelScope.launch {
        // Filled in on another day, it happened at a time nobody wrote down.
        val marked = store.mark(habit.id, day, at = if (day == today.value) clock.millis() else 0) ?: return@launch
        celebrate(marked, day)
        // The flower that opens is the answer already. Any other check says what it did, and how to take it back.
        if (marked.opened != null && day == today.value) said.trySend(null)
        else say(checked(habit.name, day, today.value) + marked.opened?.let { ". ${josa(Flora.species[it.species].name, "을", "를")} 만났어요" }.orEmpty(), marked.change ?: return@launch)
    }

    fun uncheck(habit: Habit, day: Long = today.value) = viewModelScope.launch {
        store.unmark(habit.id, day)?.let { say(removed(habit.name, day, today.value), it) }
    }

    fun celebrate(marked: Marked?, day: Long = today.value) {
        if (marked == null) return
        val bloom = marked.opened
        if (bloom != null) setPref(Prefs.SEEN_BLOOM, "${maxOf(bloom.day, garden.value?.prefs?.get(Prefs.SEEN_BLOOM)?.toLongOrNull() ?: 0)}")
        if (day == today.value) celebration.value = Celebration((celebration.value?.id ?: 0) + 1, marked)
        else if (bloom == null) return
        else if (look == null) say("${shortDate(day)}에 ${josa(Flora.species[bloom.species].name, "을", "를")} 만났어요", "보기") { look = Look.Day(day) }
        if (garden.value?.flag(Prefs.SOUND) != false) viewModelScope.launch(Dispatchers.Default) {
            if (bloom != null) Chime.bloom() else Chime.check(marked.done)
        }
    }

    private val saving = Mutex()
    /** Ends the workout, or its summary, with the number to call, and closes the next one until a doctor has heard about it. */
    fun feelsWrong(run: WorkoutRun) { setPref(Prefs.STOPPED_FOR_SYMPTOM, "${run.day}"); run.feelsWrong() }

    /** Saves the finished workout, and again after each correction, always the last one last. */
    fun finish(run: WorkoutRun) {
        val session = run.summary?.session ?: return
        val ladders = run.ladders()
        viewModelScope.launch {
            val marked = saving.withLock { store.finish(session, ladders) } ?: return@launch
            delay(1_500) // First the voice says that it is over.
            celebrate(marked, session.day)
        }
    }

    fun setPref(name: String, value: String) = viewModelScope.launch {
        store.setPref(name, value)
        if (name == Prefs.DAY_STARTS_AT) {
            today.value = store.today()
            Reminders.rescheduleAll(getApplication(), store)
            GardenWidget.refresh(getApplication())
        }
        if (name == Prefs.EVENING) Reminders.rescheduleAll(getApplication(), store)
        if (name == Prefs.STOPPED_FOR_SYMPTOM) GardenWidget.refresh(getApplication())
    }

    fun export(to: Uri) = viewModelScope.launch {
        say(runCatching {
            val text = store.export()
            withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openOutputStream(to, "wt")!!.use { it.write(text.toByteArray()) }
            }
            store.setPref(Prefs.SAVED_DAY, "${today.value}")
        }.fold({ "백업 파일을 저장했어요." }, { "저장하지 못했어요. 다른 폴더를 골라 주세요." }))
    }

    /** Looks into a backup file and hands its text and content to [use]. Nothing is changed yet. */
    fun readBackup(from: Uri, use: (String, Snapshot) -> Unit) = viewModelScope.launch {
        runCatching {
            withContext(Dispatchers.IO) { getApplication<Application>().contentResolver.openInputStream(from)!!.use { it.readBytes().decodeToString() }.let { it to store.read(it) } }
        }.fold({ use(it.first, it.second) }, { say("하루정원 백업 파일이 아니에요. 지금 기록은 그대로예요.") })
    }

    /** Replaces everything with a backup that was read before. What was here can be brought back as long as the message stands. */
    fun restore(text: String, undo: Boolean = false): Job = viewModelScope.launch {
        val before = store.export().takeIf { garden.value?.start != null }
        store.import(text, undo)
        store.keepCopy(store.today(), now = true) // Or the weekly file would still get what was here before.
        refresh()
        say("백업을 불러왔어요", if (before == null) null else "되돌리기") { restore(before!!, undo = true) }
    }

    /** Saves to [folder] now and from then on once a week. A folder that cannot be written to is not kept. */
    fun backUpWeekly(folder: Uri) = viewModelScope.launch {
        val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { getApplication<Application>().contentResolver.takePersistableUriPermission(folder, access) }
        store.keepCopy(today.value, now = true)
        val saved = WeeklyBackup.run(getApplication(), store, "$folder", last = 0, today.value) == true
        if (saved) store.setPref(Prefs.BACKUP_FOLDER, "$folder")
        say(if (saved) "저장했어요. 이제 매주 한 번 저절로 저장할게요." else "이 폴더에는 저장할 수 없어요. 다른 폴더를 골라 주세요.")
    }
}
