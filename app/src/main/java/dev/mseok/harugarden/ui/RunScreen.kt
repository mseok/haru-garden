package dev.mseok.harugarden.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.Page
import dev.mseok.harugarden.R
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.data.clock
import dev.mseok.harugarden.system.Voice
import dev.mseok.harugarden.workout.Beat
import dev.mseok.harugarden.workout.GET_READY
import dev.mseok.harugarden.workout.Move
import dev.mseok.harugarden.workout.Phase
import dev.mseok.harugarden.workout.REST_SECONDS
import dev.mseok.harugarden.workout.Rating
import dev.mseok.harugarden.workout.RepUnit
import dev.mseok.harugarden.workout.Step
import dev.mseok.harugarden.workout.WorkoutRun
import dev.mseok.harugarden.workout.poseAt
import dev.mseok.harugarden.workout.ready
import dev.mseok.harugarden.workout.seconds
import dev.mseok.harugarden.workout.steps
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The big number and the big button, as shares of the height, so that they fit a small phone and a phone on its side. [k] shrinks words on narrow phones. */
private class Sizes(val number: Dp, val button: Dp, val k: Float)

/** Everything the screens below can ask for. Kept apart from the model so that they can be drawn in a test. */
class RunActions(val enough: () -> Unit = {}, val symptom: () -> Unit = {}, val louder: () -> Unit = {})

/** The colour of the whole screen is the one thing that can be read from any distance. */
private enum class Mood { CALM, READY, REST }
private class MoodColors(val ground: Color, val ink: Color, val disc: Color)

private val KEEP_AWAKE = 5 * 60_000L

