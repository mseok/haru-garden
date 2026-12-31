package dev.mseok.harugarden.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.text.Layout
import android.text.SpannableString
import android.text.style.AlignmentSpan
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.mseok.harugarden.MainActivity
import dev.mseok.harugarden.R
import dev.mseok.harugarden.data.Change
import dev.mseok.harugarden.data.Dose
import dev.mseok.harugarden.data.Entry
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.Store
import dev.mseok.harugarden.data.clock
import dev.mseok.harugarden.flora.Flora
import dev.mseok.harugarden.flora.drawPlant
import dev.mseok.harugarden.ui.DarkMed
import dev.mseok.harugarden.ui.GardenColors
import dev.mseok.harugarden.ui.LightMed
import dev.mseok.harugarden.ui.MedColors
import dev.mseok.harugarden.ui.clock
import dev.mseok.harugarden.ui.date
import dev.mseok.harugarden.ui.habitIcon
import dev.mseok.harugarden.ui.headline
import dev.mseok.harugarden.ui.plantSeed
import dev.mseok.harugarden.ui.questionBefore
import dev.mseok.harugarden.ui.seasonColors
import dev.mseok.harugarden.ui.seasonLook
import dev.mseok.harugarden.ui.things
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val ROW = 48f
private const val TALLEST_ROW = 72f
private const val GAP = 2f
private const val EDGE = 8f
/** All pictures of one widget together. Android allows about 15 MB on a common phone. */
private const val PICTURE_BYTES = 4_000_000

/**
 * Puts today's rows into at most [room] lines. A pill without a record is always there, habits share a line only when
 * they have to, and null stands for the ones that still do not fit: those that are done already, as far as possible.
 */
fun widgetLines(medicine: List<Habit>, habits: List<Habit>, room: Int, columns: Int = 2, done: (Habit) -> Boolean): List<List<Habit?>> {
    val open = medicine.filterNot(done)
    val kept = (open + medicine.filter(done)).take(if (habits.isEmpty()) room else maxOf(open.size, room - 1).coerceAtMost(room))
    val pills = medicine.filter { it in kept }.map(::listOf)
    val free = room - pills.size
    if (free == 0 || habits.size <= free) return pills + habits.take(free).map(::listOf)
    val places = free * columns
    val cells: List<Habit?> = if (habits.size <= places) habits else {
        val shown = (habits.filterNot(done) + habits.filter(done)).take(places - 1)
        habits.filter { it in shown } + null
    }
    val alone = free * 2 - cells.size.coerceAtLeast(free)
    return pills + (if (columns == 1) cells.map(::listOf) else cells.take(alone).map(::listOf) + cells.drop(alone).chunked(2))
}

/** A piece of the garden on the home screen, with today's list. Drawn away from the main thread and sent in one piece. */
object GardenWidget {
    const val CHECK = "dev.mseok.harugarden.CHECK"
    const val UNCHECK = "dev.mseok.harugarden.UNCHECK"
    const val UNDO = "dev.mseok.harugarden.UNDO"
    private const val WRITTEN_AT = "writtenAt"
    private const val UNDO_MILLIS = 15_000L
    /** A second, impatient tap must not take back what the first one wrote. */
    private const val SETTLES_MILLIS = 1_500L
    private val oneAtATime = Mutex()
    /** The dose that was just recorded here, for as long as it can be taken back here. */
    @Volatile internal var fresh: Change? = null

    suspend fun refresh(context: Context, store: Store = Store.get(context)) = oneAtATime.withLock {
        val manager = AppWidgetManager.getInstance(context) ?: return@withLock
        val ids = manager.getAppWidgetIds(ComponentName(context, GardenWidgetReceiver::class.java))
        if (ids.isEmpty()) return@withLock
        val board = board(context, store)
        // The launcher may not be ready.
        ids.forEach { id -> runCatching { manager.updateAppWidget(id, board.views(manager.getAppWidgetOptions(id))) } }
    }

    internal suspend fun board(context: Context, store: Store): Board {
        val now = LocalDateTime.now(clock)
        val today = store.today(now)
        val undo = fresh?.takeIf { clock.millis() - it.written!!.at < UNDO_MILLIS && store.entry(it.habit, it.day) == it.written }
        return Board(context, store.on(today), today, now, undo)
    }

