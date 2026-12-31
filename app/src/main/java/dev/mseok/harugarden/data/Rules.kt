package dev.mseok.harugarden.data

import dev.mseok.harugarden.flora.Flora
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.random.Random

/** Missed days per week that are covered without breaking the chain. */
const val SHIELDS_PER_WEEK = 2
const val SEASON_DAYS = 28
private const val WINDOW = 28

/** The only source of the time, so that tests can look at any hour of any day. After a flight it follows the phone, which Clock.systemDefaultZone() would not. */
@Volatile var clock: Clock = object : Clock() {
    override fun instant() = Instant.now()
    override fun getZone() = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId) = system(zone)
}

/** The day a moment belongs to: a check at 01:30 still counts for the evening before. */
fun logicalDay(now: LocalDateTime, startsAtHour: Int): Long = now.minusHours(startsAtHour.toLong()).toLocalDate().toEpochDay()

/** Minutes since the day began, for a time of day given in minutes after midnight. With a start at 04:00, 01:30 is late and not early. */
fun sinceDayStart(minute: Int, startsAtHour: Int): Int = Math.floorMod(minute - startsAtHour * 60, 24 * 60)

/** Day 0 of the epoch was a Thursday. */
fun mondayOf(day: Long): Long = day - Math.floorMod(day + 3, 7)

fun onWeekday(mask: Int, day: Long): Boolean = mask shr Math.floorMod(day + 3, 7) and 1 == 1

/**
 * What the plan asks for on [day]. Medicine is never part of it: medicine has its own record and must not
 * open flowers, feed the chain or use shields. Strength work is not asked for on the day after strength work.
 */
fun dueOn(day: Long, habits: List<Habit>, strengthDays: Set<Long>): List<Habit> = habits.filter {
    it.kind != Kind.MEDICATION && it.activeOn(day) && onWeekday(it.daysOn(day), day) &&
        !(it.kind == Kind.WORKOUT && day - 1 in strengthDays)
}

enum class Mark {
    /** Something was done. */
    ACTIVE,
    /** Nothing was planned, so nothing was missed. */
    REST,
    /** Travelling or ill: the user paused the plan. */
    PAUSED,
    /** Missed, and covered by one of the week's shields. */
    SHIELDED,
    /** Missed. Never shown as a failure. */
    EMPTY,
    /** Today, with nothing done yet. */
    OPEN,
}

data class Journey(
    val start: Long,
    val today: Long,
    val marks: Map<Long, Mark>,
    /** Active days in a row, with rest days skipped and shielded days bridged. */
    val chain: Int,
    val best: Int,
    val shieldsLeft: Int,
    val totalActive: Int,
    /** Of the last 28 days, how many had a plan and how many of those were active. */
    val recentPlanned: Int,
    val recentActive: Int,
    /** First day back after a miss, at most one a week. */
    val comebacks: Set<Long>,
    /** Shields left over in each finished week, by that week's Monday. Each one is a butterfly in the garden. */
    val savedShields: Map<Long, Int>,
)

