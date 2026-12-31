package dev.mseok.harugarden.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.Page
import dev.mseok.harugarden.R
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.sinceDayStart
import java.time.LocalTime
import kotlin.math.abs
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Every habit in its order, with its reminder. Reached from today's list and from the settings. */
@Composable
fun HabitsScreen(model: AppModel, garden: Garden, today: Long, onClose: () -> Unit) {
    val (medicine, others) = remember(garden.habits) { garden.habits.filter { it.archived == null }.partition { it.kind == Kind.MEDICATION } }
    val stopped = remember(garden.habits) { garden.habits.filter { it.archived != null } }
    var timing by remember { mutableStateOf<Habit?>(null) }
    val askNotifications = rememberNotificationPermission(model.sayWhenSilent())
    val scroll = rememberScrollState()

    // Only the order is written, onto the habits as they are at that moment, so that a reminder changed meanwhile cannot be lost.
    fun arrange(order: List<Long>) = model.act { reorder(habits().sortedBy { order.indexOf(it.id) }) }
    fun move(medicine: List<Long>, others: List<Long>) {
        val before = garden.habits.map { it.id }
        val after = medicine + others + stopped.map { it.id }
        if (after == before) return
        arrange(after)
        model.say("순서를 바꿨어요", "되돌리기") { arrange(before) }
    }
    fun remind(habit: Habit, minute: Int?) {
        timing = null
        if (minute == habit.reminder) return
        val changed = habit.copy(reminder = minute)
        model.act { save(changed) }
        model.say(reminderReceipt(changed), "되돌리기") { model.act { putBack(habit) } }
        if (minute != null) askNotifications()
    }
    fun byTime(habits: List<Habit>) = habits.sortedBy { habit -> habit.reminder?.let { sinceDayStart(it, garden.dayStartsAt) } ?: Int.MAX_VALUE }.map { it.id }

    SubScreen("습관", onClose, scroll = scroll, actions = {
        val sorted = byTime(medicine) to byTime(others)
        if (sorted != medicine.map { it.id } to others.map { it.id }) TextButton({ move(sorted.first, sorted.second) }) { Text("알림 시간 순으로") }
    }) {
        @Composable fun rows(habits: List<Habit>, onOrder: (List<Long>) -> Unit) = Reorderable(habits, scroll, onOrder) { habit, index, count, held, modifier, handle ->
            val med = habit.kind == Kind.MEDICATION
            ListRow(
                habit.name, modifier, index, count, icon = habit.icon, medicine = med,
                support = if (med) habit.anchor.ifBlank { "매일" } else daysText(habit.days),
                onClick = if (held) null else { { model.open(Page.Edit(habit.id)) } }, clickLabel = "고치기", wrap = true,
                trailing = {
                    val none = habit.reminder == null
                    Chip(
                        habit.reminder?.let(::minuteOfDay) ?: "알림 없음", label = "알림 시간 바꾸기",
                        container = if (none) Color.Transparent else if (med) gardenColors.row.copy(alpha = if (gardenColors.dark) 0.35f else 0.75f) else gardenColors.sunk,
                        content = if (med) medColors.onMedSoft else if (none) gardenColors.inkSoft else gardenColors.ink,
                    ) { timing = habit }
                    if (habits.size > 1) Icon(painterResource(R.drawable.ic_drag), null, handle.size(48.dp).padding(12.dp), if (med) medColors.med else gardenColors.outline)
                    else Spacer(Modifier.width(10.dp))
                },
            )
        }
        if (medicine.isNotEmpty()) { rows(medicine) { move(it, others.map { h -> h.id }) }; Spacer(Modifier.height(12.dp)) }
        if (others.isNotEmpty()) rows(others) { move(medicine.map { h -> h.id }, it) }
        ListRow(
            "습관 더하기", Modifier.padding(top = 12.dp), content = gardenColors.leaf, minHeight = 60.dp, onClick = { model.open(Page.Edit(null)) },
            leading = { Icon(painterResource(R.drawable.ic_add), null, Modifier.size(28.dp), gardenColors.leaf) },
        )
        if (stopped.isNotEmpty()) StoppedHabits(model, stopped)
    }
    timing?.let { habit ->
        TimeDialog(
            LocalTime.ofSecondOfDay((habit.reminder ?: (20 * 60)) * 60L), "${habit.name} 알림", onPick = { remind(habit, it.hour * 60 + it.minute) }, onDismiss = { timing = null },
            onClear = if (habit.reminder == null) null else { { remind(habit, null) } },
        )
    }
}

/** What is being dragged, and where everything else goes meanwhile. */
private class Drag(private val gap: Float) {
    var order by mutableStateOf(emptyList<Long>())
    val heights = mutableStateMapOf<Long, Int>()
    var id by mutableStateOf<Long?>(null)
    var moved by mutableFloatStateOf(0f)
    /** Counts the drops: every row starts from its new place without sliding there a second time. */
    var drops by mutableIntStateOf(0)

