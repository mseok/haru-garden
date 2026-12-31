@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package dev.mseok.harugarden.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import dev.mseok.harugarden.R
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.launch

val LocalToasts = staticCompositionLocalOf<SnackbarHostState?> { null }

/** The height of the fixed buttons at the bottom of a page, so that a message appears above them and never on them. */
class FooterRoom { var height by mutableIntStateOf(0); var owner: Any? = null }
val LocalFooterRoom = staticCompositionLocalOf { FooterRoom() }

// ---------------------------------------------------------------- icons

private val HABIT_ICONS = linkedMapOf(
    "💊" to R.drawable.habit_pill, "🧠" to R.drawable.habit_brain, "💪" to R.drawable.habit_workout, "🚶" to R.drawable.habit_walk,
    "💧" to R.drawable.habit_water, "📖" to R.drawable.habit_book, "🧘" to R.drawable.habit_calm, "🛏️" to R.drawable.habit_bed,
    "✍️" to R.drawable.habit_write, "🎸" to R.drawable.habit_music, "🧹" to R.drawable.habit_clean, "🥗" to R.drawable.habit_food,
    "☀️" to R.drawable.habit_sun, "🦷" to R.drawable.habit_tooth, "🌙" to R.drawable.habit_moon, "⭐" to R.drawable.habit_star,
    "❤️" to R.drawable.habit_heart, "🪴" to R.drawable.habit_plant,
)

/** The drawing for an icon as it is stored with a habit, or null for an emoji that has none. */
@DrawableRes
fun habitIcon(icon: String): Int? = HABIT_ICONS[icon] ?: HABIT_ICONS[icon.removeSuffix("\uFE0F")] ?: HABIT_ICONS["$icon\uFE0F"]

@Composable
fun HabitIcon(icon: String, tint: Color = gardenColors.leaf, size: Dp = 28.dp) {
    val drawing = habitIcon(icon)
    if (drawing != null) Icon(painterResource(drawing), null, Modifier.size(size), tint)
    else Box(Modifier.size(size), contentAlignment = Alignment.Center) { Text(icon, fontSize = with(LocalDensity.current) { (size * 0.78f).toSp() }) }
}

@Composable
fun IconAction(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, enabled: Boolean = true, onClick: () -> Unit) =
    IconButton(onClick, modifier, enabled) { Icon(painterResource(icon), label, tint = if (enabled) tint else tint.copy(alpha = 0.3f)) }

// ---------------------------------------------------------------- blossom

private const val VIEW = 24f
private fun path(data: String) = PathParser().parsePathString(data).toPath()
private val FILLED by lazy { path("M7.02 5.15A5.06 5.06 0 0 1 16.98 5.15A5.06 5.06 0 0 1 20.06 14.62A5.06 5.06 0 0 1 12 20.47A5.06 5.06 0 0 1 3.94 14.62A5.06 5.06 0 0 1 7.02 5.15Z") }
private val OUTLINE by lazy { path("M7.29 5.52A4.78 4.78 0 0 1 16.71 5.52A4.78 4.78 0 0 1 19.62 14.48A4.78 4.78 0 0 1 12 20.01A4.78 4.78 0 0 1 4.38 14.48A4.78 4.78 0 0 1 7.29 5.52Z") }
private val TICK by lazy { PathMeasure().apply { setPath(path("M8.2 12.3l2.7 2.7 5-5.5"), false) } }
private val MIDDLE = Offset(12f, 12f)

