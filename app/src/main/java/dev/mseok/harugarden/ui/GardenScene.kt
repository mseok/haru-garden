package dev.mseok.harugarden.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Journey
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.Mark
import dev.mseok.harugarden.data.seasonOf
import dev.mseok.harugarden.data.seasonStart
import dev.mseok.harugarden.flora.drawPlant
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** One day's place in the ground. [mark] is null before the garden began and for days still to come. */
data class Plot(val day: Long, val mark: Mark?, val species: Int, val variant: Int, val growth: Float, val open: Boolean, val rich: Boolean)

/** Four weeks of plots, oldest first, plus what flies over them. */
data class Scene(val plots: List<Plot>, val week: Int, val today: Long?, val look: SeasonLook, val butterflies: Int, val golden: Int, val sunUp: Boolean) {
    /** What is painted once and kept: everything but today's plant, whose growing must not repaint the other weeks. */
    val ground: Ground get() = Ground(plots.map { if (it.day == today) Plot(it.day, null, 0, 0, 0f, open = false, rich = false) else it }, week, today, look)
}

data class Ground(val plots: List<Plot>, val week: Int, val today: Long?, val look: SeasonLook)

fun sceneOf(garden: Garden, journey: Journey, season: Int, today: Long, night: Boolean): Scene {
    val start = seasonStart(season, journey.start)
    val medicine = garden.habits.filter { it.kind == Kind.MEDICATION }.map { it.id }.toSet()
    val plots = (start until start + 28).map { day ->
        val done = garden.entriesByDay[day].orEmpty().filter { it.level > 0 && it.habitId !in medicine }
        val due = garden.due(day).size
        val bloom = garden.bloomByDay[day]
        val open = bloom?.open == true
        val share = if (due == 0) (if (done.isEmpty()) 0f else 1f) else (done.size.toFloat() / due).coerceAtMost(1f)
        Plot(day, journey.marks[day], bloom?.species ?: 0, bloom?.variant ?: 0, if (open) 1f else SPROUT + (0.9f - SPROUT) * share, open, open && garden.richOn(day))
    }
    val current = season == seasonOf(today, journey.start)
    val todaysMedicine = garden.habits.filter { it.kind == Kind.MEDICATION && it.activeOn(today) }
    return Scene(
        plots,
        week = if (current) ((today - start) / 7).toInt() else 3,
        today = today.takeIf { current },
        look = seasonLook(date(start).monthValue, night),
        butterflies = journey.savedShields.filterKeys { it in start until start + 28 }.values.sum(),
        golden = journey.comebacks.count { it in start until start + 28 },
        sunUp = !current || todaysMedicine.all { habit -> garden.entriesByDay[today].orEmpty().any { it.habitId == habit.id && it.level > 0 } },
    )
}

/** Whoever did the long version of something gets more blossoms on that day's plant. */
fun Garden.richOn(day: Long): Boolean = entriesByDay[day].orEmpty().any { it.level >= 2 }

private const val SPROUT = 0.12f

data class SeasonLook(val name: String, val night: Boolean, val sky: List<Color>, val dawn: List<Color>, val hills: List<Color>, val grass: Color, val snow: Boolean, val ink: Color)