@Composable
fun RunScreen(model: AppModel, run: WorkoutRun, voice: Voice) {
    val view = LocalView.current
    val context = LocalContext.current
    val waiting = run.paused || run.asking
    LaunchedEffect(waiting) { view.keepScreenOn = true; if (waiting) { delay(KEEP_AWAKE); view.keepScreenOn = false } }
    DisposableEffect(view) { onDispose { view.keepScreenOn = false } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if ((context as? Activity)?.isChangingConfigurations != true) run.leave(clock.millis())
        voice.hush(); voice.quiet = false // The clock stands still in the background and would not do it.
        model.keep(run)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { run.comeBack(clock.millis()) }
    LaunchedEffect(run.index, run.asking) { model.keep(run) }
    BackHandler { if (run.asking) run.closeQuestions() else if (run.paused) { run.leave(clock.millis()); model.keep(run); model.close() } else run.paused = true }
    var notice by remember { mutableStateOf<String?>(null) }
    val early = (run.step as? Step.Hold)?.warmup == true
    LaunchedEffect(early) {
        while (early) {
            notice = if (voice.muted) "소리가 꺼져 있어요. 켜면 화면을 안 봐도 돼요." else null
            delay(1_000)
        }
        notice = null
    }
    RunContent(
        run,
        RunActions(
            enough = {
                val all = run.save(clock.millis())
                if (run.hasWork) { run.stop(false); model.say("여기까지로 기록했어요", "되돌리기") { model.run = run.again(all); if (Page.Workout !in model.pages) model.open(Page.Workout) } } else model.run = null
            },
            symptom = { model.feelsWrong(run) },
            louder = voice::louder,
        ),
        notice,
    )
}

@Composable
fun RunContent(run: WorkoutRun, actions: RunActions, notice: String? = null) {
    val c = gardenColors
    val step = run.step
    val mood = clocked(run, step) {
        when {
            run.paused || run.asking || step is Step.Hold -> Mood.CALM
            step is Step.Rest -> if (step.seconds - run.elapsed <= GET_READY) Mood.READY else Mood.REST
            step is Step.Work -> when (run.moment(step).phase) { Phase.READY, Phase.TURN -> Mood.READY; Phase.GOING -> Mood.CALM; Phase.OVER -> Mood.REST }
            else -> Mood.REST
        }
    }
    val look = when (mood) {
        Mood.CALM -> MoodColors(c.page, c.ink, c.leafSoft)
        Mood.READY -> MoodColors(c.petalSoft, c.onPetalSoft, lerp(c.petalSoft, c.page, 0.45f))
        Mood.REST -> MoodColors(c.leafSoft, c.onLeafSoft, lerp(c.leafSoft, c.page, 0.45f))
    }
    val ground = animateColorAsState(look.ground, tween(350), label = "ground")
    CompositionLocalProvider(LocalContentColor provides look.ink) {
        BoxWithConstraints(Modifier.fillMaxSize().drawBehind { drawRect(ground.value) }.safeDrawingPadding()) {
            val wide = maxWidth > maxHeight
            val k = (minOf(maxWidth, maxHeight) / 400.dp).coerceAtMost(1f)
            val size = if (wide) Sizes(maxHeight * 0.30f, maxHeight * 0.21f, k) else Sizes((maxHeight * 0.22f).coerceAtMost(200.dp), (maxHeight * 0.155f).coerceAtMost(132.dp), k)
            when {
                run.asking -> LateQuestions(run, wide, size, look, actions.symptom)
                run.paused -> Paused(run, wide, size, look, actions)
                else -> Column {
                    TopBar(run) { if (wide && notice != null) SoundNotice(notice, actions.louder, Modifier.weight(1.4f)) }
                    if (!wide && notice != null) SoundNotice(notice, actions.louder, Modifier.padding(horizontal = 16.dp).fillMaxWidth())
                    when (step) {
                        is Step.Work -> SetPane(run, step, wide, size, look)
                        is Step.Hold -> HoldPane(run, step, wide, size, look)
                        is Step.Rest -> RestPane(run, step, wide, size, look)
                        is Step.Rate -> RatePane(run, step, wide, size, look)
                    }
                }
            }
        }
    }
}

/** Sizes on this screen are for the distance, so they do not follow the font size of the phone. */
@Composable private fun far(size: Dp) = with(LocalDensity.current) { size.toSp() }

@Composable
private fun Far(text: String, size: Dp, modifier: Modifier = Modifier, color: Color = LocalContentColor.current, weight: FontWeight = FontWeight.Bold, align: TextAlign = TextAlign.Center) =
    Text(text, modifier, color, style = MaterialTheme.typography.titleLarge.copy(fontSize = far(size), lineHeight = far(size * 1.22f), fontWeight = weight, letterSpacing = far(size * -0.02f), textAlign = align).tabular)

/** What is second to look at, in the colour of the ground it stands on. */
private val faint @Composable get() = LocalContentColor.current.copy(alpha = 0.78f)

/** The one thing to read from two metres. [side] stands next to it because the wrong leg is easily used. */
@Composable
private fun Number(value: Int, unit: String, size: Dp, side: String? = null) = Row(verticalAlignment = Alignment.Bottom) {
    Text("$value", Modifier.alignByBaseline(), style = MaterialTheme.typography.displayLarge.copy(fontSize = far(size), lineHeight = far(size * 0.94f), letterSpacing = far(size * -0.04f)))
    Column(Modifier.padding(start = 8.dp).alignBy(LastBaseline)) {
        if (side != null) Far(side, size * 0.2f, align = TextAlign.Start)
        Far(unit, size * 0.2f, color = faint, align = TextAlign.Start)
    }
}

@Composable
private fun BigButton(text: String, height: Dp, modifier: Modifier = Modifier, size: Dp = 30.dp, container: Color = gardenColors.leaf, content: Color = gardenColors.onLeaf, onClick: () -> Unit) =
    Button(onClick, modifier.fillMaxWidth().height(height), shape = RoundedCornerShape(minOf(height / 2, 36.dp)), colors = ButtonDefaults.buttonColors(container, content), contentPadding = PaddingValues(8.dp)) { Far(text, size) }

@Composable
private fun TopBar(run: WorkoutRun, more: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton({ run.paused = true }, Modifier.size(56.dp)) { Icon(painterResource(R.drawable.ic_pause), "멈춤", Modifier.size(34.dp)) }
    Progress(run, Modifier.weight(1f).padding(horizontal = 8.dp))
    more()
    val minutes = clocked(run) { (run.secondsLeft() / 60).roundToInt().coerceAtLeast(1) }
    Far("${minutes}분 남음", 15.dp, Modifier.padding(start = 6.dp), faint)
}

/** One mark for every set in the order they are done. The warm-up and the end are one mark each that fills step by step. */
@Composable
private fun Progress(run: WorkoutRun, modifier: Modifier) {
    val c = gardenColors
    val track = LocalContentColor.current.copy(alpha = 0.14f)
    val at = run.index
    val groups = remember(run, at) {
        val steps = run.steps.withIndex()
        fun holds(warmup: Boolean): List<Piece> {
            val own = steps.filter { (it.value as? Step.Hold)?.warmup == warmup }.map { it.index }
            // A light session has no sets, so there each movement gets its own mark.
            return if (run.plan.blocks.isEmpty()) own.map { Piece(1f, if (it < at) 1f else 0f, it == at) }
            else if (own.isEmpty()) emptyList() else listOf(Piece(2f, own.count { it < at } / own.size.toFloat(), at in own))
        }
        val sets = steps.filter { it.value is Step.Work }.groupBy { (it.value as Step.Work).block / 2 }.values.map { pair -> pair.map { Piece(1f, if (it.index < at && run.wrote(it.value as Step.Work)) 1f else 0f, it.index == at) } }
        (listOf(holds(true)) + sets + listOf(holds(false))).filter { it.isNotEmpty() }
    }
    val all = run.steps.count { it is Step.Work }
    val said = if (all == 0) "진행" else "전체 ${all}세트 중 ${run.steps.take(at).count { it is Step.Work }}세트 끝"
    Canvas(modifier.height(10.dp).semantics { contentDescription = said }) {
        val near = 3.dp.toPx(); val far = 9.dp.toPx()
        val free = size.width - groups.sumOf { (it.size - 1) * near.toDouble() }.toFloat() - (groups.size - 1) * far
        val unit = free / groups.sumOf { g -> g.sumOf { it.weight.toDouble() } }.toFloat()
        val round = CornerRadius(size.height / 2)
        var x = 0f
        groups.forEach { group ->
            group.forEach { mark ->
                val w = unit * mark.weight
                drawRoundRect(if (mark.now) c.petal.copy(alpha = if (mark.weight > 1f) 0.35f else 1f) else track, Offset(x, 0f), Size(w, size.height), round)
                if (mark.done > 0f) drawRoundRect(if (mark.now) c.petal else c.leaf, Offset(x, 0f), Size(maxOf(w * mark.done, size.height), size.height), round)
                x += w + near
            }
            x += far - near
        }
    }
}
private class Piece(val weight: Float, val done: Float, val now: Boolean)

@Composable
private fun SoundNotice(text: String, onLouder: () -> Unit, modifier: Modifier) = Row(
    modifier.background(gardenColors.sunk, CircleShape).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(text, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
    TextButton(onLouder, Modifier.heightIn(min = 48.dp)) { Text("켜기") }
}

/** Picture on top and text below, or side by side. */
@Composable
private fun ColumnScope.Split(wide: Boolean, picture: @Composable (Modifier) -> Unit, text: @Composable ColumnScope.() -> Unit) {
    if (wide) Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
        picture(Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.SpaceBetween, Alignment.CenterHorizontally, text)
    } else Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        picture(Modifier.weight(1f).fillMaxWidth())
        text()
    }
}

