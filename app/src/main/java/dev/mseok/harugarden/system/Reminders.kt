package dev.mseok.harugarden.system

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobScheduler
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.os.Build
import androidx.compose.ui.graphics.toArgb
import dev.mseok.harugarden.MainActivity
import dev.mseok.harugarden.R
import dev.mseok.harugarden.data.Change
import dev.mseok.harugarden.data.Dose
import dev.mseok.harugarden.data.Entry
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.data.Store
import dev.mseok.harugarden.data.clock
import dev.mseok.harugarden.data.logicalDay
import dev.mseok.harugarden.data.sinceDayStart
import dev.mseok.harugarden.ui.DoseQuestion
import dev.mseok.harugarden.ui.LightMed
import dev.mseok.harugarden.ui.checked
import dev.mseok.harugarden.ui.date
import dev.mseok.harugarden.ui.doseReceipt
import dev.mseok.harugarden.ui.habitIcon
import dev.mseok.harugarden.ui.josa
import dev.mseok.harugarden.ui.questionBefore
import dev.mseok.harugarden.ui.seasonColors
import dev.mseok.harugarden.ui.shortDate
import dev.mseok.harugarden.ui.weekday
import dev.mseok.harugarden.ui.whenBefore
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

private const val SECOND_AFTER_MINUTES = 60
private const val LATER_MINUTES = 15
private const val RECEIPT_MILLIS = 15_000L
private const val SETTLES_MILLIS = 1_000L
/** The day is closed a moment before it ends, while AnkiDroid still counts it as today. */
private const val CLOSING_SECONDS = 20L

/**
 * What the evening check-in asks about: records only the user can add, medicine first. Whatever has its own reminder
 * still to come is left to that, and Anki ([ankiAnswers]) and the workout write themselves down.
 */
fun openTonight(garden: Garden, today: Long, minuteOfDay: Int, ankiAnswers: Boolean): List<Habit> {
    fun waited(habit: Habit) = habit.reminder?.let { sinceDayStart(minuteOfDay, garden.dayStartsAt) - sinceDayStart(it, garden.dayStartsAt) } ?: Int.MAX_VALUE
    fun open(habit: Habit) = garden.entry(habit.id, today) == null
    val medicine = garden.habits.filter { it.kind == Kind.MEDICATION && it.activeOn(today) && open(it) && waited(it) > SECOND_AFTER_MINUTES }
    if (garden.pauses.any { today in it }) return medicine
    return medicine + garden.due(today).filter { (it.kind == Kind.HABIT || it.kind == Kind.ANKI && !ankiAnswers) && open(it) && waited(it) >= 0 }
}

/**
 * One alarm per habit for its next reminder time, set again each time it rings. Medicine gets one second reminder
 * an hour later if there is still no record. If the user wishes, one quiet notification in the evening asks about
 * what is still open. Every answer can be given in the notification, which then turns into a receipt.
 */
object Reminders {
    const val RING = "dev.mseok.harugarden.RING"
    const val NEW_DAY = "dev.mseok.harugarden.NEW_DAY"
    const val EVENING = "dev.mseok.harugarden.EVENING"
    /** Asks AnkiDroid and draws the widget again, the next time the phone is awake anyway. */
    const val LOOK = "dev.mseok.harugarden.LOOK"
    const val DONE = "dev.mseok.harugarden.DONE"
    const val LATER = "dev.mseok.harugarden.LATER"
    const val UNDO = "dev.mseok.harugarden.UNDO"
    const val HABIT = "habit"
    /** The day a notification or a widget was about when it was shown. */
    const val DAY = "day"
    /** "먹었어요" was pressed outside the app, but the app has to ask which day or what time is meant. */
    const val TAKE = "take"
    private const val SECOND = "second"
    private const val SNOOZED = "snoozed"
    private const val EXPECTED = "expected"
    private const val TEST = "test"
    // The answers a button carries.
    internal const val TONIGHT = "tonight"
    internal const val DOSE = "dose"
    internal const val AT = "at"
    internal const val EARLIER = "earlier"
    internal const val NOW = "now"
    internal const val OF_DAY = "ofDay"
    internal const val BEFORE = "before"
    internal const val WRITTEN = "written"
    private const val TEST_ID = -1
    internal const val TONIGHT_ID = -2