    /** A tap that writes something. Everything else opens the app. */
    suspend fun tap(context: Context, intent: Intent) {
        val store = Store.get(context)
        val habit = store.habit(intent.getLongExtra(Reminders.HABIT, 0)) ?: return
        val now = LocalDateTime.now(clock)
        val today = store.today(now)
        // It still showed another day. Like an old notification it writes nothing, and shows today instead.
        if (intent.getLongExtra(Reminders.DAY, 0) != today) return refresh(context, store)
        val medicine = habit.kind == Kind.MEDICATION
        val drawn = store.refreshing
        when (intent.action) {
            CHECK -> when {
                !medicine -> store.mark(habit.id, today)
                store.entry(habit.id, today)?.dose == Dose.TAKEN -> Unit
                // The widget may have been drawn before midnight or before the time had passed.
                questionBefore(habit, today, store.on(today).dayStartsAt, now) != null -> context.startActivity(open(context, habit.id, today, take = true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                else -> {
                    // Known before it is written, so that no redraw in between puts the next pill under the finger.
                    val at = clock.millis()
                    fresh = Change(habit.id, today, store.entry(habit.id, today), Entry(habit.id, today, 1, Dose.TAKEN, at))
                    store.dose(habit.id, today, Dose.TAKEN, at)
                    Reminders.lookAt(context, clock.millis() + UNDO_MILLIS)
                }
            }
            UNCHECK -> if (!medicine && clock.millis() - (store.entry(habit.id, today)?.at ?: 0) > SETTLES_MILLIS) store.unmark(habit.id, today)
            UNDO -> fresh?.takeIf { it.habit == habit.id && it.written!!.at == intent.getLongExtra(WRITTEN_AT, 0) && clock.millis() - it.written.at > SETTLES_MILLIS }?.let {
                fresh = null
                store.undo(it)
            }
        }
        // When nothing was written, the widget showed something old and has to be drawn from here.
        if (store.refreshing === drawn) refresh(context, store) else store.refreshing?.join()
    }

    internal fun open(context: Context, habit: Long, day: Long, take: Boolean = false) = Intent(context, MainActivity::class.java)
        .putExtra(Reminders.HABIT, habit).putExtra(Reminders.DAY, day).putExtra(Reminders.TAKE, take).setAction(if (take) "take$habit" else "open$habit")

    internal fun press(context: Context, action: String, habit: Long, day: Long, writtenAt: Long = 0): PendingIntent = PendingIntent.getBroadcast(
        context, habit.toInt(), Intent(action).setClass(context, GardenWidgetReceiver::class.java).putExtra(Reminders.HABIT, habit).putExtra(Reminders.DAY, day).putExtra(WRITTEN_AT, writtenAt),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Everything the widget shows, worked out once and then laid out for each size it can have. */
internal class Board(private val context: Context, private val garden: Garden, private val today: Long, now: LocalDateTime, private val undo: Change?) {
    private val month = date(today).monthValue
    private val density = context.resources.displayMetrics.density
    private val letters = min(context.resources.configuration.fontScale, 1.4f)
    private val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val medicine = garden.habits.filter { it.kind == Kind.MEDICATION && it.activeOn(today) }
    private val paused = garden.pauses.any { today in it }
    private val habits = if (paused) emptyList() else garden.due(today)
    /** With something that was done although nothing asked for it. On a day off everything is there to choose from. */
    private val listed = garden.habits.filter { it.kind != Kind.MEDICATION && it.activeOn(today) && (entry(it) != null || habits.any { due -> due.id == it.id } || habits.isEmpty() && !paused) }
    private val done = habits.count { entry(it) != null }
    private val bloom = garden.bloomByDay[today]
    private val opened = bloom?.open == true
    private val sunUp = medicine.all { (entry(it)?.level ?: 0) > 0 }
    private val asks = medicine.filter { entry(it) == null && questionBefore(it, today, garden.dayStartsAt, now) != null }
    private val short = when {
        opened -> "오늘 꽃을 만났어요"
        paused -> "쉬어가는 중"
        habits.isEmpty() -> "쉬는 날"
        habits.size - done == 1 -> "하나 남았어요"
        else -> "${things(habits.size - done)} 남았어요"
    }
    private val sentence = headline(habits.size, done, bloom?.takeIf { opened }?.let { Flora.species[it.species].name }, paused, garden.stoppedOn != null)

    private fun entry(habit: Habit): Entry? = garden.entry(habit.id, today)
    /** What was recorded a moment ago keeps its place, or an impatient second tap would hit the next pill. */
    private fun settled(habit: Habit) = entry(habit) != null && habit.id != undo?.habit

    /** One layout for each size the launcher may show, upright and sideways. */
    fun views(options: Bundle): RemoteViews {
        fun size(width: String, height: String) = SizeF(options.getInt(width).toFloat(), options.getInt(height).toFloat())
        val upright = size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it.width > 0 && it.height > 0 } ?: SizeF(328f, 164f)
        val sideways = size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).takeIf { it.width > 0 && it.height > 0 } ?: upright
        if (Build.VERSION.SDK_INT < 31) return if (upright == sideways) view(upright) else RemoteViews(view(sideways, 2), view(upright, 2))
        @Suppress("DEPRECATION")
        val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)?.filter { it.width > 0 && it.height > 0 }?.distinct()?.takeIf { it.isNotEmpty() } ?: listOf(upright, sideways).distinct()
        return if (sizes.size == 1) view(sizes[0]) else RemoteViews(sizes.associateWith { view(it, sizes.size) })
    }

    /** The widget for one [size] in dp. The pictures of all [shapes] share the memory. */
    fun view(size: SizeF, shapes: Int = 1): RemoteViews = when {
        size.height >= 240 -> tall(size, shapes)
        size.width >= 220 -> wide(size, shapes)
        else -> small(size, shapes)
    }

    private fun wide(size: SizeF, shapes: Int) = RemoteViews(context.packageName, R.layout.widget).apply {
        val edge = if (size.height < 116) 5f else EDGE // Room for two rows in the lowest widget there is.
        val lines = widgetLines(medicine, listed, room(size.height, edge), done = ::settled)
        colour(R.id.page, "setColorFilter") { it.page }
        val under = 14 + 16 * letters * if (letters > 1.15f) 2 else 1 // The text below the plant.
        garden(short, SizeF(size.width * 0.34f, size.height), shapes, Place(foot = 1 - under / size.height, plant = 0.74f, sun = Offset(0.76f, 0.14f)), left = true, right = false, letter = 12f)
        rows(lines, height = (size.height - 2 * edge + GAP) / lines.size.coerceAtLeast(1) - GAP)
    }

    private fun tall(size: SizeF, shapes: Int) = RemoteViews(context.packageName, R.layout.widget_tall).apply {
        val broad = size.width >= 220
        val lines = widgetLines(medicine, listed, room(size.height - 96), columns = if (broad) 2 else 1, done = ::settled)
        val height = ((size.height * 0.62f - 2 * EDGE) / lines.size.coerceAtLeast(1) - GAP).coerceIn(ROW, TALLEST_ROW)
        colour(R.id.page, "setColorFilter") { it.page }
        val scene = SizeF(size.width, size.height - 2 * EDGE - lines.size * (height + GAP) + GAP)
        if (broad) garden(sentence, scene, shapes, Place(0.9f, 0.8f, Offset(0.56f, 0.5f), x = 0.8f), left = true, right = true, letter = 16f)
        else garden(short, scene, shapes, Place(0.92f, 0.62f, Offset(0.8f, 0.42f)), left = true, right = true, letter = 16f / letters) // A second line would cover the plant.
        rows(lines, height, pictures = broad)
    }

    /** Only the garden, with the first pill that has no record yet. */
    private fun small(size: SizeF, shapes: Int) = RemoteViews(context.packageName, R.layout.widget_small).apply {
        val pill = medicine.firstOrNull { !settled(it) } ?: medicine.lastOrNull()
        val under = (if (pill == null) 0f else ROW) + 2 * EDGE + 4 + 17 * letters
        garden(short, size, shapes, Place(foot = 1 - (under + 2) / size.height, plant = ((size.height - under) * 0.88f / size.height).coerceAtMost(0.66f), sun = Offset(0.8f, 0.17f)), left = true, right = true, letter = 13f)
        rows(listOfNotNull(pill?.let(::listOf)), ROW, pictures = false, narrow = true)
    }

    private fun room(height: Float, edge: Float = EDGE) = ((height - 2 * edge + GAP) / (ROW + GAP)).toInt().coerceAtLeast(1)

    // ------------------------------------------------------------ rows

    private fun RemoteViews.rows(lines: List<List<Habit?>>, height: Float, pictures: Boolean = true, narrow: Boolean = false) {
        removeAllViews(R.id.rows)
        lines.forEachIndexed { i, line ->
            val holder = RemoteViews(context.packageName, R.layout.widget_line)
            val above = if (i > 0) GAP else 0f
            holder.setViewPadding(R.id.line, 0, (above * density).toInt(), 0, 0)
            if (Build.VERSION.SDK_INT >= 31) holder.setViewLayoutHeight(R.id.line, height.coerceAtMost(TALLEST_ROW) + above, TypedValue.COMPLEX_UNIT_DIP)
            line.forEachIndexed { column, habit ->
                val corners = (if (i == 0) (if (column == 0) 8 else 0) + (if (column == line.lastIndex) 4 else 0) else 0) +
                    if (i == lines.lastIndex) (if (column == 0) 2 else 0) + (if (column == line.lastIndex) 1 else 0) else 0
                val row = RemoteViews(context.packageName, R.layout.widget_row)
                row.setInt(R.id.back, "setImageLevel", corners)
                if (column > 0) row.setViewPadding(R.id.row, (GAP * density).toInt(), 0, 0, 0)
                when {
                    habit == null -> row.rest(listed.size - lines.sumOf { cells -> cells.count { it != null && it.kind != Kind.MEDICATION } })
                    habit.kind == Kind.MEDICATION -> row.medicine(habit, pictures, narrow)
                    else -> row.habit(habit, shared = line.size > 1 || !pictures && habit.kind == Kind.WORKOUT)
                }
                holder.addView(R.id.line, row)
            }
            addView(R.id.rows, holder)
        }
    }

    private fun RemoteViews.rest(count: Int) {
        colour(R.id.back, "setColorFilter") { it.row }
        setViewVisibility(R.id.icon, View.GONE)
        setTextViewText(R.id.name, "${count}개 더")
        colour(R.id.name, "setTextColor") { it.inkSoft }
        opens(R.id.row, "${count}개 더 있어요. 앱에서 보기", GardenWidget.open(context, 0, today))
    }

    private fun RemoteViews.medicine(habit: Habit, picture: Boolean, narrow: Boolean) {
        val entry = entry(habit)
        // Which pill it is has to be readable, so its name gets the room of the drawing and a second line.
        if (picture) icon(habit) { med } else setViewVisibility(R.id.icon, View.GONE)
        if (habit.name.length > 5) setInt(R.id.name, "setMaxLines", 2)
        med(R.id.back, "setColorFilter") { medSoft }
        med(R.id.name, "setTextColor") { onMedSoft }
        setTextViewText(R.id.name, habit.name)
        val state = when {
            entry == null -> "아직 오늘 기록이 없어요"
            entry.dose == Dose.NOT_TAKEN -> "안 먹었어요"
            entry.dose == Dose.UNSURE -> "모르겠어요"
            entry.at > 0 -> "${clock(entry.at)}에 먹었어요"
            else -> "먹었어요"
        }
        opens(R.id.row, "${habit.name}, $state", GardenWidget.open(context, habit.id, today))
        if (entry == null) {
            val button = if (narrow) R.id.row else R.id.button
            if (narrow) { // The whole row is the button.
                med(R.id.back, "setColorFilter") { med }
                med(R.id.name, "setTextColor") { onMed }
                // A span, because setGravity cannot be called from afar before Android 12.
                setTextViewText(R.id.name, SpannableString("${habit.name} 먹었어요").apply { setSpan(AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER), 0, length, 0) })
                setViewPadding(R.id.name, 0, 0, (10 * density).toInt(), 0)
            } else {
                setViewVisibility(R.id.button, View.VISIBLE)
                setTextViewText(R.id.button_text, "먹었어요")
                med(R.id.pill, "setColorFilter") { med }
                med(R.id.button_text, "setTextColor") { onMed }
                text(R.id.button_text, 14f)
            }
            setContentDescription(button, "${habit.name} 먹었어요")
            // After midnight, or long after its time, the app has to ask first. Android lets only a tap open it, not a receiver.
            setOnClickPendingIntent(button, if (habit in asks) activity(GardenWidget.open(context, habit.id, today, take = true)) else GardenWidget.press(context, GardenWidget.CHECK, habit.id, today))
            return
        }
        setViewVisibility(R.id.value, View.VISIBLE)
        setTextViewText(R.id.value, if (entry.dose == Dose.TAKEN && entry.at > 0) clock(entry.at) else state)
        text(R.id.value, if (entry.dose == Dose.TAKEN && entry.at > 0) 17f else 14f)
        med(R.id.value, "setTextColor") { onMedSoft }
        if (undo?.habit == habit.id) {
            setViewVisibility(R.id.undo, View.VISIBLE)
            if (narrow) setTextViewText(R.id.name, "") else setViewVisibility(R.id.icon, View.GONE) // Makes room for it.
            med(R.id.undo_text, "setTextColor") { med }
            setContentDescription(R.id.undo, "${habit.name} 기록 되돌리기")
            setOnClickPendingIntent(R.id.undo, GardenWidget.press(context, GardenWidget.UNDO, habit.id, today, entry.at))
        }
    }