/** These are drawn working with the left side, the other one-sided movements with the right. */
private val DRAWN_LEFT = setOf(Move.DEAD_BUG, Move.BIRD_DOG, Move.SHOULDER_TAP)
private fun mirrored(move: Move, right: Boolean) = move.unit == RepUnit.PER_SIDE && right == (move in DRAWN_LEFT)

/** The figure with its breath. The whole area is the pause button, because nobody aims well while doing push-ups. */
@Composable
private fun Stage(run: WorkoutRun, move: Move, look: MoodColors, modifier: Modifier, right: Boolean = false, beat: () -> Beat) {
    val still = rememberStill()
    Figure(
        move, modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "멈춤") { run.paused = true }.padding(horizontal = 16.dp, vertical = 6.dp),
        look.ground, if (still) Color.Transparent else look.disc, mirrored(move, right), beat,
    )
}

@Composable
private fun ColumnScope.SetPane(run: WorkoutRun, step: Step.Work, wide: Boolean, size: Sizes, look: MoodColors) {
    val block = run.plan.blocks[step.block]
    val move = block.move
    val sides = move.unit == RepUnit.PER_SIDE
    val phase = clocked(run, step) { run.moment(step).phase }
    val right = clocked(run, step) { run.moment(step).secondSide }
    val number = clocked(run, step) { run.moment(step).let { if (it.phase == Phase.READY || it.phase == Phase.TURN) ceil(it.left).toInt() else it.rep } }
    val cue = clocked(run, step) { poseAt(move, run.moment(step).seconds).cue }
    val counting = phase == Phase.GOING || phase == Phase.OVER
    Split(wide, { m -> Stage(run, move, look, m, right) { poseAt(move, run.moment(step).seconds) } }) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (block.sets > 1) Far("${step.set} / ${block.sets}세트", 17.dp * size.k, color = faint)
            Far(move.label, 28.dp * size.k, Modifier.padding(horizontal = 12.dp))
        }
        Number(number, if (counting) "/ ${block.target}${if (move.unit == RepUnit.BREATH) "호흡" else "회"}" else "초", size.number, if (!sides) null else if (right) "오른쪽" else "왼쪽")
        // One height for every text, so that nothing jumps when the counting starts.
        Box(Modifier.height(48.dp * size.k), Alignment.Center) {
            when (phase) {
                Phase.READY -> Far(move.ready(right).removeSuffix("."), 26.dp * size.k)
                Phase.TURN -> Far("오른쪽으로 바꿔요", 34.dp * size.k)
                Phase.GOING -> Far(cue, 34.dp * size.k, color = if ("내쉬" in cue) gardenColors.leaf else gardenColors.inkSoft)
                Phase.OVER -> Far("끝! 이제 쉬어요", 34.dp * size.k)
            }
        }
        val rest = if (phase == Phase.OVER) clocked(run, step) { ceil(run.moment(step).left).toInt() } else 0
        val early = phase == Phase.GOING
        BigButton(
            when (phase) { Phase.READY, Phase.TURN -> "지금 시작"; Phase.GOING -> if (sides && !right) "왼쪽 끝" else "여기까지"; Phase.OVER -> "쉬기 $rest" },
            size.button, Modifier.padding(12.dp), container = if (early) gardenColors.leafSoft else gardenColors.leaf, content = if (early) gardenColors.onLeafSoft else gardenColors.onLeaf,
        ) { run.press { when (phase) { Phase.READY, Phase.TURN -> run.startNow(); Phase.GOING -> if (sides && !right) run.turnNow() else run.endHere(); Phase.OVER -> run.endHere() } } }
    }
}