    /** Made at the start of the app, so that they can be set up in the phone's settings before anything has rung. */
    fun channels(context: Context) = context.getSystemService(NotificationManager::class.java).createNotificationChannels(
        listOf(
            NotificationChannel("medicine", "약 알림", NotificationManager.IMPORTANCE_HIGH).apply { description = "약 먹을 시간에, 그리고 한 시간 뒤에도 기록이 없으면 한 번 더" },
            NotificationChannel("habits", "습관 알림", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "습관, Anki, 운동에 정해둔 시간" },
            NotificationChannel("evening", "저녁에 한 번 묻기", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "저녁에 한 번, 안 적은 것이 있을 때만 소리 없이"
                setSound(null, null)
                enableVibration(false)
            },
        ).onEach { it.lockscreenVisibility = Notification.VISIBILITY_PRIVATE },
    )

    // ------------------------------------------------------------ alarms

    /** Rebuilds every alarm from the database. Safe to call at any time and as often as needed. */
    suspend fun rescheduleAll(context: Context, store: Store) {
        val now = LocalDateTime.now(clock)
        val today = store.today(now)
        val garden = store.on(today)
        if (garden.start == null) return
        fun next(minute: Int) = now.toLocalDate().atStartOfDay().plusMinutes(minute.toLong()).let { if (it > now) it else it.plusDays(1) }
        for (habit in garden.habits) {
            val time = habit.reminder
            if (time == null || !habit.activeOn(today)) {
                alarms(context).cancel(ring(context, habit.id, false))
                alarms(context).cancel(ring(context, habit.id, true))
                cancel(context, habit.id.toInt())
            } else {
                val next = next(time)
                val at = next.millis()
                if (logicalDay(next, garden.dayStartsAt) == today) alarms(context).cancel(ring(context, habit.id, true)) // Moved to later today.
                wake(context, at, ring(context, habit.id, false, at))
            }
        }
        val evening = garden.prefs[Prefs.EVENING]?.toIntOrNull()?.let { next(it).millis() }
        if (evening != null) wake(context, evening, broadcast(context, Intent(EVENING).putExtra(EXPECTED, evening), 2)) else alarms(context).cancel(broadcast(context, Intent(EVENING), 2))
        wake(context, dayEnd(now.plusSeconds(CLOSING_SECONDS), garden.dayStartsAt).minusSeconds(CLOSING_SECONDS).millis(), broadcast(context, Intent(NEW_DAY), 1))
        // From midnight on the widget has to ask which day a pill belongs to.
        alarms(context).set(AlarmManager.RTC, now.toLocalDate().plusDays(1).atStartOfDay().millis(), broadcast(context, Intent(LOOK), 3))
    }

    /** Another reminder for the same [day], either the second one or the one the user asked for with "later". */
    private fun setAgain(context: Context, habit: Long, day: Long, minutes: Int, snoozed: Boolean) {
        val at = LocalDateTime.now(clock).plusMinutes(minutes.toLong()).millis()
        wake(context, at, ring(context, habit, true, at, day, snoozed))
    }

