package dev.mseok.harugarden.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import dev.mseok.harugarden.workout.LadderId
import dev.mseok.harugarden.workout.SessionType
import dev.mseok.harugarden.workout.SetLog
import kotlinx.serialization.Serializable

enum class Kind { MEDICATION, ANKI, WORKOUT, HABIT }

/** What the user said about one day's medicine. No entry at all means "not recorded", which is not the same as NOT_TAKEN. */
enum class Dose { TAKEN, NOT_TAKEN, UNSURE }

const val EVERY_DAY = 0b1111111

@Serializable
@Entity
data class Habit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: Kind,
    val name: String,
    val icon: String,
    /** "아침 먹고 나서" and the like: the daily action this one is tied to. */
    val anchor: String = "",
    /** Bit 0 is Monday. */
    val days: Int = EVERY_DAY,
    /** The weekdays before each change, oldest first, as "until:mask," entries, so that a new plan never rewrites the past. */
    val pastDays: String = "",
    /** Minutes after midnight, or null for no reminder. */
    val reminder: Int? = null,
    /** ANKI only: this many reviewed cards count as done for the day. */
    val minCards: Int = 10,
    /** MEDICATION only: what the user's own pharmacist or doctor said about a missed dose. */
    val note: String = "",
    val position: Int = 0,
    val created: Long,
    val archived: Long? = null,
) {
    fun activeOn(day: Long) = created <= day && (archived == null || day < archived)

    fun daysOn(day: Long): Int = if (pastDays.isEmpty()) days else pastDays.split(',').filter { it.isNotEmpty() }
        .firstNotNullOfOrNull { past -> past.split(':').let { (until, mask) -> mask.toInt().takeIf { day < until.toLong() } } } ?: days
}

/** One habit on one day. The key makes a second record for the same day impossible. */
@Serializable
@Entity(primaryKeys = ["habitId", "day"])
data class Entry(
    val habitId: Long,
    val day: Long,
    /** 1 = done, 2 = did the full version, 0 = medicine answered as not taken or not sure. */
    val level: Int,
    val dose: Dose? = null,
    /** When it happened, in epoch milliseconds, or 0 when filled in later without a time. */
    val at: Long = 0,
)

/** The plant that belongs to a day. It is in the album once [open]. */
@Serializable
@Entity
data class Bloom(@PrimaryKey val day: Long, val species: Int, val variant: Int, val open: Boolean)

@Serializable
@Entity
data class LadderState(
    @PrimaryKey val ladder: LadderId,
    val level: Int,
    val target: Int,
    /** Sessions in a row rated easy at the top of the range. Two of them earn the offer to move up. */
    val easyAtTop: Int = 0,
    val hardInRow: Int = 0,
)

@Serializable
@Entity
data class Session(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: Long,
    val at: Long,
    val minutes: Int,
    val type: SessionType,
    val sets: List<SetLog>,
)

@Serializable
@Entity
data class Pref(@PrimaryKey val name: String, val value: String)

/** Everything the app knows, as written to a backup file. */
@Serializable
data class Snapshot(
    val schema: Int = 1,
    val habits: List<Habit>,
    val entries: List<Entry>,
    val blooms: List<Bloom>,
    val ladders: List<LadderState>,
    val sessions: List<Session>,
    val prefs: List<Pref>,
)