fun seasonLook(month: Int, night: Boolean): SeasonLook {
    fun colors(vararg hex: Long) = hex.map { Color(it) }
    return if (night) {
        val sky = colors(0xFF0E1B33, 0xFF1D3A52)
        val dawn = colors(0xFF15182F, 0xFF3B3350)
        when (month) {
            12, 1, 2 -> SeasonLook("겨울", true, sky, dawn, colors(0xFF2C4257, 0xFF37506A, 0xFF46617C, 0xFF4F6B86), Color(0xFF7D97B0), true, Color(0xFFEAF2FA))
            3, 4, 5 -> SeasonLook("봄", true, sky, dawn, colors(0xFF1D3B3C, 0xFF22483F, 0xFF285643, 0xFF2F6548), Color(0xFF5C9A6C), false, Color(0xFFEAF5EC))
            6, 7, 8 -> SeasonLook("여름", true, sky, dawn, colors(0xFF16383A, 0xFF1A463D, 0xFF1F5540, 0xFF256544), Color(0xFF4C9762), false, Color(0xFFE6F5EA))
            else -> SeasonLook("가을", true, sky, dawn, colors(0xFF3A3440, 0xFF483C3C, 0xFF574638, 0xFF665036), Color(0xFFA5834F), false, Color(0xFFF7EEE0))
        }
    } else {
        when (month) {
            12, 1, 2 -> SeasonLook("겨울", false, colors(0xFFA9D3EC, 0xFFE6F3F8), colors(0xFFC9BFE0, 0xFFFBE3D8), colors(0xFFC3D7E4, 0xFFD5E4ED, 0xFFE6F0F5, 0xFFF7FBFC), Color(0xFFA9C2CF), true, Color(0xFF1E3546))
            3, 4, 5 -> SeasonLook("봄", false, colors(0xFFAEDDF0, 0xFFF1F6E4), colors(0xFFD6C6E6, 0xFFFDE6D3), colors(0xFFB9DDB8, 0xFFA3D2A2, 0xFF8DC68F, 0xFF7ABB80), Color(0xFF4E9A5C), false, Color(0xFF1C3D28))
            6, 7, 8 -> SeasonLook("여름", false, colors(0xFF7FCBEA, 0xFFDDF3EE), colors(0xFFB9C4EA, 0xFFFFE1C4), colors(0xFF9FD3B4, 0xFF80C49A, 0xFF62B481, 0xFF4BA36D), Color(0xFF2F7F4F), false, Color(0xFF0B2316))
            else -> SeasonLook("가을", false, colors(0xFFA7D0E0, 0xFFFBEFD8), colors(0xFFD2BEDC, 0xFFFFDDBB), colors(0xFFE3CF9C, 0xFFDCBD7C, 0xFFD2AA62, 0xFFC79750), Color(0xFF94692E), false, Color(0xFF3D2A12))
        }
    }
}

/** Where a plot is on screen. The current week stands in front and older weeks climb the hills behind it. */
data class Spot(val base: Offset, val height: Float)

/**
 * The lie of the land in a scene of [size]. The date is written on the topmost [sky] pixels, so today's plant ends below
 * them. The weekdays are written on the lowest [soil] pixels, so no plant stands there.
 */
class Land(val size: Size, val sky: Float = 0f, soil: Float = 0f) {
    private val front = if (soil > 0f) size.height * (1 - WAVE) - soil else size.height * 0.80f
    /** The last hill. With large text it stays below what is written in the sky. */
    private val ridge = maxOf(size.height * 0.42f, min(sky + size.height * 0.1f, size.height * 0.55f))
    /** What the size of every plant is measured in. */
    private val unit = minOf(size.height * 0.36f, size.width / 7 * 2f, (front - ridge) * 0.88f)

    fun rowY(row: Int) = front + (ridge - front) * ROW_CLIMB[row]
    fun hillY(row: Int, x: Float): Float = rowY(row) + sin(x / size.width * PI * (1.3 + row * 0.35) + row * 1.7).toFloat() * size.height * WAVE

    /** The place of plot [index] when [week] is the front row, or null for weeks still to come. */
    fun spot(index: Int, week: Int, today: Int = -1): Spot? {
        val row = week - index / 7
        if (row !in 0..3) return null
        if (index == today) return todaysSpot(index)
        val inset = ROW_INSET[row] * size.width
        val step = (size.width - 2 * inset) / 7
        // Every second row stands in the gaps of the one before it. In front, the last two days make room for today's large plant.
        val aside = if (row > 0) (if (row % 2 == 0) 0.25f else -0.25f) else when (today - index) { 1 -> -0.24f; 2 -> -0.1f; else -> 0f }
        val height = unit * ROW_SCALE[row]
        val x = (inset + step * (index % 7 + 0.5f + aside)).coerceIn(height * 0.44f, size.width - height * 0.44f)
        return Spot(Offset(x, hillY(row, x)), height)
    }