@Composable
private fun ColumnScope.HoldPane(run: WorkoutRun, step: Step.Hold, wide: Boolean, size: Sizes, look: MoodColors) {
    val move = step.timed.move
    val own = run.steps.filter { it is Step.Hold && it.warmup == step.warmup }
    val left = clocked(run, step) { ceil(step.timed.seconds - run.elapsed).toInt().coerceAtLeast(0) }
    Split(wide, { m -> Stage(run, move, look, m) { poseAt(move, run.elapsed) } }) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Far("${if (step.warmup) "몸풀기" else "마무리"} ${own.indexOf(step) + 1} / ${own.size}", 17.dp * size.k, color = faint)
            Far(move.label, 28.dp * size.k, Modifier.padding(horizontal = 12.dp))
        }
        Number(left, "초", size.number)
        Box(Modifier.height(58.dp * size.k).padding(horizontal = 20.dp), Alignment.Center) { Far(move.cue, 20.dp * size.k, color = faint, weight = FontWeight.SemiBold) }
        BigButton("넘어가기", size.button * 0.75f, Modifier.padding(12.dp), container = gardenColors.sunk, content = gardenColors.ink) { run.press(run::startNow) }
    }
}

/** What comes next, how many, how long to rest, and the last count to put right. The next figure already moves: this is the time to learn it. */
@Composable
private fun ColumnScope.RestPane(run: WorkoutRun, step: Step.Rest, wide: Boolean, size: Sizes, look: MoodColors) {
    val next = run.ahead().firstOrNull { it is Step.Work || it is Step.Hold }
    val work = next as? Step.Work
    val block = work?.let { run.plan.blocks[it.block] }
    val move = block?.move ?: (next as? Step.Hold)?.timed?.move ?: Move.DEEP_BREATH
    val left = clocked(run, step) { ceil(step.seconds - run.elapsed).toInt().coerceAtLeast(0) }
    val number: @Composable () -> Unit = { Number(left, "초 쉬기", size.number * 0.8f) }
    Split(wide, { m ->
        Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
            Stage(run, move, look, Modifier.weight(1f).fillMaxWidth()) { poseAt(move, run.elapsed.coerceAtLeast(0f)) }
            if (wide) number()
        }
    }) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Far("다음은 ${move.label}", 28.dp * size.k, Modifier.padding(horizontal = 12.dp))
            Far(listOfNotNull(block?.let { amount(it.target, it.move.unit) }, work?.takeIf { block!!.sets > 1 }?.let { "${it.set} / ${block!!.sets}세트" }).joinToString(" · "), 19.dp * size.k, color = faint)
            if (block != null) Far(move.ready.removeSuffix("."), 19.dp * size.k, color = faint)
        }
        if (!wide) number()
        Counted(run, step.after, size)
        Row(Modifier.padding(12.dp), Arrangement.spacedBy(10.dp)) {
            BigButton("30초 더", size.button * 0.8f, Modifier.weight(1f), 26.dp * size.k, gardenColors.row, gardenColors.ink) { run.press(run::moreRest) }
            BigButton("바로 시작", size.button * 0.8f, Modifier.weight(1.4f), 26.dp * size.k) { run.press(run::startNow) }
        }
    }
}

