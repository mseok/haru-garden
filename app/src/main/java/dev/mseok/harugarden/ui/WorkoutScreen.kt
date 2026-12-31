package dev.mseok.harugarden.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.Page
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.system.Voice
import dev.mseok.harugarden.workout.Beat
import dev.mseok.harugarden.workout.Move
import dev.mseok.harugarden.workout.SavedRun
import dev.mseok.harugarden.workout.Step
import dev.mseok.harugarden.workout.WorkoutRun
import dev.mseok.harugarden.workout.startingLadders
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** The workout from the plan to the summary. What comes first depends on what is still to be answered. */
@Composable
fun WorkoutScreen(model: AppModel, garden: Garden, today: Long, onLadders: () -> Unit, onClose: () -> Unit) {
    // The summary is let go only when the page has slid away, so that nothing else shows through on the way out.
    DisposableEffect(Unit) { onDispose { if (Page.Workout !in model.pages && model.run?.summary != null) model.run = null } }
    // A line that was said on the way here would lie over the big button, and what it says is on the screen now.
    val toasts = LocalToasts.current
    LaunchedEffect(model.run != null) { toasts?.currentSnackbarData?.dismiss() }
    val doctor = garden.prefs[Prefs.DOCTOR_OK]
    val left = remember(garden) { garden.interrupted() }
    val run = model.run
    if (run != null) Running(model, garden, run, onClose)
    else when {
        garden.stoppedOn != null -> StoppedScreen(model, garden, onClose)
        doctor == null || doctor == "true" && garden.ladders.isEmpty() -> SetupScreen(model, garden, onClose)
        left != null -> GoOnScreen(model, garden, left, onClose)
        else -> PlanScreen(model, garden, today, onLadders, onClose)
    }
}

/** Clock and voice belong to the whole workout: a sentence that starts with the last set is still heard on the summary. */
@Composable
private fun Running(model: AppModel, garden: Garden, run: WorkoutRun, onClose: () -> Unit) {
    val context = LocalContext.current
    val voice = remember(run) { Voice(context.applicationContext, garden.flag(Prefs.VOICE)) }
    DisposableEffect(voice) { onDispose(voice::close) }
    LaunchedEffect(run, voice) {
        while (true) {
            if (run.paused && !run.idle) voice.hush()
            run.coach.listen()?.let(voice::play)
            voice.quiet = false
            if (run.summary != null) return@LaunchedEffect
            snapshotFlow { run.paused && run.summary == null }.first { !it }
            var before = withFrameNanos { it }
            while (!run.paused && run.summary == null) {
                if (run.asking || run.step is Step.Rate) delay(100) // Nothing moves here, only the seconds change.
                withFrameNanos { run.tick(((it - before) / 1e9f).coerceAtMost(0.5f)); before = it }
                run.coach.listen()?.let(voice::play)
                voice.quiet = run.step is Step.Work && !run.asking
            }
        }
    }
    val summary = run.summary
    when {
        summary == null -> RunScreen(model, run, voice)
        summary.symptom -> SymptomScreen(onClose)
        else -> SummaryScreen(model, garden, run, summary, onClose)
    }
    LaunchedEffect(summary, run.answers.toMap()) { if (summary != null) model.finish(run) }
}

/** The questions before the first workout, one at a time: the answer itself leads to the next one. */
@Composable
private fun SetupScreen(model: AppModel, garden: Garden, onClose: () -> Unit) {
    val asked = garden.prefs[Prefs.DOCTOR_OK] != null
    var at by rememberSaveable { mutableIntStateOf(if (asked) 1 else 0) }
    var pushups by rememberSaveable { mutableStateOf<Int?>(null) }
    var bar by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var pullups by rememberSaveable { mutableStateOf<Int?>(null) }
    fun back() { if (at == 0) onClose() else at -= if (at == 4 && bar == false) 2 else 1 }
    fun finish(squatsEasy: Boolean) {
        val ladders = startingLadders(pushups ?: 0, pullups.takeIf { bar == true }, squatsEasy)
        val hasBar = bar == true
        model.act { begin(ladders, hasBar) }
    }
    BackHandler(at > 0) { back() }
    val total = if (bar == false) 4 else 5
    val shown = if (bar == false && at == 4) 4 else at + 1
    SubScreen(
        when (at) {
            0 -> "혈압약을 먹거나 지병이 있다면, 의사가 운동해도 된다고 했나요?"
            1 -> "푸시업은 한 번에 몇 개 하나요?"
            2 -> "매달릴 수 있는 철봉이 있나요?"
            3 -> "풀업은 몇 개 하나요?"
            else -> "스쿼트 15개를 편하게 하나요?"
        },
        ::back,
        actions = { Text("$shown / $total", Modifier.padding(end = 12.dp).semantics { contentDescription = "질문 $total 개 중 $shown 번째" }, gardenColors.inkSoft, style = MaterialTheme.typography.titleSmall.tabular) },
    ) {
        // What is asked about, and it brings the answers closer to the thumb. A short screen has no room to spare.
        listOf(null, Move.PUSHUP, Move.SCAP_PULL, Move.PULLUP, Move.SQUAT)[at]?.takeIf { LocalConfiguration.current.screenHeightDp >= 720 }?.let { move ->
            Figure(move, Modifier.fillMaxWidth().height(230.dp).padding(bottom = 20.dp), disc = gardenColors.leafSoft) { Beat(0.6f, "") }
        }
        when (at) {
            0 -> {
                Answers(listOf(true to "네, 괜찮대요", false to "아직 안 물어봤어요"), null, { if (it) null else "몸풀기 위주의 '가볍게'부터 열어둘게요" }) { model.setPref(Prefs.DOCTOR_OK, "$it"); if (it) at = 1 }
                Hint("처음 한 번만 물어봐요. 답은 이 휴대폰에만 남아요.", Modifier.padding(top = 14.dp))
            }
            1 -> Answers(listOf(0 to "0개", 1 to "1~4개", 5 to "5~11개", 12 to "12~19개", 20 to "20개 이상"), pushups) { pushups = it; at = 2 }
            2 -> Answers(listOf(true to "있어요", false to "없어요"), bar) { bar = it; at = if (it) 3 else 4 }
            3 -> Answers(listOf(0 to "0개", 1 to "1~2개", 3 to "3개 이상"), pullups) { pullups = it; at = 4 }
            else -> Answers(listOf(true to "네", false to "좀 힘들어요"), null) { finish(it) }
        }
        if (at in 1..4) Hint("정확하지 않아도 괜찮아요. 할 때마다 쉬웠는지 물어보고 맞춰가요.", Modifier.padding(top = 14.dp))
    }
}