    private fun RemoteViews.habit(habit: Habit, shared: Boolean) {
        val entry = entry(habit)
        colour(R.id.back, "setColorFilter") { it.row }
        colour(R.id.name, "setTextColor") { it.ink }
        setTextViewText(R.id.name, habit.name)
        if (shared) { // Two names in one line need the room of their drawings.
            setViewVisibility(R.id.icon, View.GONE)
            setInt(R.id.name, "setMaxLines", 2)
        } else icon(habit) { null }
        val app = GardenWidget.open(context, habit.id, today)
        val anki = habit.kind == Kind.ANKI && Anki.launchIntent(context) != null
        val state = if (entry == null) "아직 안 했어요" else "했어요"
        if (habit.kind == Kind.WORKOUT && entry == null) {
            opens(R.id.row, "${habit.name}, $state. 운동 열기", app)
            if (shared) {
                setViewVisibility(R.id.check, View.VISIBLE)
                setImageViewResource(R.id.blossom, R.drawable.ic_play)
                colour(R.id.blossom, "setColorFilter") { it.leaf }
                setViewVisibility(R.id.tick, View.GONE)
                return
            }
            text(R.id.button_text, 14f)
            setViewVisibility(R.id.button, View.VISIBLE)
            setTextViewText(R.id.button_text, "시작")
            colour(R.id.pill, "setColorFilter") { it.leaf }
            colour(R.id.button_text, "setTextColor") { it.onLeaf }
            return
        }
        // The same as in the app: the row does what is done most, the blossom checks and unchecks.
        when {
            anki -> opens(R.id.row, "${habit.name}, $state. AnkiDroid 열기", Intent(context, AnkiDoor::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            entry == null -> { setContentDescription(R.id.row, "${habit.name}, $state. 체크하기"); setOnClickPendingIntent(R.id.row, GardenWidget.press(context, GardenWidget.CHECK, habit.id, today)) }
            else -> opens(R.id.row, "${habit.name}, $state. 오늘 한 것 보기", app)
        }
        setViewVisibility(R.id.check, View.VISIBLE)
        setImageViewResource(R.id.blossom, if (entry == null) R.drawable.blossom_line else R.drawable.blossom_full)
        colour(R.id.blossom, "setColorFilter") { if (entry == null) it.outline else it.petal }
        setViewVisibility(R.id.tick, if (entry == null) View.GONE else View.VISIBLE)
        colour(R.id.tick, "setColorFilter") { it.onPetal }
        if (habit.kind != Kind.WORKOUT && (anki || entry != null)) {
            setContentDescription(R.id.check, if (entry == null) "${habit.name} 체크하기" else "${habit.name} 체크 지우기")
            setOnClickPendingIntent(R.id.check, GardenWidget.press(context, if (entry == null) GardenWidget.CHECK else GardenWidget.UNCHECK, habit.id, today))
        }
    }

    private fun RemoteViews.icon(habit: Habit, blue: MedColors.() -> Color?) {
        val drawing = habitIcon(habit.icon)
        if (drawing == null) {
            setViewVisibility(R.id.icon, View.GONE)
            setViewVisibility(R.id.emoji, View.VISIBLE)
            setTextViewText(R.id.emoji, habit.icon)
            return
        }
        setImageViewResource(R.id.icon, drawing)
        both(R.id.icon, "setColorFilter", LightMed.blue() ?: seasonColors(month, false).leaf, DarkMed.blue() ?: seasonColors(month, true).leaf)
    }

    /** Text grows with the setting of the phone, but only as far as the fixed place of a widget allows. */
    private fun RemoteViews.text(id: Int, size: Float) = setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, size * letters)
    private fun activity(intent: Intent) = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun RemoteViews.opens(id: Int, description: String, intent: Intent) { setContentDescription(id, description); setOnClickPendingIntent(id, activity(intent)) }

    private fun RemoteViews.colour(id: Int, method: String, pick: (GardenColors) -> Color) = both(id, method, pick(seasonColors(month, false)), pick(seasonColors(month, true)))
    private fun RemoteViews.med(id: Int, method: String, pick: MedColors.() -> Color) = both(id, method, LightMed.pick(), DarkMed.pick())

    /** Since Android 12 the launcher changes to the dark colours by itself. Before that they are those of the moment. */
    private fun RemoteViews.both(id: Int, method: String, day: Color, night: Color) =
        if (Build.VERSION.SDK_INT >= 31) setColorInt(id, method, day.toArgb(), night.toArgb()) else setInt(id, method, (if (dark) night else day).toArgb())

    // ------------------------------------------------------------ garden

    /** Where things stand, in shares of the picture: the foot of the plant, its height, the risen sun. */
    private class Place(val foot: Float, val plant: Float, val sun: Offset, val x: Float = 0.5f)

    private fun RemoteViews.garden(text: String, size: SizeF, shapes: Int, place: Place, left: Boolean, right: Boolean, letter: Float) {
        setTextViewText(R.id.status, text)
        text(R.id.status, letter)
        both(R.id.status, "setTextColor", seasonLook(month, false).ink, seasonLook(month, true).ink)
        opens(R.id.garden, "오늘의 정원, $sentence", GardenWidget.open(context, 0, today))
        val scale = min(density, sqrt(PICTURE_BYTES / 8f / shapes / (size.width * size.height)))
        fun picture(night: Boolean) = scene(size, scale, place, night, left, right)
        if (Build.VERSION.SDK_INT >= 31) setIcon(R.id.scene, "setImageIcon", Icon.createWithBitmap(picture(false)), Icon.createWithBitmap(picture(true)))
        else setImageViewBitmap(R.id.scene, picture(dark))
    }

    private fun scene(dp: SizeF, scale: Float, place: Place, night: Boolean, left: Boolean, right: Boolean): Bitmap {
        val size = Size((dp.width * scale).toInt().coerceAtLeast(1).toFloat(), (dp.height * scale).toInt().coerceAtLeast(1).toFloat())
        val image = ImageBitmap(size.width.toInt(), size.height.toInt())
        CanvasDrawScope().draw(Density(scale), LayoutDirection.Ltr, Canvas(image), size) {
            if (Build.VERSION.SDK_INT >= 31) drawGarden(place, night)
            else {
                // Older launchers do not round the corners of a widget.
                val corner = CornerRadius(28 * scale)
                val shape = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), if (left) corner else CornerRadius.Zero, if (right) corner else CornerRadius.Zero, if (right && place.x == 0.5f) corner else CornerRadius.Zero, if (left) corner else CornerRadius.Zero)) }
                clipPath(shape) { drawGarden(place, night) }
            }
        }
        return image.asAndroidBitmap()
    }

    private fun DrawScope.drawGarden(place: Place, night: Boolean) {
        val look = seasonLook(month, night)
        val up = if (sunUp) 1f else 0f
        val ground = place.foot - 0.10f
        drawRect(Brush.verticalGradient(listOf(lerp(look.dawn[0], look.sky[0], up), lerp(look.dawn[1], look.sky[1], up)), endY = size.height * ground))
        val r = 9 * density
        // It rises when the medicine is recorded, the same as in the app.
        val sun = if (sunUp) Offset(size.width * place.sun.x, size.height * place.sun.y) else Offset(size.width * place.sun.x, size.height * (ground - 0.02f))
        val random = Random(7)
        if (night) repeat(14) { drawCircle(Color.White.copy(alpha = 0.3f + 0.5f * random.nextFloat()), density * (0.5f + 0.5f * random.nextFloat()), Offset(random.nextFloat() * size.width, random.nextFloat() * size.height * ground * 0.8f)) }
        val light = if (night) Color(0xFFF4E9C8) else lerp(Color(0xFFFFB27A), Color(0xFFFFE08A), up)
        drawCircle(Brush.radialGradient(0f to light.copy(alpha = 0.6f), 0.45f to light.copy(alpha = 0.22f), 1f to light.copy(alpha = 0f), center = sun, radius = r * 3.4f), r * 3.4f, sun)
        drawCircle(if (night) lerp(Color(0xFFE2C7A8), Color(0xFFFBF3DA), up) else lerp(light, Color.White, 0.25f), r, sun)
        drawHill(look.hills[1], ground, 0.02f, 0.6f)
        drawHill(look.hills[3], ground + 0.04f, 0.016f, 2.4f)
        if (look.snow) repeat(16) { drawCircle(Color.White.copy(alpha = if (night) 0.5f else 0.9f), density * (0.8f + random.nextFloat()), Offset(random.nextFloat() * size.width, random.nextFloat() * size.height * 0.9f)) }
        val share = if (habits.isEmpty()) 0f else done / habits.size.toFloat()
        val growth = if (opened) 1f else 0.12f + 0.78f * share
        val foot = Offset(size.width * place.x, size.height * place.foot)
        val height = minOf(size.height * place.plant, size.width * 1.02f, foot.y - 4 * density)
        drawOval(Color.White.copy(alpha = if (night) 0.10f else 0.4f), foot - Offset(height * 0.3f, height * 0.045f), Size(height * 0.6f, height * 0.11f))
        // A sprout is drawn larger, or it would be a speck at this size.
        drawPlant(bloom?.species ?: 0, bloom?.variant ?: 0, plantSeed(today), foot, height * (1f + 1.4f * (1f - growth).pow(4)), growth, if (opened) 1f else 0f, 0f, garden.entries.any { it.day == today && it.level >= 2 })
    }

    private fun DrawScope.drawHill(color: Color, top: Float, swell: Float, phase: Float) = drawPath(
        Path().apply {
            moveTo(0f, size.height)
            for (i in 0..24) lineTo(size.width * i / 24, size.height * (top + swell * sin(i / 24f * PI * 1.6 + phase).toFloat()))
            lineTo(size.width, size.height)
            close()
        },
        color,
    )
}

/** Keeps its name, because a widget that is already on the home screen belongs to it. */
class GardenWidgetReceiver : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) = when (intent.action) {
        GardenWidget.CHECK, GardenWidget.UNCHECK, GardenWidget.UNDO -> work { GardenWidget.tap(context, intent) }
        else -> super.onReceive(context, intent)
    }
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = work {
        GardenWidget.refresh(context)
        Anki.catchUp(context, Store.get(context))
    }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = work { GardenWidget.refresh(context) }

    private fun work(block: suspend () -> Unit) {
        val pending: PendingResult? = goAsync()
        CoroutineScope(Dispatchers.Default).launch { try { block() } finally { pending?.finish() } }
    }
}