/** What was written down for the last set, with buttons a tired hand can hit. */
@Composable
private fun Counted(run: WorkoutRun, work: Step.Work, size: Sizes) = Column(Modifier.padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    val move = run.plan.blocks[work.block].move
    if (run.wrote(work)) Row(verticalAlignment = Alignment.CenterVertically) {
        Plate(R.drawable.ic_remove, "한 번 빼기") { run.adjust(work, -1) }
        Far(
            (if (move.unit == RepUnit.PER_SIDE) "한쪽 " else "") + "${run.repsOf(work)}${if (move.unit == RepUnit.BREATH) "호흡" else "회"} 했어요", 23.dp * size.k,
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
        )
        Plate(R.drawable.ic_add, "한 번 더하기") { run.adjust(work, 1) }
    } else Far("${josa(move.label, "은", "는")} 뺐어요", 21.dp * size.k)
    if (run.canGoBack) TextButton(run::goBack, Modifier.padding(top = 4.dp).height(52.dp), colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)) {
        Icon(painterResource(R.drawable.ic_undo), null, Modifier.size(24.dp)); Spacer(Modifier.width(8.dp)); Far("잘못 눌렀어요, 이어서 할게요", 17.dp)
    }
}

@Composable
private fun Plate(icon: Int, label: String, onClick: () -> Unit) = Box(
    Modifier.size(84.dp, 64.dp).clip(RoundedCornerShape(24.dp)).background(gardenColors.row).clickable(role = Role.Button, onClick = onClick), Alignment.Center,
) { Icon(painterResource(icon), label, Modifier.size(34.dp), gardenColors.ink) }

@Composable
private fun ColumnScope.RatePane(run: WorkoutRun, step: Step.Rate, wide: Boolean, size: Sizes, look: MoodColors) {
    val block = run.plan.blocks[step.block]
    val resting = run.ahead().firstOrNull() is Step.Rest
    val left = clocked(run, step) { ceil((if (resting) REST_SECONDS.toFloat() else run.answerTime(step)) - run.elapsed).toInt().coerceAtLeast(0) }
    Split(wide, { m ->
        Column(m, Arrangement.Center, Alignment.CenterHorizontally) {
            Stage(run, block.move, look, Modifier.weight(1f).fillMaxWidth()) { Beat(0.85f, "") }
            if (resting) Number(left, "초 쉬기", size.number * 0.6f)
        }
    }) {
        Far("${block.move.label}, 어땠어요?", 26.dp * size.k, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp))
        Counted(run, Step.Work(step.block, block.sets), size)
        RatingButtons(size, size.button * 0.8f) { run.press { run.rate(it) } }
    }
}

@Composable
private fun RatingButtons(size: Sizes, height: Dp, onPick: (Rating) -> Unit) = Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
    val alarm = MaterialTheme.colorScheme
    Rating.entries.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { BigButton(it.label, height, Modifier.weight(1f), 25.dp * size.k, if (it == Rating.PAIN) alarm.errorContainer else gardenColors.row, if (it == Rating.PAIN) alarm.onErrorContainer else gardenColors.ink) { onPick(it) } }
        }
    }
}

