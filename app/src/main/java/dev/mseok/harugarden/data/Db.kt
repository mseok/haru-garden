package dev.mseok.harugarden.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import dev.mseok.harugarden.workout.SetLog
import kotlinx.serialization.json.Json

@Dao
interface GardenDao {
    // One day at a time. The subquery lets SQLite use the (habitId, day) key instead of reading every day ever recorded.
    @Query("SELECT * FROM Entry WHERE habitId IN (SELECT id FROM Habit) AND day = :day") suspend fun entriesOn(day: Long): List<Entry>
    @Query("SELECT * FROM Bloom WHERE day = :day") suspend fun bloomOn(day: Long): Bloom?
    @Query("SELECT * FROM Session WHERE day = :day") suspend fun sessionsOn(day: Long): List<Session>
    @Query("SELECT * FROM Bloom WHERE open AND day > :seen AND day <= :today ORDER BY day DESC LIMIT 1") suspend fun newestOpen(seen: Long, today: Long): Bloom?
    @Query("SELECT DISTINCT species, variant FROM Bloom WHERE open") suspend fun foundPlants(): List<Plant>

    @Query("SELECT * FROM Habit ORDER BY position, id") suspend fun allHabits(): List<Habit>
    @Query("SELECT * FROM Habit WHERE id = :id") suspend fun habit(id: Long): Habit?
    @Query("SELECT * FROM Entry") suspend fun allEntries(): List<Entry>
    @Query("SELECT * FROM Entry WHERE habitId = :habit AND day = :day") suspend fun entry(habit: Long, day: Long): Entry?
    @Query("SELECT * FROM Bloom ORDER BY day") suspend fun allBlooms(): List<Bloom>
    @Query("SELECT * FROM LadderState") suspend fun allLadders(): List<LadderState>
    @Query("SELECT id FROM Session WHERE day = :day AND at = :at") suspend fun sessionId(day: Long, at: Long): Long?
    @Query("SELECT * FROM Session ORDER BY at") suspend fun allSessions(): List<Session>
    @Query("SELECT * FROM Pref") suspend fun allPrefs(): List<Pref>
    @Query("SELECT value FROM Pref WHERE name = :name") suspend fun pref(name: String): String?

    @Upsert suspend fun put(habit: Habit): Long
    @Upsert suspend fun put(entry: Entry)
    @Upsert suspend fun put(bloom: Bloom)
    @Upsert suspend fun put(ladder: LadderState)
    @Upsert suspend fun put(session: Session)
    @Upsert suspend fun put(pref: Pref)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAll(habits: List<Habit>, entries: List<Entry>, blooms: List<Bloom>, ladders: List<LadderState>, sessions: List<Session>, prefs: List<Pref>)

    @Query("DELETE FROM Entry WHERE habitId = :habit AND day = :day") suspend fun removeEntry(habit: Long, day: Long)
    @Query("DELETE FROM Pref WHERE name = :name") suspend fun removePref(name: String)
    @Query("DELETE FROM Habit WHERE id = :id AND id NOT IN (SELECT habitId FROM Entry)") suspend fun removeUnusedHabit(id: Long)
    @Query("DELETE FROM Habit") suspend fun clearHabits()
    @Query("DELETE FROM Entry") suspend fun clearEntries()
    @Query("DELETE FROM Bloom") suspend fun clearBlooms()
    @Query("DELETE FROM LadderState") suspend fun clearLadders()
    @Query("DELETE FROM Session") suspend fun clearSessions()
    @Query("DELETE FROM Pref") suspend fun clearPrefs()
}

data class Plant(val species: Int, val variant: Int)

class Converters {
    @TypeConverter fun setsToText(sets: List<SetLog>): String = Json.encodeToString(sets)
    @TypeConverter fun textToSets(text: String): List<SetLog> = Json.decodeFromString(text)
}

@Database(
    entities = [Habit::class, Entry::class, Bloom::class, LadderState::class, Session::class, Pref::class],
    version = 1,
)
@TypeConverters(Converters::class)
abstract class Db : RoomDatabase() {
    abstract fun dao(): GardenDao

    companion object {
        fun open(context: Context): Db = Room.databaseBuilder(context, Db::class.java, "garden.db").build()
        fun inMemory(context: Context): Db = Room.inMemoryDatabaseBuilder(context, Db::class.java).build()
    }
}