    fun space(id: Long) = (heights[id] ?: 0) + gap
    /** How far the dragged row has to go to stand at [slot] among the others. */
    private fun way(slot: Int): Float = id.let { held -> (order - held!!).take(slot).sumOf { space(it).toDouble() } - order.takeWhile { it != held }.sumOf { space(it).toDouble() } }.toFloat()
    val slot by derivedStateOf { if (id == null) 0 else order.indices.minBy { abs(way(it) - moved) } }
    val shown by derivedStateOf { id.let { held -> if (held == null) order else (order - held).toMutableList().apply { add(slot, held) } } }
    fun landing() = way(slot)
}

/**
 * Rows that can be put in another order, by their handle at once or by the row itself after holding it. The others make room
 * while the finger moves, and [onOrder] is told when it lets go. Screen readers get "위로" and "아래로" instead.
 */
@Composable
private fun Reorderable(habits: List<Habit>, scroll: ScrollState, onOrder: (List<Long>) -> Unit, row: @Composable (Habit, Int, Int, Boolean, Modifier, Modifier) -> Unit) {
    val gap = with(LocalDensity.current) { 2.dp.toPx() }
    val drag = remember { Drag(gap) }
    val ids = habits.map { it.id }
    var given by remember { mutableStateOf(emptyList<Long>()) }
    if (given != ids) { given = ids; drag.order = ids } // At once: a frame with the old list would show a removed habit.
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val report by rememberUpdatedState(onOrder)
    fun drop() {
        if (drag.id != null) scope.launch {
            animate(drag.moved, drag.landing(), animationSpec = spring(1f, 1600f)) { at, _ -> drag.moved = at }
            val order = drag.shown
            drag.order = order; drag.id = null; drag.moved = 0f; drag.drops++
            report(order)
        }
    }
    fun swap(from: Int, by: Int): Boolean {
        val order = drag.order.toMutableList()
        order.add(from + by, order.removeAt(from))
        drag.order = order
        report(order)
        return true
    }
    LaunchedEffect(drag.id) { if (drag.id != null) snapshotFlow { drag.slot }.drop(1).collect { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) } }
    Group {
        drag.order.forEachIndexed { at, id ->
            val habit = habits.find { it.id == id } ?: return@forEachIndexed
            key(id) {
                val held = drag.id == id
                val index = drag.shown.indexOf(id)
                val aside = remember(drag.drops) { Animatable(0f) }
                val goal = if (held || index == at) 0f else (index - at) * drag.space(drag.id ?: id)
                LaunchedEffect(aside, goal) { aside.animateTo(goal, spring(0.8f, 700f)) }
                val place = remember { mutableStateOf<LayoutCoordinates?>(null) }
                if (held) KeepInView(drag, scroll, place)
                val detect: suspend PointerInputScope.(Boolean) -> Unit = { slowly ->
                    val start: (Offset) -> Unit = { if (drag.id == null) { drag.moved = 0f; drag.id = id; haptics.performHapticFeedback(HapticFeedbackType.LongPress) } }
                    val go = { change: PointerInputChange, by: Float -> change.consume(); drag.moved += by }
                    if (slowly) detectDragGesturesAfterLongPress(start, ::drop, ::drop) { change, by -> go(change, by.y) }
                    else detectVerticalDragGestures(start, ::drop, ::drop) { change, by -> go(change, by) }
                }
                row(
                    habit, if (held) 0 else index, if (held) 1 else habits.size, held,
                    Modifier.onSizeChanged { drag.heights[id] = it.height }.onGloballyPositioned { place.value = it }.zIndex(if (held) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (held) drag.moved else aside.value
                            if (held) { shadowElevation = 8.dp.toPx(); shape = RoundedCornerShape(22.dp); scaleX = 1.02f; scaleY = 1.02f }
                        }
                        .then(if (habits.size < 2) Modifier else Modifier.pointerInput(id) { detect(true) })
                        .semantics {
                            customActions = listOfNotNull(
                                CustomAccessibilityAction("위로") { swap(at, -1) }.takeIf { at > 0 },
                                CustomAccessibilityAction("아래로") { swap(at, 1) }.takeIf { at < habits.lastIndex },
                            )
                        },
                    Modifier.pointerInput(id) { detect(false) },
                )
            }
        }
    }
}

/** Scrolls on while a row is held at the edge of the screen. */
@Composable
private fun KeepInView(drag: Drag, scroll: ScrollState, place: State<LayoutCoordinates?>) {
    val window = LocalWindowInfo.current.containerSize.height
    val edge = with(LocalDensity.current) { 96.dp.toPx() }
    LaunchedEffect(Unit) {
        fun beyond(): Float {
            val at = place.value?.takeIf { it.isAttached } ?: return 0f
            val top = at.positionInWindow().y + drag.moved
            return (top + at.size.height - (window - edge)).coerceAtLeast(0f) + (top - edge).coerceAtMost(0f)
        }
        snapshotFlow { beyond() != 0f }.collectLatest { outside ->
            while (outside) {
                withFrameNanos { }
                val by = scroll.scrollBy((beyond() * 0.12f).coerceIn(-24f, 24f))
                if (by == 0f) break
                drag.moved += by
            }
        }
    }
}