/** Everything is done. What went by without an answer is asked once more, and nothing here is in a hurry. */
@Composable
private fun LateQuestions(run: WorkoutRun, wide: Boolean, size: Sizes, look: MoodColors, onSymptom: () -> Unit) = Column(Modifier.fillMaxSize()) {
    val at = run.unanswered.firstOrNull() ?: return@Column
    val block = run.plan.blocks[at]
    val many = run.unanswered.size
    Split(wide, { m ->
        Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
            Far("다 했어요!", 34.dp * size.k, Modifier.padding(top = 16.dp).semantics { heading() })
            Far(if (many > 1) "어땠는지만 고르면 끝나요. ${things(many)} 남았어요." else "이것만 고르면 끝나요.", 18.dp * size.k, Modifier.padding(horizontal = 12.dp), faint, FontWeight.SemiBold)
            Figure(block.move, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), look.ground, look.disc) { Beat(0.85f, "") }
        }
    }) {
        Far("${block.move.label}, 어땠어요?", 26.dp * size.k, Modifier.padding(start = 12.dp, end = 12.dp, top = if (wide) 16.dp else 0.dp, bottom = 10.dp))
        Counted(run, Step.Work(at, block.sets), size)
        RatingButtons(size, size.button * 0.8f) { run.press { run.rateLate(at, it) } }
        Row(Modifier.padding(bottom = 8.dp)) {
            TextButton({ run.press { run.notDone(at) } }, Modifier.height(52.dp)) { Far("이 동작은 안 했어요", 17.dp * size.k) }
            TextButton({ run.press(onSymptom) }, Modifier.height(52.dp), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Far("몸에 이상이 있어요", 17.dp * size.k) }
        }
    }
}

/** A clear place to stand still: go on with one big tap anywhere on top, or leave. The symptom row never scrolls away. */
@Composable
private fun Paused(run: WorkoutRun, wide: Boolean, size: Sizes, look: MoodColors, actions: RunActions) {
    val alarm = MaterialTheme.colorScheme
    val work = run.step as? Step.Work
    val from = work?.let { w -> run.moment(w).let { run.plan.blocks[w.block].move.label + (if (it.secondSide) ", 오른쪽" else "") + if (it.rep > 1) ", ${it.rep}번째부터" else ", 처음부터" } } ?: "하던 데서 이어져요"
    val move = work?.let { run.plan.blocks[it.block].move } ?: (run.step as? Step.Hold)?.timed?.move ?: (run.ahead().firstOrNull { it is Step.Work } as? Step.Work)?.let { run.plan.blocks[it.block].move }
    val goOn: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.clickable(remember { MutableInteractionSource() }, null, onClick = run::resume).padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Far(if (run.idle) "아직 하고 있나요?" else "잠깐 멈췄어요", 32.dp * size.k, Modifier.padding(top = 16.dp).semantics { heading() })
            Far(from, 19.dp * size.k, Modifier.padding(top = 2.dp), faint, FontWeight.SemiBold)
            Box(Modifier.weight(1f).fillMaxWidth()) { if (move != null) Figure(move, Modifier.fillMaxSize().padding(vertical = 10.dp), look.ground, look.disc, mirrored(move, work?.let { run.moment(it).secondSide } == true)) { Beat(0f, "") } }
            BigButton("이어하기", maxOf(size.button, 96.dp), size = 32.dp * size.k, onClick = run::resume)
        }
    }
    val leave: @Composable () -> Unit = {
        val rows = if (work == null) 1 else 2
        Group {
            if (work != null) ListRow("이 동작이 아파요, 뺄게요", index = 0, count = rows, minHeight = 72.dp, onClick = { run.paused = false; run.dropMove() })
            ListRow("오늘은 여기까지", index = rows - 1, count = rows, minHeight = 72.dp, support = if (run.hasWork) "여기까지 한 것도 기록돼요. 오늘 꽃도 자라요." else "지금 그만두면 기록은 남지 않아요.", onClick = actions.enough)
        }
    }
    val symptom: @Composable () -> Unit = {
        ListRow(
            "몸에 이상이 있어요", Modifier.padding(top = 12.dp, bottom = 12.dp), minHeight = 88.dp, container = alarm.errorContainer, content = alarm.onErrorContainer, supportColor = alarm.onErrorContainer, onClick = actions.symptom,
            support = "가슴 통증이나 압박, 심한 숨참, 어지러움, 심한 두근거림이 있으면 바로 멈추세요. 이럴 때 멈춰도 오늘은 한 날로 남아요.",
        )
    }
    if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
        goOn(Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.weight(1f)) { Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 16.dp)) { leave() }; symptom() }
    } else Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        BoxWithConstraints(Modifier.weight(1f)) {
            // The button takes what the rows leave. With very large text it keeps its smallest size and the rows scroll.
            val room = maxHeight
            Column(Modifier.verticalScroll(rememberScrollState()).heightIn(min = room).height(IntrinsicSize.Min)) { goOn(Modifier.weight(1f)); leave() }
        }
        symptom()
    }
}