@Composable
private fun <T> Answers(options: List<Pair<T, String>>, chosen: T?, support: (T) -> String? = { null }, onPick: (T) -> Unit) = Group {
    options.forEachIndexed { i, (value, label) ->
        ListRow(label, index = i, count = options.size, support = support(value), minHeight = 72.dp, container = if (value == chosen) gardenColors.leafSoft else gardenColors.row, content = if (value == chosen) gardenColors.onLeafSoft else gardenColors.ink, onClick = { onPick(value) })
    }
}

/** After a workout was stopped because of a symptom, until a doctor has heard about it. */
@Composable
private fun StoppedScreen(model: AppModel, garden: Garden, onClose: () -> Unit) {
    val context = LocalContext.current
    SubScreen(
        "지난번에 몸에 이상이 있어서 멈췄어요", onClose,
        footer = {
            val day = garden.stoppedOn
            MainButton("확인받았어요") {
                model.setPref(Prefs.STOPPED_FOR_SYMPTOM, "no")
                model.say("운동을 다시 열었어요", "되돌리기") { model.setPref(Prefs.STOPPED_FOR_SYMPTOM, "$day") }
            }
            TextButton(onClose, Modifier.padding(top = 4.dp)) { Text("아직이에요") }
        },
    ) {
        Text("다시 운동하기 전에 의사에게 그때 증상을 이야기하고 확인받아 주세요. 그동안 다른 습관은 그대로 이어가면 돼요.", Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyLarge)
        ListRow("119에 전화하기", Modifier.padding(top = 20.dp), support = "지금도 가슴이 아프거나 숨차고 어지러우면 바로 전화하세요.", container = MaterialTheme.colorScheme.errorContainer, content = MaterialTheme.colorScheme.onErrorContainer, supportColor = MaterialTheme.colorScheme.onErrorContainer, onClick = { context.dial119() })
    }
}

/** Opens the dialler with the number filled in. It does not call by itself, so it needs no permission. */
fun Context.dial119() { runCatching { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:119"))) } }

/** Android closed the app, or the user did, in the middle of a workout. */
@Composable
private fun GoOnScreen(model: AppModel, garden: Garden, left: SavedRun, onClose: () -> Unit) {
    val run = remember(left) { WorkoutRun.from(left, garden.ladders.associateBy { it.ladder }) }
    val minutes = (run.secondsLeft() / 60).roundToInt().coerceAtLeast(1)
    val work = (listOf(run.step) + run.ahead()).firstNotNullOfOrNull { it as? Step.Work }
    val block = work?.let { left.plan.blocks[it.block] }
    val logs = run.logs()
    SubScreen(
        "하다 만 운동이 있어요", onClose,
        footer = {
            MainButton("이어하기") { model.run = run; run.resume() }
            TextButton({ model.run = run; run.stop(false) }, Modifier.padding(top = 4.dp)) { Text("여기까지로 기록하기") }
        },
    ) {
        if (run.asking) ListRow("끝까지 다 했어요", support = "어땠는지만 고르면 끝나요.")
        else ListRow(
            if (block == null) "마무리부터" else block.move.label + if (block.sets > 1) " ${work.set}세트부터" else "부터", support = "${minutes}분 남았어요",
            leading = { RowFigure(block?.move ?: Move.SLOW_WALK) },
        )
        if (logs.isNotEmpty()) {
            SectionLabel("지금까지 한 것")
            Group { logs.forEachIndexed { i, log -> ListRow(log.move.label, index = i, count = logs.size, support = log.counts(), leading = { RowFigure(log.move) }) } }
        }
        Hint("몸이 이상하면 오늘은 여기까지만 해요.", Modifier.padding(top = 14.dp))
    }
}