/** A five-petal blossom filling the square canvas. [fill] runs from the outline (0) to the full flower with its tick (1). */
fun DrawScope.drawBlossom(fill: Float, colors: GardenColors, extra: Boolean = false, tick: Boolean = true, petal: Color = colors.petal) =
    withTransform({ scale(size.minDimension / VIEW, size.minDimension / VIEW, Offset.Zero) }) {
        if (fill < 1f) drawPath(OUTLINE, colors.outline, style = Stroke(1.5f))
        if (fill <= 0f) return@withTransform
        if (extra) rotate(36f * fill, MIDDLE) { scale(1.14f * fill, MIDDLE) { drawPath(FILLED, colors.petalSoft) } }
        rotate(-36f * (1 - fill), MIDDLE) { scale((0.3f + 0.7f * fill) * if (extra) 0.93f else 1f, MIDDLE) { drawPath(FILLED, petal, alpha = (fill * 3).coerceAtMost(1f)) } }
        if (tick) {
            val part = Path()
            TICK.getSegment(0f, TICK.length * ((fill - 0.4f) / 0.6f).coerceIn(0f, 1f), part, true)
            drawPath(part, colors.onPetal, style = Stroke(2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

/** The check of everything but medicine: an outline that turns into a flower. It answers the finger at once; the record follows a moment later. */
@Composable
fun BlossomCheck(done: Boolean, label: String, onToggle: (Boolean) -> Unit, extra: Boolean = false, enabled: Boolean = true) {
    var shown by remember(done) { mutableStateOf(done) }
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier.size(56.dp).clip(CircleShape)
            .toggleable(shown, enabled, Role.Checkbox) { shown = it; haptics.performHapticFeedback(if (it) HapticFeedbackType.Confirm else HapticFeedbackType.TextHandleMove); onToggle(it) }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { BlossomMark(shown, extra = extra && shown) }
}

/** The same drawing where it cannot be tapped by itself. */
@Composable
fun BlossomMark(done: Boolean, extra: Boolean = false) {
    val fill = animateFloatAsState(if (done) 1f else 0f, spring(0.6f, 800f), label = "blossom")
    val colors = gardenColors
    Canvas(Modifier.size(34.dp)) { drawBlossom(fill.value, colors, extra) }
}

/** How much of a set is found: small flowers in a row. */
@Composable
fun MiniBlossoms(found: Int, total: Int, modifier: Modifier = Modifier) {
    val colors = gardenColors
    Canvas(modifier.size((total * 11 - 3).dp, 8.dp)) {
        val step = 11.dp.toPx()
        repeat(total) { i ->
            withTransform({ translate(i * step, 0f); scale(size.height / VIEW, size.height / VIEW, Offset.Zero) }) { drawPath(FILLED, if (i < found) colors.petal else colors.line) }
        }
    }
}

/** Medicine never gets a flower: a plain round tick in its own blue. */
@Composable
fun MedTick(modifier: Modifier = Modifier, size: Dp = 26.dp) {
    val med = medColors
    Canvas(modifier.size(size)) {
        withTransform({ scale(this@Canvas.size.width / VIEW, this@Canvas.size.width / VIEW, Offset.Zero) }) {
            drawCircle(med.med, 11f, MIDDLE)
            drawPath(Path().apply { moveTo(7.5f, 12.3f); relativeLineTo(3f, 3f); relativeLineTo(6f, -6.5f) }, med.onMed, style = Stroke(2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

// ---------------------------------------------------------------- rows

/**
 * One row of a connected group. [icon] is the emoji stored with a habit. The row's corners grow rounder while it is held.
 * With large text, [trailing] moves under the text when [wrap] is set, which every row with a button there should do.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    index: Int = 0,
    count: Int = 1,
    support: String? = null,
    icon: String? = null,
    medicine: Boolean = false,
    iconTint: Color = if (medicine) medColors.med else gardenColors.leaf,
    leading: (@Composable () -> Unit)? = null,
    container: Color = if (medicine) medColors.medSoft else gardenColors.row,
    content: Color = if (medicine) medColors.onMedSoft else gardenColors.ink,
    supportColor: Color = if (medicine) medColors.onMedSoft else gardenColors.inkSoft,
    minHeight: Dp = 68.dp,
    onClick: (() -> Unit)? = null,
    clickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
    /** In place of a click, for rows that switch something. */
    gesture: Modifier? = null,
    wrap: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    below: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val round = animateFloatAsState(if (pressed && onClick != null) 1f else 0f, spring(0.6f, 800f), label = "press")
    val under = wrap && trailing != null && LocalDensity.current.fontScale >= 1.3f
    CompositionLocalProvider(LocalContentColor provides content) {
        Column(
            modifier.fillMaxWidth()
                .graphicsLayer {
                    val r = round.value.coerceIn(0f, 1f)
                    val top = lerp(if (index == 0) 22.dp else 6.dp, 16.dp, r)
                    val bottom = lerp(if (index == count - 1) 22.dp else 6.dp, 16.dp, r)
                    shape = RoundedCornerShape(top, top, bottom, bottom)
                    clip = true
                }
                .background(container)
                .then(gesture ?: if (onClick == null) Modifier else Modifier.combinedClickable(source, ripple(), onClickLabel = clickLabel, onLongClickLabel = longClickLabel, onLongClick = onLongClick, onClick = onClick))
                .animateContentSize(spring(1f, 800f)),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = minHeight).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (leading != null) { leading(); Spacer(Modifier.size(16.dp)) }
                else if (icon != null) { HabitIcon(icon, tint = iconTint); Spacer(Modifier.size(16.dp)) }
                Column(Modifier.weight(1f).padding(vertical = 10.dp).padding(end = 10.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (support != null) Text(support, color = supportColor, style = MaterialTheme.typography.bodySmall)
                }
                if (trailing != null && !under) trailing()
            }
            if (trailing != null && under) Row(Modifier.align(Alignment.End).padding(end = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, content = trailing)
            if (below != null) below()
        }
    }
}

@Composable
fun ToggleRow(title: String, on: Boolean, index: Int = 0, count: Int = 1, support: String? = null, onChange: (Boolean) -> Unit) = ListRow(
    title, Modifier, index, count, support, minHeight = 60.dp, gesture = Modifier.toggleable(on, role = Role.Switch, onValueChange = onChange),
    trailing = { GardenSwitch(on, Modifier.padding(end = 10.dp)) },
)

@Composable
fun GardenSwitch(on: Boolean, modifier: Modifier = Modifier) = Switch(
    on, null, modifier,
    colors = SwitchDefaults.colors(uncheckedTrackColor = gardenColors.sunk, uncheckedBorderColor = gardenColors.outline, uncheckedThumbColor = gardenColors.outline),
)

/** A connected group of rows with the small gap between them. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp), content = content)

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(start = 6.dp, top = 24.dp, bottom = 8.dp).semantics { heading() }, gardenColors.inkSoft, style = MaterialTheme.typography.titleSmall)

@Composable
fun Next(tint: Color = gardenColors.outline) = Icon(painterResource(R.drawable.ic_next), null, Modifier.padding(end = 8.dp).size(22.dp), tint)

// ---------------------------------------------------------------- buttons and choices

/** The one thing to do on a screen. */
@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, container: Color = gardenColors.leaf, content: Color = gardenColors.onLeaf, onClick: () -> Unit) =
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 60.dp), enabled, CircleShape, ButtonDefaults.buttonColors(container, content), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)) {
        Text(text, fontSize = 18.sp, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }

/** A button inside a row. */
@Composable
fun SmallButton(text: String, modifier: Modifier = Modifier, container: Color = gardenColors.leaf, content: Color = gardenColors.onLeaf, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = 44.dp), shape = CircleShape, colors = ButtonDefaults.buttonColors(container, content), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) { Text(text) }

/** One choice out of a few, always all in view. */
@Composable
fun <T> Choices(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    Row(modifier.fillMaxWidth().background(gardenColors.sunk, RoundedCornerShape(24.dp)).padding(4.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(20.dp)).background(if (on) gardenColors.row else Color.Transparent)
                    .selectable(on, role = Role.RadioButton) { onSelect(value) }.padding(horizontal = 6.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = if (on) gardenColors.ink else gardenColors.inkSoft, style = if (on) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center) }
        }
    }
}

/** A short fact next to a title. */
@Composable
fun Tag(text: String, modifier: Modifier = Modifier) =
    Surface(modifier, CircleShape, gardenColors.petalSoft, gardenColors.onPetalSoft) { Text(text, Modifier.padding(horizontal = 12.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium) }

/** A small umbrella: one of this week's shields. Only an outline once it has been used. */
@Composable
fun Umbrella(open: Boolean, ink: Color = gardenColors.ink) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val at = Offset(w * 0.06f, w * 0.1f)
        val area = Size(w * 0.88f, w * 0.88f)
        val line = Stroke(w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(ink, Offset(w / 2, w * 0.54f), Offset(w / 2, w * 0.94f), w * 0.09f, StrokeCap.Round)
        if (open) drawArc(Color(0xFFF08363), 180f, 180f, true, at, area)
        drawArc(ink, 180f, 180f, true, at, area, style = line)
    }
}

// ---------------------------------------------------------------- screens and sheets

/** The sky colour that fades into the page at the top of every screen without a garden. */
@Composable
fun Modifier.skyTop(): Modifier {
    val colors = gardenColors
    return background(colors.page).drawBehind { drawRect(Brush.verticalGradient(listOf(colors.tint, colors.page), endY = SKY.toPx()), size = Size(size.width, SKY.toPx())) }
}

private val SKY = 200.dp

/** What is scrolled away melts into that sky instead of being cut off: [top] is how far down the screen this edge lies, and above it [solid] stays covered. */
@Composable
fun SkyEdge(top: Dp = SKY, solid: Dp = 0.dp, scrolled: () -> Boolean = { true }) {
    val colors = gardenColors
    val height = solid + 14.dp
    val sky = { y: Dp -> lerp(colors.tint, colors.page, (y / SKY).coerceAtMost(1f)) }
    val brush = remember(colors, top, solid) { Brush.verticalGradient(0f to sky(top), solid / height to sky(top + solid), 1f to sky(top + height).copy(alpha = 0f)) }
    Box(Modifier.fillMaxWidth().height(height).drawBehind { if (scrolled()) drawRect(brush) })
}

/** A screen that covers the tabs: back, a large title that scrolls away, rows, and a fixed [footer] for its one main action. */
@Composable
fun SubScreen(title: String?, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, footer: (@Composable ColumnScope.() -> Unit)? = null, scroll: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    CompositionLocalProvider(LocalContentColor provides gardenColors.ink) {
        Column(Modifier.fillMaxSize().skyTop().statusBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(R.drawable.ic_back, "뒤로", onClick = onBack)
                Spacer(Modifier.weight(1f))
                actions()
            }
            Box(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth()) {
                Column(Modifier.fillMaxHeight().verticalScroll(scroll).padding(horizontal = 16.dp)) {
                    if (title != null) Text(title, Modifier.padding(start = 6.dp, top = 8.dp, bottom = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                    content()
                    Spacer(Modifier.height(24.dp))
                    if (footer == null) Spacer(Modifier.navigationBarsPadding())
                }
                SkyEdge(WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp) { scroll.value > 0 }
                if (footer != null) Fade(Modifier.align(Alignment.BottomCenter), 24.dp)
            }
            val room = LocalFooterRoom.current
            if (footer != null) DisposableEffect(room) { val me = Any(); room.owner = me; onDispose { if (room.owner === me) room.height = 0 } }
            if (footer != null) Column(Modifier.onSizeChanged { room.height = it.height }.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally, content = footer)
        }
    }
}

/** The end of a list melting into the page above something fixed. */
@Composable
fun Fade(modifier: Modifier = Modifier, height: Dp) =
    Box(modifier.fillMaxWidth().height(height).background(Brush.verticalGradient(listOf(gardenColors.page.copy(alpha = 0f), gardenColors.page))))

/**
 * Looking closer, or choosing, without leaving the screen. Swiping it away never changes anything.
 * [content] gets a function that closes it with its animation. With [bleed] it begins at the very top, under the handle.
 */
@Composable
fun Sheet(onDismiss: () -> Unit, padding: PaddingValues = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), bleed: Boolean = false, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val toasts = LocalToasts.current
    LaunchedEffect(Unit) { toasts?.currentSnackbarData?.dismiss() } // An older one would cover what is asked here.
    ModalBottomSheet(
        onDismiss, sheetState = state, shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), containerColor = gardenColors.page, contentColor = gardenColors.ink,
        scrimColor = Color.Black.copy(alpha = 0.42f),
        dragHandle = if (bleed) null else ({ Handle() }),
    ) {
        Box {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(padding)) {
                content { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
            }
            if (bleed) Handle(Modifier.align(Alignment.TopCenter))
            toasts?.let { Toasts(it, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)) } // A sheet covers the one on the screen.
        }
    }
}

@Composable
private fun Handle(modifier: Modifier = Modifier) = Box(modifier.padding(vertical = 10.dp).size(32.dp, 4.dp).background(gardenColors.outline, CircleShape).semantics { contentDescription = "아래로 밀어 닫기" })

@Composable
fun SheetTitle(text: String, support: String? = null) = Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 14.dp)) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    if (support != null) Text(support, Modifier.padding(top = 2.dp), gardenColors.inkSoft, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(horizontal = 6.dp), gardenColors.inkSoft, style = MaterialTheme.typography.bodySmall)