    private fun wake(context: Context, at: Long, intent: PendingIntent) {
        if (Build.VERSION.SDK_INT < 31 || alarms(context).canScheduleExactAlarms()) {
            alarms(context).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        } else {
            alarms(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    /** AnkiDroid was opened. Nobody says when the cards are done, so this looks twice, without waking the phone. */
    fun lookLater(context: Context) = listOf(10, 30).forEachIndexed { i, minutes ->
        alarms(context).set(AlarmManager.RTC, clock.millis() + minutes * 60_000L, broadcast(context, Intent(LOOK), 4 + i))
    }

    /** Draws the widget again at [at], if the phone is awake then. */
    fun lookAt(context: Context, at: Long) {
        val look = broadcast(context, Intent(LOOK), 7)
        if (Build.VERSION.SDK_INT < 31 || alarms(context).canScheduleExactAlarms()) alarms(context).setExact(AlarmManager.RTC, at, look) else alarms(context).set(AlarmManager.RTC, at, look)
    }

    /** Rings once after [seconds], so that anyone can see whether reminders get through. The answer goes to [Prefs.TEST_ALARM]. */
    fun test(context: Context, seconds: Long = 10) {
        CoroutineScope(Dispatchers.Default).launch {
            val at = clock.millis() + seconds * 1_000
            Store.get(context).setPref(Prefs.TEST_ALARM, "$at~0")
            wake(context, at, broadcast(context, Intent(RING).putExtra(TEST, true).putExtra(EXPECTED, at), 6))
        }
    }

    // ------------------------------------------------------------ what happens when one goes off

    suspend fun onRing(context: Context, store: Store, intent: Intent) {
        val rang = "${intent.getLongExtra(EXPECTED, 0)}~${clock.millis()}"
        if (intent.getBooleanExtra(TEST, false)) {
            store.setPref(Prefs.TEST_ALARM, rang)
            return testNotice(context)
        }
        val habit = store.habit(intent.getLongExtra(HABIT, 0)) ?: return
        val second = intent.getBooleanExtra(SECOND, false)
        runCatching { store.setPref(Prefs.LAST_ALARM, rang) } // A full phone cannot write, but it can ring.
        if (!second) rescheduleAll(context, store)
        val today = store.today()
        val garden = store.on(today)
        if (meantFor(intent, garden) < today) return
        if (second && intent.getLongExtra(DAY, 0) != today) return // The day changed meanwhile. Asking now would be about the wrong dose.
        val status = if (habit.kind == Kind.ANKI) Anki.sync(context, store).status else null
        if (isWaiting(store, garden, habit, today, status, again = second)) {
            Notice(context, garden, today, habit).remind(again = second, alert = true, status)
            if (habit.kind == Kind.MEDICATION && (!second || intent.getBooleanExtra(SNOOZED, false))) {
                setAgain(context, habit.id, today, SECOND_AFTER_MINUTES, snoozed = false)
            }
        }
        // The phone is awake now, so this costs no wake-up of its own. The medicine did not wait for it.
        if (status == null) Anki.catchUp(context, store)
        if (second) GardenWidget.refresh(context, store) // Its button now has to ask when the pill was taken.
    }

    suspend fun onEvening(context: Context, store: Store, intent: Intent) {
        rescheduleAll(context, store)
        Anki.catchUp(context, store)
        val today = store.today()
        if (meantFor(intent, store.on(today)) >= today) askTonight(context, store)
    }

    /** The day an alarm was set for. Hours late, it would ask about a day that has only just begun. */
    private fun meantFor(intent: Intent, garden: Garden): Long = intent.getLongExtra(EXPECTED, 0).let { if (it == 0L) Long.MAX_VALUE else logicalDay(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()), garden.dayStartsAt) }

    /** Rings just before the day ends. AnkiDroid is asked about it for the last time, and then the new day is laid out. */
    suspend fun onNewDay(context: Context, store: Store) {
        Anki.catchUp(context, store)
        val now = LocalDateTime.now(clock)
        val left = Duration.between(now, dayEnd(now, store.on(store.today(now)).dayStartsAt))
        // When this comes late, the timers have cleared the old day, and a reminder of the new one may be there already.
        if (left.seconds <= CLOSING_SECONDS) { dismissAll(context); delay(left.toMillis() + 100) }
        rescheduleAll(context, store)
        GardenWidget.refresh(context, store)
        // Someone who only uses the widget and the notifications never opens the app for days.
        val today = store.today()
        val prefs = store.on(today).prefs
        store.keepCopy(today)
        WeeklyBackup.run(context, store, prefs[Prefs.BACKUP_FOLDER], prefs[Prefs.BACKUP_DAY]?.toLongOrNull() ?: 0, today)
    }

    /** After a restart, a flight or an undone record: remind once about anything whose time has passed since the day began. */
    suspend fun catchUp(context: Context, store: Store, only: Long? = null) {
        val now = LocalDateTime.now(clock)
        val today = store.today(now)
        val garden = store.on(today)
        if (only != null && isShown(context, TONIGHT_ID)) return askTonight(context, store) // One question about one pill.
        val passed = sinceDayStart(now.hour * 60 + now.minute, garden.dayStartsAt)
        garden.habits.filter { (only == null || it.id == only) && it.reminder != null && sinceDayStart(it.reminder, garden.dayStartsAt) < passed }.forEach {
            val status = if (it.kind == Kind.ANKI) Anki.sync(context, store).status else null
            if (!isWaiting(store, garden, it, today, status, again = true)) return@forEach
            Notice(context, garden, today, it).remind(again = false, alert = !isShown(context, it.id.toInt()), status)
            if (it.kind == Kind.MEDICATION) setAgain(context, it.id, today, SECOND_AFTER_MINUTES, snoozed = false)
        }
    }

    /** Whether there is still something to remind of. "Not taken" is answer enough when asked [again]. [garden] may be older than what AnkiDroid just said. */
    private suspend fun isWaiting(store: Store, garden: Garden, habit: Habit, today: Long, anki: AnkiStatus?, again: Boolean): Boolean {
        if (!habit.activeOn(today) || store.entry(habit.id, today).let { it != null && (again || it.dose != Dose.NOT_TAKEN) }) return false
        if (habit.kind == Kind.MEDICATION) return true
        if (garden.pauses.any { today in it } || garden.due(today).none { it.id == habit.id }) return false
        return (anki as? AnkiStatus.Ready)?.due != 0
    }

    /** A button in a notification was pressed. */
    suspend fun onAction(context: Context, store: Store, intent: Intent) {
        val habit = store.habit(intent.getLongExtra(HABIT, 0)) ?: return
        val now = LocalDateTime.now(clock)
        val today = store.today(now)
        val garden = store.on(today)
        val day = intent.getLongExtra(DAY, 0)
        val notice = Notice(context, garden, today, habit, tonight = intent.getBooleanExtra(TONIGHT, false))
        // An impatient second tap must not hit what the first one put in its place: the way back, a day, or the next pill.
        if (answered.let { (id, at) -> id == notice.id && clock.millis() - at in 0 until SETTLES_MILLIS }) return
        when {
            intent.action == LATER -> { cancel(context, notice.id); if (day == today) setAgain(context, habit.id, day, LATER_MINUTES, snoozed = true) }
            day != today -> notice.stale(day) // Left over from another day: never guess which day was meant.
            intent.action == UNDO -> undo(context, store, notice, intent)
            habit.kind != Kind.MEDICATION -> {
                val marked = store.mark(habit.id, today, keepNotice = true)
                val said = if (marked == null) "${habit.name}, 이미 체크되어 있어요" else checked(habit.name, today, today) + if (marked.opened == null) "" else ". 오늘 꽃이 피었어요"
                notice.answered(store, said, marked?.change)
            }
            else -> {
                val dose = Dose.valueOf(intent.getStringExtra(DOSE) ?: Dose.TAKEN.name)
                val ofDay = intent.getLongExtra(OF_DAY, 0).takeIf { it != 0L }
                val at = intent.getStringExtra(AT)
                val question = if (dose == Dose.TAKEN && ofDay == null) questionBefore(habit, today, garden.dayStartsAt, now) else null
                when {
                    question is DoseQuestion.WhichDay -> {
                        val free = listOf(today, today + 1).filter { store.entry(habit.id, it)?.dose != Dose.TAKEN }
                        if (free.isEmpty()) notice.answered(store, "${habit.name}, 이미 먹었다고 적혀 있어요", null) else notice.askDay(free, at)
                    }
                    question != null && at == null -> notice.askTime()
                    else -> {
                        val time = if (dose != Dose.TAKEN || at == EARLIER || at == null && ofDay == today && whenBefore(habit, today, garden.dayStartsAt, now) != null) 0 else clock.millis()
                        val change = store.dose(habit.id, ofDay ?: today, dose, time, keepNotice = true)
                        if (dose == Dose.TAKEN && (ofDay ?: today) == today) alarms(context).cancel(ring(context, habit.id, true))
                        notice.answered(store, if (change == null) "${habit.name}, 이미 먹었다고 적혀 있어요" else doseReceipt(habit.name, ofDay ?: today, today, dose, time), change)
                    }
                }
            }
        }
        answered = notice.id to clock.millis()
    }
    /** The notification that was answered last, and when. */
    @Volatile internal var answered = 0 to 0L

    private suspend fun undo(context: Context, store: Store, notice: Notice, intent: Intent) {
        fun entry(name: String) = intent.getStringExtra(name)?.let { Json.decodeFromString<Entry>(it) }
        val undone = store.undo(Change(notice.habit.id, intent.getLongExtra(OF_DAY, 0), entry(BEFORE), entry(WRITTEN)))
        when {
            !undone -> notice.answered(store, "그 뒤에 기록이 바뀌어서 그대로 두었어요", null)
            notice.tonight -> askTonight(context, store)
            store.entry(notice.habit.id, notice.today).let { it == null || it.dose == Dose.NOT_TAKEN } -> {
                notice.remind(again = false, alert = false)
                if (notice.habit.kind == Kind.MEDICATION) setAgain(context, notice.habit.id, notice.today, SECOND_AFTER_MINUTES, snoozed = false)
            }
            else -> cancel(context, notice.id)
        }
    }

    /** Shows what an answer led to, and in the evening what is left to ask. */
    private suspend fun Notice.answered(store: Store, said: String, change: Change?) {
        if (tonight) { cancel(context, habit.id.toInt()); return askTonight(context, store, this, said, change) }
        receipt(said, change)
        if (isShown(context, TONIGHT_ID)) askTonight(context, store)
    }

    /** One quiet question about what is still open today, which moves on to the next with every answer. */
    private suspend fun askTonight(context: Context, store: Store, last: Notice? = null, said: String? = null, change: Change? = null) {
        val now = LocalDateTime.now(clock)
        val today = store.today(now)
        val garden = store.on(today)
        val open = openTonight(garden, today, now.hour * 60 + now.minute, Anki.linked(context))
        val undo = change?.let { last?.undo(it) }
        val first = open.firstOrNull()?.let { Notice(context, garden, today, it, tonight = true) }
        when {
            first != null && first.habit.kind == Kind.MEDICATION -> {
                cancel(context, first.habit.id.toInt()) // One question about one pill.
                first.askDose(said, undo)
            }
            first != null -> first.askHabits(open, said, undo)
            said != null -> last?.receipt(said, change)
            else -> cancel(context, TONIGHT_ID)
        }
    }

    private fun testNotice(context: Context) {
        if (!mayNotify(context)) return
        channels(context)
        context.getSystemService(NotificationManager::class.java).notify(
            TEST_ID,
            Notification.Builder(context, "medicine").setSmallIcon(R.drawable.ic_leaf).setColor(leaf(LocalDateTime.now(clock).monthValue))
                .setContentTitle("알림이 잘 도착했어요").setContentText("정해둔 시간에도 이렇게 알려드릴게요.").setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).setAutoCancel(true).build(),
        )
    }

    /** Something was recorded in the app or from the widget, so nothing has to be asked about it any more. The evening goes on with what is left. */
    suspend fun dismiss(context: Context, store: Store, habit: Long) { cancel(context, habit.toInt()); if (isShown(context, TONIGHT_ID)) askTonight(context, store) }
    fun dismissAll(context: Context) = context.getSystemService(NotificationManager::class.java).cancelAll()
    internal fun cancel(context: Context, id: Int) = context.getSystemService(NotificationManager::class.java).cancel(id)
    private fun isShown(context: Context, id: Int) = context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == id }