    /** Today's plant is larger than its neighbours and never cut off at an edge. */
    private fun todaysSpot(index: Int): Spot {
        val height = min(unit * TODAY_SCALE, front - sky).coerceAtLeast(unit * ROW_SCALE[0])
        val slot = size.width * (ROW_INSET[0] + (1 - 2 * ROW_INSET[0]) / 7 * (index % 7 + 0.5f))
        val x = if (size.width < height) size.width / 2 else slot.coerceIn(height * 0.44f, size.width - height * 0.44f)
        return Spot(Offset(x, hillY(0, x)), height)
    }
}

/** How far a hill rises and falls, as a share of the height. */
private const val WAVE = 0.018f
/** How far up the hills each week stands, from the front row (0) to the ridge (1). Each row shows most of the one behind it. */
private val ROW_CLIMB = floatArrayOf(0f, 0.42f, 0.74f, 1f)
private val ROW_SCALE = floatArrayOf(0.8f, 0.55f, 0.4f, 0.3f)
private val ROW_INSET = floatArrayOf(0.07f, 0.09f, 0.11f, 0.13f) // Wide enough that Monday's and Sunday's leaves stay on the screen.
/** How much of the sky lies between a row and the eye. It makes the plant of today the one thing that stands out. */
private val ROW_HAZE = floatArrayOf(0.08f, 0.30f, 0.26f, 0.24f)
private const val TODAY_SCALE = 1.45f

private val Scene.todayIndex get() = plots.indexOfFirst { it.day == today }

/** The day whose plant was touched. In front wins, and nothing is found for days still to come. */
fun dayAt(scene: Scene, tap: Offset, land: Land): Long? = scene.plots.indices.mapNotNull { index ->
    val plot = scene.plots[index].takeIf { it.mark != null } ?: return@mapNotNull null
    val spot = land.spot(index, scene.week, scene.todayIndex) ?: return@mapNotNull null
    val half = maxOf(spot.height * 0.35f, land.size.width / 7 * 0.5f)
    val tall = spot.height * when (plot.mark) { Mark.ACTIVE -> 0.4f + 0.7f * plot.growth; Mark.SHIELDED -> 0.5f; else -> 0.35f }
    (plot.day to spot).takeIf { abs(tap.x - spot.base.x) <= half && tap.y in spot.base.y - tall..spot.base.y + spot.height * 0.12f }
}.maxWithOrNull(compareBy<Pair<Long, Spot>> { (it.second.base.y / land.size.height * 10).roundToInt() }.thenBy { -abs(tap.x - it.second.base.x) })?.first

/**
 * Four weeks of days as a garden. [onDay] is called with the day whose plant is touched. [sky] and [soil] are the room
 * for what is written above and below the plants, see [Land].
 */