fun journey(
    habits: List<Habit>,
    entries: List<Entry>,
    strengthDays: Set<Long>,
    pauses: List<LongRange>,
    start: Long,
    today: Long,
): Journey {
    val medicine = habits.filter { it.kind == Kind.MEDICATION }.map { it.id }.toSet()
    val activeDays = entries.filter { it.level > 0 && it.habitId !in medicine }.map { it.day }.toSet()
    val marks = LinkedHashMap<Long, Mark>()
    val used = HashMap<Long, Int>()
    val comebacks = LinkedHashSet<Long>()
    var chain = 0
    var best = 0
    var everActive = false
    var missedBefore = false
    for (day in start..today) {
        val mark = when {
            day in activeDays -> Mark.ACTIVE
            pauses.any { day in it } -> Mark.PAUSED
            day == today -> Mark.OPEN
            dueOn(day, habits, strengthDays).isEmpty() -> Mark.REST
            chain > 0 && (used[mondayOf(day)] ?: 0) < SHIELDS_PER_WEEK -> Mark.SHIELDED
            else -> Mark.EMPTY
        }
        marks[day] = mark
        when (mark) {
            Mark.ACTIVE -> {
                if (everActive && missedBefore && comebacks.none { mondayOf(it) == mondayOf(day) }) comebacks += day
                chain++
                best = maxOf(best, chain)
                everActive = true
                missedBefore = false
            }
            Mark.SHIELDED -> { used.merge(mondayOf(day), 1, Int::plus); missedBefore = true }
            Mark.EMPTY -> { chain = 0; missedBefore = true }
            else -> Unit
        }
    }
    val saved = marks.keys.groupBy(::mondayOf).filterKeys { it + 6 < today }.mapValues { (monday, days) ->
        val active = days.count { marks[it] == Mark.ACTIVE }
        val planned = days.count { marks[it] != Mark.REST && marks[it] != Mark.PAUSED }
        if (active >= 4 || (active > 0 && active == planned)) SHIELDS_PER_WEEK - (used[monday] ?: 0) else 0
    }.filterValues { it > 0 }
    val recent = marks.filterKeys { it > today - WINDOW }.values
    return Journey(
        start, today, marks, chain, best,
        shieldsLeft = SHIELDS_PER_WEEK - (used[mondayOf(today)] ?: 0),
        totalActive = marks.values.count { it == Mark.ACTIVE },
        recentPlanned = recent.count { it == Mark.ACTIVE || it == Mark.SHIELDED || it == Mark.EMPTY },
        recentActive = recent.count { it == Mark.ACTIVE },
        comebacks, saved,
    )
}

/**
 * The empty days just before today that may have been an illness or a trip nobody announced. Fewer than three missed days
 * are what the umbrellas are for, and after two weeks nobody remembers.
 */
fun unannouncedRest(journey: Journey): LongRange? {
    val missed = (journey.today - 1 downTo maxOf(journey.start, journey.today - 14))
        .takeWhile { journey.marks[it].let { mark -> mark == Mark.EMPTY || mark == Mark.SHIELDED || mark == Mark.REST } }
        .filter { journey.marks[it] != Mark.REST }
    return if (missed.size < 3) null else missed.last()..missed.first()
}

/** A day's flower opens when everything planned was done, or when anything was done on a day without a plan. */
fun shouldOpen(day: Long, habits: List<Habit>, entries: List<Entry>, strengthDays: Set<Long>, pauses: List<LongRange> = emptyList()): Boolean {
    val medicine = habits.filter { it.kind == Kind.MEDICATION }.map { it.id }.toSet()
    val done = entries.filter { it.day == day && it.level > 0 && it.habitId !in medicine }.map { it.habitId }.toSet()
    return done.isNotEmpty() && (pauses.any { day in it } || dueOn(day, habits, strengthDays).all { it.id in done })
}

/**
 * The next plant to find. Plants come in shuffled sets of 12 without repeats, so every set is certain to be
 * finished. After all 48, the same plants return in a second and third colour, and after those 144 any plant can come.
 */
fun nextPlant(found: Set<Pair<Int, Int>>, seed: Long, day: Long): Pair<Int, Int> {
    for (variant in 0..2) for (set in Flora.setNames.indices) {
        val order = Flora.species.filter { it.set == set }.map { it.id }.shuffled(Random(seed + variant * 10 + set))
        order.firstOrNull { it to variant !in found }?.let { return it to variant }
    }
    val random = Random(seed + day)
    return Flora.species[random.nextInt(Flora.species.size)].id to random.nextInt(3)
}

/** Seasons are blocks of four weeks that begin on the Monday of the first week. */
fun seasonOf(day: Long, start: Long): Int = Math.floorDiv(day - mondayOf(start), SEASON_DAYS).toInt()
fun seasonStart(season: Int, start: Long): Long = mondayOf(start) + season.toLong() * SEASON_DAYS