    internal fun mayNotify(context: Context) = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    internal fun leaf(month: Int) = seasonColors(month, dark = false).leaf.toArgb()
    /** When the day that [now] belongs to is over. */
    internal fun dayEnd(now: LocalDateTime, startsAt: Int): LocalDateTime = now.minusHours(startsAt.toLong()).toLocalDate().plusDays(1).atTime(startsAt, 0)

    private fun alarms(context: Context) = context.getSystemService(AlarmManager::class.java)
    private fun LocalDateTime.millis() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    // The codes are those of version 1, so that alarms set before an update are replaced and not doubled.
    private fun ring(context: Context, habit: Long, second: Boolean, expected: Long = 0, day: Long = 0, snoozed: Boolean = false) = broadcast(
        context,
        Intent(RING).putExtra(HABIT, habit).putExtra(SECOND, second).putExtra(EXPECTED, expected).putExtra(DAY, day).putExtra(SNOOZED, snoozed),
        habit.toInt() * 10 + (if (second) 1 else 0) + 100,
    )
    internal fun broadcast(context: Context, intent: Intent, code: Int) = PendingIntent.getBroadcast(
        context, code, intent.setClass(context, ReminderReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** The one notification about [habit], or the evening's. Each state takes the place of the one before, without a sound. */
private class Notice(val context: Context, private val garden: Garden, val today: Long, val habit: Habit, val tonight: Boolean = false) {
    private val medicine = habit.kind == Kind.MEDICATION
    val id = if (tonight) Reminders.TONIGHT_ID else habit.id.toInt()

    /** [again] when it was asked before. From then on "taken" can mean some time ago. */
    fun remind(again: Boolean, alert: Boolean, anki: AnkiStatus? = null) {
        val later = button("${LATER_MINUTES}분 뒤", 2, Reminders.LATER)
        val anchor = habit.anchor.takeIf { it.isNotBlank() }?.let { "$it 챙겨요." }
        when (habit.kind) {
            Kind.MEDICATION -> if (again || questionBefore(habit, today, garden.dayStartsAt, LocalDateTime.now(clock)) is DoseQuestion.When) {
                post(habit.name, "아직 오늘 기록이 없어요.", listOf(taken("방금 먹었어요", 0, Reminders.NOW), taken("아까 먹었어요", 1, Reminders.EARLIER), later), alert = alert)
            } else post(habit.name, anchor ?: "아직 오늘 기록이 없어요.", listOf(taken("먹었어요", 0), later), alert = alert)
            Kind.ANKI -> {
                val door = Anki.launchIntent(context)?.let {
                    PendingIntent.getActivity(context, code(8), Intent(context, AnkiDoor::class.java).putExtra(Reminders.HABIT, habit.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                }
                val cards = (anki as? AnkiStatus.Ready)?.let { if (it.due > habit.minCards) "카드 ${it.due}장 · ${habit.minCards}장이면 충분해요" else "카드 ${it.due}장이면 끝나요" }
                val check = button("했어요", 0).takeIf { anki !is AnkiStatus.Ready } // AnkiDroid does not say it, so the user has to.
                post(habit.name, cards ?: anchor ?: "오늘 카드를 볼 시간이에요.", listOfNotNull(door?.let { Notification.Action.Builder(null, "Anki 열기", it).build() }, check, later), door ?: app(), alert)
            }
            Kind.WORKOUT -> post(habit.name, anchor ?: "짧게 해도 오늘 운동으로 쳐요.", listOf(Notification.Action.Builder(null, "운동 열기", app()).build(), later), alert = alert)
            Kind.HABIT -> post(habit.name, anchor ?: "오늘 꽃에 물 줄 시간이에요.", listOf(button("했어요", 0), later), alert = alert)
        }
    }

    /** After midnight it is unclear which day a pill belongs to. [at] is what was answered about the time. */
    fun askDay(days: List<Long>, at: String?) = post(
        "어느 날 ${habit.name}인가요?", "자정이 지나서 한 번 확인할게요.",
        days.map { day -> taken("${weekday(day)}요일 약 (${shortDate(day)})", if (day == today) 4 else 5, at) { putExtra(Reminders.OF_DAY, day) } }, app(take = true),
    )

    /** Long after the reminder "taken" need not mean "taken just now". The app offers a clock. */
    fun askTime() = post(
        "${josa(habit.name, "을", "를")} 언제 먹었나요?", "시간이 꽤 지나서 한 번 확인할게요.",
        listOf(taken("방금 먹었어요", 0, Reminders.NOW), taken("아까 먹었어요", 1, Reminders.EARLIER), Notification.Action.Builder(null, "시간 고르기", app(take = true)).build()), app(take = true),
    )

    /** A record for the day, not a reminder: nothing here may sound like an invitation to take the pill now. */
    fun askDose(said: String?, undo: Notification.Action?) = post(
        "오늘 ${habit.name} 기록이 비어 있어요",
        listOfNotNull(said?.let { "$it." }, "먹었든 안 먹었든 있는 그대로 적어두면 돼요.", habit.note.takeIf { it.isNotBlank() }?.let { "내가 적어둔 안내: $it" }).joinToString("\n"),
        listOfNotNull(
            undo, taken("아까 먹었어요", 1, Reminders.EARLIER),
            button("안 먹었어요", 6) { putExtra(Reminders.DOSE, Dose.NOT_TAKEN.name) }, button("모르겠어요", 7) { putExtra(Reminders.DOSE, Dose.UNSURE.name) },
        ).take(3),
        alert = said == null,
    )

    fun askHabits(open: List<Habit>, said: String?, undo: Notification.Action?) = post(
        "오늘 한 것, 적어둘까요?", listOfNotNull(said?.let { "$it." }, open.joinToString { it.name } + " · 안 한 건 그냥 두면 돼요.").joinToString("\n"),
        open.take(2).map { Notice(context, garden, today, it, tonight = true).button("${it.name} 했어요", 0) } + listOfNotNull(undo), alert = said == null,
    )

    /** Proof that it was written down, and the way back. It leaves by itself. */
    fun receipt(said: String, change: Change?) {
        val untimed = medicine && change?.written?.let { it.dose == Dose.TAKEN && it.at == 0L && it.day == today } == true
        post(
            habit.name, said.removePrefix("${habit.name}, ").removePrefix("${josa(habit.name, "을", "를")} "),
            listOfNotNull(change?.let(::undo), if (untimed) Notification.Action.Builder(null, "시간 적기", app()).build() else null), stays = false, lasts = RECEIPT_MILLIS,
        )
    }

    fun undo(change: Change) = button("되돌리기", 3, Reminders.UNDO) {
        putExtra(Reminders.OF_DAY, change.day)
        putExtra(Reminders.BEFORE, change.before?.let { Json.encodeToString(it) })
        putExtra(Reminders.WRITTEN, change.written?.let { Json.encodeToString(it) })
    }

    fun stale(day: Long) = post(
        habit.name, "하루가 바뀌어서 적지 않았어요. 눌러서 " + if (medicine) "어느 날인지 골라 주세요." else "${shortDate(day)}에 적어 주세요.",
        emptyList(), app(day), stays = false,
    )

    private fun taken(label: String, slot: Int, at: String? = null, more: Intent.() -> Unit = {}) = button(label, slot) { putExtra(Reminders.AT, at); more() }

    private fun button(label: String, slot: Int, action: String = Reminders.DONE, more: Intent.() -> Unit = {}): Notification.Action {
        val intent = Intent(action).putExtra(Reminders.HABIT, habit.id).putExtra(Reminders.DAY, today).putExtra(Reminders.TONIGHT, tonight).apply(more)
        return Notification.Action.Builder(null, label, Reminders.broadcast(context, intent, code(slot))).build()
    }

    private fun app(day: Long = today, take: Boolean = false) = PendingIntent.getActivity(
        context, code(if (take) 9 else 10),
        Intent(context, MainActivity::class.java).putExtra(Reminders.HABIT, habit.id).putExtra(Reminders.DAY, day).putExtra(Reminders.TAKE, take).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun code(slot: Int) = habit.id.toInt() * 32 + slot + if (tonight) 16 else 0

    /** A reminder leaves with its day, a receipt after some seconds. The time is always given, because a new one replaces the timer of the last. */
    private fun post(
        title: String, text: String, buttons: List<Notification.Action>, opens: PendingIntent = app(), alert: Boolean = false, stays: Boolean = medicine,
        lasts: Long = LocalDateTime.now(clock).let { Duration.between(it, Reminders.dayEnd(it, garden.dayStartsAt)).toMillis() },
    ) {
        if (!Reminders.mayNotify(context)) return
        Reminders.channels(context)
        val color = if (medicine) LightMed.med.toArgb() else Reminders.leaf(date(today).monthValue)
        fun builder() = Notification.Builder(context, if (tonight) "evening" else if (medicine) "medicine" else "habits").setSmallIcon(R.drawable.ic_leaf).setColor(color).setCategory(Notification.CATEGORY_REMINDER)
        val notification = builder()
            .setLargeIcon(picture())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(opens)
            .setAutoCancel(!stays) // A medicine reminder stays until there is a record.
            .setOnlyAlertOnce(!alert)
            .setTimeoutAfter(lasts.coerceAtLeast(1_000))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            // A locked screen tells nobody that this is about medicine, not even by its colour.
            .setPublicVersion(builder().setColor(Reminders.leaf(date(today).monthValue)).setContentTitle("하루정원").setContentText("알림이 있어요.").build())
            .setActions(*buttons.toTypedArray())
            .build()
        context.getSystemService(NotificationManager::class.java).notify(id, notification)
    }

    /** The drawing that belongs to the habit, on its own ground so that it can be seen on light and dark phones. */
    private fun picture(): Icon? {
        val season = seasonColors(date(today).monthValue, dark = false)
        val drawing = (if (tonight && !medicine) R.drawable.habit_moon else habitIcon(habit.icon))?.let(context::getDrawable)?.mutate() ?: return null
        val side = (48 * context.resources.displayMetrics.density).toInt()
        val image = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawRoundRect(0f, 0f, side.toFloat(), side.toFloat(), side * 0.3f, side * 0.3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (if (medicine) LightMed.medSoft else season.leafSoft).toArgb() })
        drawing.setTint((if (medicine) LightMed.med else season.leaf).toArgb())
        (side * 0.2f).toInt().let { drawing.setBounds(it, it, side - it, side - it) }
        drawing.draw(canvas)
        return Icon.createWithBitmap(image)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending: PendingResult? = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val store = Store.get(context)
                when (intent.action) {
                    Reminders.RING -> Reminders.onRing(context, store, intent)
                    Reminders.EVENING -> Reminders.onEvening(context, store, intent)
                    Reminders.DONE, Reminders.LATER, Reminders.UNDO -> Reminders.onAction(context, store, intent)
                    Reminders.NEW_DAY -> Reminders.onNewDay(context, store)
                    Reminders.LOOK -> {
                        Anki.catchUp(context, store)
                        GardenWidget.refresh(context, store)
                    }
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIMEZONE_CHANGED -> {
                        Reminders.rescheduleAll(context, store)
                        Reminders.catchUp(context, store)
                        GardenWidget.refresh(context, store)
                    }
                    else -> { // Clock, app version or the permission for exact alarms changed.
                        Reminders.rescheduleAll(context, store)
                        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                            context.getSystemService(JobScheduler::class.java).cancelAll() // Left behind by version 1.
                            // An update takes the notifications away. The one about medicine has to stay until there is a record.
                            store.habits().filter { it.kind == Kind.MEDICATION }.forEach { Reminders.catchUp(context, store, only = it.id) }
                        }
                        GardenWidget.refresh(context, store)
                    }
                }
                store.refreshing?.join()
            } finally {
                pending?.finish()
            }
        }
    }
}