@Composable
fun GardenScene(
    scene: Scene, modifier: Modifier = Modifier, celebrate: Int = 0, description: String = "정원",
    sky: () -> Int = { 0 }, soil: Dp = 0.dp, onDay: ((Long) -> Unit)? = null,
) {
    val sun by animateFloatAsState(if (scene.sunUp) 1f else 0f, tween(1600, easing = FastOutSlowInEasing), label = "sun")
    val today = scene.plots.firstOrNull { it.day == scene.today }
    val growth = remember { Animatable(today?.growth ?: 0f) }
    val opening = remember { Animatable(if (today?.open == true) 1f else 0f) }
    LaunchedEffect(today?.day, today?.growth, today?.open) {
        if (today == null) return@LaunchedEffect
        if (!today.open) opening.snapTo(0f)
        growth.animateTo(today.growth, spring(0.8f, 200f))
        if (today.open) opening.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    val wind = rememberWind(today != null, today?.growth, celebrate) // The gardens of earlier seasons hang still, like pictures.
    val burst = remember { Animatable(1f) }
    LaunchedEffect(celebrate) {
        if (celebrate == 0) return@LaunchedEffect
        burst.snapTo(0f)
        // The flower may have opened out of sight, during a workout or from the widget. Let it open once more here.
        if (today?.open == true && opening.value == 1f) launch {
            opening.snapTo(0f)
            opening.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
        }
        burst.animateTo(1f, tween(2200, easing = LinearEasing))
    }
    val touch by rememberUpdatedState(onDay)
    val shown by rememberUpdatedState(scene)
    val density = LocalDensity.current
    val land = { size: Size -> Land(size, sky().toFloat(), with(density) { soil.toPx() }) }
    Box(
        modifier.clipToBounds().semantics { contentDescription = description }
            .then(if (onDay == null) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { tap -> dayAt(shown, tap, land(size.toSize()))?.let { touch?.invoke(it) } } }),
    ) {
        // Kept as pictures, so that a snowflake does not redraw four weeks of plants.
        val still = Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        Canvas(still) { drawBackdrop(scene.look, sun, sky = sky().toFloat()) }
        val ground = remember(scene) { scene.ground }.let { remember(it) { it } } // The same instance as long as nothing in it changed.
        Canvas(still) { drawGround(ground, land(size)) }
        val grows = today?.mark == Mark.ACTIVE || today?.mark == Mark.OPEN
        val index = scene.todayIndex
        if (today != null && grows) {
            // The wind turns the finished picture around its foot. Only growing and opening paint the plant again.
            Canvas(Modifier.standing { land(it).spot(index, scene.week, index) }.swaying(wind)) {
                drawPlant(today.species, today.variant, plantSeed(today.day), Offset(size.width / 2, size.height * PLANT_FOOT), size.height / PLANT_BOX, growth.value.coerceIn(0f, 1f), opening.value, 0f, today.rich)
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            if (scene.look.snow) drawSnow(wind.floatValue, scene.look, sky().toFloat())
            if (today != null) {
                land(size).spot(index, scene.week, index)?.let { spot ->
                    if (!grows) drawMark(today, spot, scene.look)
                    if (burst.value < 1f) drawBurst(burst.value, spot.base - Offset(0f, spot.height * 0.75f), celebrate)
                }
            }
            drawButterflies(scene, wind.floatValue)
        }
    }
}

/** The same garden at rest, for a picture that is painted once. */
fun DrawScope.drawScene(scene: Scene, soil: Float = 0f) {
    val land = Land(size, soil = soil)
    drawBackdrop(scene.look, if (scene.sunUp) 1f else 0f)
    drawGround(scene.ground, land)
    val index = scene.todayIndex
    scene.plots.getOrNull(index)?.let { today ->
        val spot = land.spot(index, scene.week, index) ?: return@let
        if (today.mark == Mark.ACTIVE || today.mark == Mark.OPEN) drawPlant(today.species, today.variant, plantSeed(today.day), spot.base, spot.height, today.growth, if (today.open) 1f else 0f, 0f, today.rich)
        else drawMark(today, spot, scene.look)
    }
    if (scene.look.snow) drawSnow(0f, scene.look)
    drawButterflies(scene, 0f)
}

/**
 * The time in seconds as the wind feels it. Snow and wind settle after a while, so an open screen does not keep drawing.
 * A visit, or a change of one of the [stirs], wakes them again.
 */
@Composable
fun rememberWind(blows: Boolean, vararg stirs: Any?): FloatState {
    val still = rememberStill()
    val seconds = remember { mutableFloatStateOf(0f) }
    var visits by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { visits++ }
    LaunchedEffect(still, visits, blows, *stirs) {
        if (still || !blows) return@LaunchedEffect
        var before = withFrameNanos { it }
        var left = STIR_SECONDS
        while (left > 0f) {
            delay(PICTURE_MILLIS) // The wind is slow: 30 pictures a second are enough, also on a 120 Hz screen.
            withFrameNanos {
                val step = ((it - before) / 1e9f).coerceAtMost(0.1f)
                before = it
                left -= step
                seconds.floatValue += step * (left / 3f).coerceIn(0f, 1f)
            }
        }
    }
    return seconds
}

/** The weekdays under the front row. Each one opens its day. */
@Composable
fun WeekButtons(scene: Scene, modifier: Modifier = Modifier, onDay: (Long) -> Unit) = BoxWithConstraints(modifier.fillMaxWidth()) {
    Row(Modifier.fillMaxWidth().padding(horizontal = maxWidth * ROW_INSET[0])) {
        for (column in 0..6) {
            val plot = scene.plots[scene.week * 7 + column]
            val today = plot.day == scene.today
            val state = when { plot.open -> "꽃이 핀 날"; plot.mark == Mark.ACTIVE && !today -> "정원을 돌본 날"; plot.mark == Mark.SHIELDED -> "우산이 지켜준 날"; else -> null }
            Box(
                Modifier.weight(1f).height(48.dp).clip(CircleShape).clickable(enabled = plot.mark != null, onClickLabel = "그날 보기", role = Role.Button) { onDay(plot.day) }
                    .clearAndSetSemantics { contentDescription = longDate(plot.day) + if (today) ", 오늘" else ""; if (state != null) stateDescription = state; if (plot.mark != null) onClick("그날 보기") { onDay(plot.day); true } },
                contentAlignment = Alignment.Center,
            ) {
                if (today) Box(Modifier.size(with(LocalDensity.current) { 24.sp.toDp() }.coerceIn(28.dp, 40.dp)).background(scene.look.ink, CircleShape))
                Text(WEEKDAYS[column], color = if (today) gardenColors.page else scene.look.ink, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private const val STIR_SECONDS = 8f
private const val PICTURE_MILLIS = 26L // Ends on the next frame after 33 ms at 60, 90 and 120 Hz.
private const val SWAY_DEGREES = 1.8f
/** Room around a plant, as a share of its height: 0.65 to each side, 1.05 above its foot and 0.05 below. */
const val PLANT_BOX = 1.1f
private const val PLANT_WIDTH = 1.3f
const val PLANT_FOOT = 1.05f / PLANT_BOX

/** Turns the finished picture of a plant around its foot. */
fun Modifier.swaying(wind: FloatState) = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
    transformOrigin = TransformOrigin(0.5f, PLANT_FOOT)
    rotationZ = SWAY_DEGREES * sin(wind.floatValue * 1.3f)
}

/** A box just large enough for one plant, standing on the spot that [place] finds in the whole scene. */
fun Modifier.standing(place: (Size) -> Spot?) = layout { measurable, constraints ->
    val spot = place(Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()))
    val height = spot?.height ?: 0f
    val box = measurable.measure(Constraints.fixed((height * PLANT_WIDTH).roundToInt(), (height * PLANT_BOX).roundToInt()))
    layout(constraints.maxWidth, constraints.maxHeight) {
        if (spot != null) box.place((spot.base.x - box.width / 2f).roundToInt(), (spot.base.y - box.height * PLANT_FOOT).roundToInt())
    }
}

/** True when the user turned animations off in the system settings. */
@Composable
fun rememberStill(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember { android.provider.Settings.Global.getFloat(resolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

private val PUFFS = listOf(Triple(-0.6f, 0f, 0.55f), Triple(0f, -0.25f, 0.75f), Triple(0.65f, 0f, 0.5f))

/** [sky] is the height of the date and the button at the top. No star shines through them. */
fun DrawScope.drawBackdrop(look: SeasonLook, sun: Float, clouds: Boolean = true, sky: Float = 0f) {
    drawRect(Brush.verticalGradient(listOf(lerp(look.dawn[0], look.sky[0], sun), lerp(look.dawn[1], look.sky[1], sun)), endY = size.height * 0.7f))
    val r = size.minDimension * 0.07f
    // Half behind the hills before the medicine is recorded, up in the sky afterwards. The same every day.
    val center = Offset(size.width * 0.76f, size.height * (0.375f - 0.175f * sun))
    if (look.night) {
        val random = Random(7)
        repeat(36) {
            val color = Color.White.copy(alpha = 0.25f + 0.55f * random.nextFloat())
            val radius = size.minDimension * (0.0015f + 0.003f * random.nextFloat())
            val at = Offset(random.nextFloat() * size.width, random.nextFloat() * size.height * 0.42f)
            if (at.y > sky || at.x / size.width in 0.65f..0.84f) drawCircle(color, radius, at)
        }
        val glow = Color(0xFFF4E9C8)
        drawCircle(Brush.radialGradient(0f to glow.copy(alpha = 0.34f), 0.32f to glow.copy(alpha = 0.20f), 1f to glow.copy(alpha = 0f), center = center, radius = r * 3.2f), r * 3.2f, center)
        drawCircle(lerp(Color(0xFFE2C7A8), Color(0xFFFBF3DA), sun), r, center)
        drawCircle(Color(0x18917F5A), r * 0.2f, center + Offset(-r * 0.3f, -r * 0.2f))
        drawCircle(Color(0x18917F5A), r * 0.13f, center + Offset(r * 0.35f, r * 0.25f))
    } else {
        val color = lerp(Color(0xFFFF9E63), Color(0xFFFFE08A), sun)
        drawCircle(Brush.radialGradient(0f to lerp(color, Color(0xF2FFF6D8), sun), 0.28f to color.copy(alpha = 0.55f), 0.55f to color.copy(alpha = 0.18f), 1f to color.copy(alpha = 0f), center = center, radius = r * 3.6f), r * 3.6f, center)
        drawCircle(lerp(color, Color.White, 0.25f), r * 0.82f, center)
        if (!clouds) return
        val cloud = Color.White.copy(alpha = 0.55f + 0.2f * sun)
        for ((x, y, s) in listOf(Triple(0.93f, 0.285f, 0.75f), Triple(0.56f, 0.32f, 0.5f))) {
            val c = Offset(size.width * x, size.height * y)
            val w = size.minDimension * 0.09f * s
            val shape = Path().apply {
                for ((dx, dy, radius) in PUFFS) addOval(Rect(c + Offset(w * dx, w * dy), w * radius))
                addRoundRect(RoundRect(c.x - w * 1.1f, c.y, c.x + w * 1.1f, c.y + w * 0.52f, CornerRadius(w * 0.26f)))
            }
            drawPath(shape, Brush.verticalGradient(listOf(cloud, cloud.copy(alpha = cloud.alpha * 0.35f)), c.y - w, c.y + w * 0.52f))
        }
    }
}

private fun DrawScope.drawGround(scene: Ground, land: Land) {
    val look = scene.look
    val haze = if (look.night) lerp(look.sky[1], look.hills[1], 0.5f) else look.sky[1]
    val today = scene.plots.indexOfFirst { it.day == scene.today }
    fun hill(y: (Float) -> Float) = Path().apply {
        moveTo(0f, size.height)
        var x = 0f
        while (x <= size.width + 8) { lineTo(x, y(x)); x += 8 }
        lineTo(size.width, size.height)
        close()
    }
    // Far mountains, so that a young garden does not end in nothing.
    drawPath(hill { x -> land.rowY(3) - size.height * (0.055f + 0.03f * sin(x / size.width * 7.5f + 0.6f) + 0.012f * sin(x / size.width * 17f)) }, lerp(look.sky[1], look.hills[0], if (look.night) 0.6f else 0.45f))
    val random = Random(11)
    for (row in 3 downTo 0) {
        drawPath(hill { x -> land.hillY(row, x) - size.height * 0.012f }, look.hills[3 - row])
        // Some grass, so that the hills look alive before the garden has filled them.
        if (row > 0) repeat(if (row == 1) 9 else 6) { i ->
            val x = size.width * (i + 0.15f + 0.7f * random.nextFloat()) / if (row == 1) 9 else 6
            val from = land.hillY(row, x)
            drawTuft(Offset(x, from + (land.hillY(row - 1, x) - size.height * 0.03f - from) * random.nextFloat()), size.height * (0.030f - 0.005f * row), look.grass.copy(alpha = 0.4f))
        }
        scene.plots.forEachIndexed { index, plot ->
            if (scene.week - index / 7 != row) return@forEachIndexed
            val spot = land.spot(index, scene.week, today) ?: return@forEachIndexed
            val h = spot.height
            if (index == today) {
                drawOval(Color.White.copy(alpha = if (look.night) 0.10f else 0.45f), spot.base - Offset(h * 0.32f, h * 0.05f), Size(h * 0.64f, h * 0.12f))
            } else if (plot.mark == Mark.ACTIVE) {
                drawShadow(spot, 0.2f, look)
                drawPlant(plot.species, plot.variant, plantSeed(plot.day), spot.base, h, plot.growth, if (plot.open) 1f else 0f, 0f, plot.rich)
            } else {
                drawMark(plot, spot, look)
            }
        }
        val a = ROW_HAZE[row]
        drawRect(Brush.verticalGradient(0.31f to haze.copy(alpha = 0f), land.rowY(row) / size.height - 0.06f to haze.copy(alpha = a), 1f to haze.copy(alpha = a)))
    }
}

/** The same hills without plants, for one plant that will stand on [spot]. */
fun DrawScope.drawMeadow(look: SeasonLook, spot: Spot) {
    drawBackdrop(look, 1f)
    drawGround(Ground(emptyList(), 0, null, look), Land(size))
    drawShadow(spot, 0.22f, look)
}

/** What stands on the ground also darkens it a little. */
private fun DrawScope.drawShadow(spot: Spot, half: Float, look: SeasonLook) {
    val h = spot.height
    drawOval(lerp(look.grass, look.ink, if (look.night) 0f else 0.4f).copy(alpha = if (look.night) 0.25f else 0.22f), spot.base - Offset(h * half, h * 0.025f), Size(h * half * 2, h * 0.06f))
}

private fun DrawScope.drawTuft(at: Offset, height: Float, color: Color) {
    for ((dx, lean) in TUFT) drawLine(color, at + Offset(height * dx, 0f), at + Offset(height * (dx + lean), -height), height * 0.145f, StrokeCap.Round)
}
private val TUFT = listOf(-0.64f to -0.45f, 0f to 0.09f, 0.64f to 0.55f)

/** Days without a plant: clover on days off, an umbrella where a shield helped, plain grass otherwise. */
fun DrawScope.drawMark(plot: Plot, spot: Spot, look: SeasonLook) {
    val h = spot.height
    val base = spot.base
    if (plot.mark == Mark.SHIELDED) drawShadow(spot, 0.16f, look)
    when (plot.mark) {
        null -> if (plot.day > (0L)) drawOval(look.grass.copy(alpha = 0.35f), base - Offset(h * 0.05f, h * 0.02f), Size(h * 0.1f, h * 0.045f))
        Mark.REST, Mark.PAUSED -> for ((dx, s) in listOf(-0.13f to 0.8f, 0.1f to 1f)) {
            val top = base + Offset(h * dx, -h * 0.16f * s)
            val leaf = if (look.snow && !look.night) Color(0xFF6FA57E) else lerp(look.grass, Color(0xFF7CC48A), 0.5f)
            drawLine(leaf, base + Offset(h * dx * 0.7f, 0f), top, h * 0.018f, StrokeCap.Round)
            repeat(3) { drawCircle(leaf, h * 0.045f * s, top + Offset(cos(it * 2.09f - 1.57f), sin(it * 2.09f - 1.57f)) * (h * 0.045f * s)) }
        }
        Mark.SHIELDED -> {
            val w = h * 0.26f
            val top = base - Offset(0f, h * 0.42f)
            drawLine(lerp(look.ink, Color.Gray, 0.4f), top, base, h * 0.022f, StrokeCap.Round)
            drawArc(Color(0xFFEE7B5B), 180f, 180f, true, top - Offset(w, 0f), Size(w * 2, w * 1.7f))
            drawArc(Color(0xFFFFB79F), 180f, 180f, true, top - Offset(w * 0.38f, 0f), Size(w * 0.76f, w * 1.7f))
        }
        else -> drawTuft(base, h * 0.11f, look.grass.copy(alpha = 0.8f))
    }
}

private class Flake(val speed: Float, val phase: Float, val x: Float, val radius: Float)
private val FLAKES = Random(3).let { r -> List(26) { Flake(0.03f + 0.04f * r.nextFloat(), r.nextFloat(), r.nextFloat(), 0.003f + 0.004f * r.nextFloat()) } }

fun DrawScope.drawSnow(seconds: Float, look: SeasonLook, sky: Float = 0f) {
    val from = maxOf(size.height * 0.2f, sky) // No flake crosses the date.
    for (i in FLAKES.indices) FLAKES[i].let {
        val fallen = (it.phase + seconds * it.speed) % 1f
        val alpha = (if (look.night) 0.5f else 0.85f) * (fallen * 12).coerceAtMost(1f)
        drawCircle(Color.White, size.minDimension * it.radius, Offset((it.x + 0.02f * sin(seconds * 0.6f + i)) * size.width, from + (size.height - from) * fallen), alpha)
    }
}

private fun DrawScope.drawButterflies(scene: Scene, seconds: Float) {
    repeat(min(scene.butterflies, 8)) { drawButterfly(it, seconds, false) }
    repeat(min(scene.golden, 4)) { drawButterfly(it + 20, seconds, true) }
}

fun DrawScope.drawButterfly(index: Int, seconds: Float, golden: Boolean, at: Offset? = null, radius: Float? = null) {
    val random = Random(index * 31 + 5)
    val t = seconds * (0.18f + 0.1f * random.nextFloat()) + index * 2.4f // Far enough apart that they never start in one place.
    val center = at ?: Offset(size.width * (0.5f + 0.42f * sin(t)), size.height * (0.46f + 0.13f * sin(t * 1.7f + 1f)))
    val flap = 0.35f + 0.65f * kotlin.math.abs(sin(seconds * 6 + index))
    val s = radius ?: (size.minDimension * (if (golden) 0.026f else 0.02f))
    val wing = if (golden) Color(0xFFFFC629) else listOf(Color(0xFFFFFFFF), Color(0xFFFFE9A8), Color(0xFFD8E6FF), Color(0xFFFFD3DF))[index % 4]
    val edge = if (golden) Color(0xFFB97800) else Color(0xFF6F7C99)
    rotate(18f * sin(t * 2), center) {
        scale(flap, 1f, center) {
            for (side in listOf(-1f, 1f)) {
                val upper = center + Offset(side * s * 0.62f, -s * 0.35f)
                val lower = center + Offset(side * s * 0.48f, s * 0.42f)
                for ((at, r) in listOf(lower to s * 0.44f, upper to s * 0.62f)) {
                    drawCircle(wing, r, at)
                    drawCircle(edge.copy(alpha = 0.55f), r, at, style = Stroke(s * 0.1f))
                }
            }
        }
        drawLine(edge, center - Offset(0f, s * 0.6f), center + Offset(0f, s * 0.7f), s * 0.2f, StrokeCap.Round)
    }
}

private val PETALS = listOf(Color(0xFFFF9FB2), Color(0xFFFFFFFF), Color(0xFFFFD36B), Color(0xFFFF8364), Color(0xFFC9B6FF))

private fun DrawScope.drawBurst(progress: Float, from: Offset, seed: Int) {
    val random = Random(seed)
    val reach = size.minDimension * 0.55f
    repeat(28) {
        val angle = random.nextFloat() * 2 * PI.toFloat()
        val speed = 0.35f + 0.65f * random.nextFloat()
        val out = 1f - (1f - progress) * (1f - progress) * (1f - progress)
        val at = from + Offset(cos(angle) * reach * speed * out, sin(angle) * reach * speed * out * 0.8f + size.height * 0.35f * progress * progress)
        val w = size.minDimension * 0.022f
        rotate(random.nextFloat() * 360 + 300 * progress, at) {
            drawOval(PETALS[it % PETALS.size].copy(alpha = ((1f - progress) * 1.6f).coerceAtMost(1f)), at - Offset(w / 2, w * 0.3f), Size(w, w * 0.6f))
        }
    }
}
