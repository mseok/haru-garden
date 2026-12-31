package dev.mseok.harugarden.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.journey
import dev.mseok.harugarden.data.seasonOf
import dev.mseok.harugarden.flora.Flora
import dev.mseok.harugarden.flora.drawPlant
import dev.mseok.harugarden.workout.Change
import dev.mseok.harugarden.workout.Offer
import dev.mseok.harugarden.workout.Rating
import dev.mseok.harugarden.workout.RepUnit
import dev.mseok.harugarden.workout.SetLog
import dev.mseok.harugarden.workout.Summary
import dev.mseok.harugarden.workout.WorkoutRun
import dev.mseok.harugarden.workout.accept

/** What was really done, open to correction, and what could change next time. */
@Composable
fun SummaryScreen(model: AppModel, garden: Garden, run: WorkoutRun, summary: Summary, onClose: () -> Unit) {
    val session = summary.session
    val earlier = remember(garden.sessions) { garden.sessions.filter { it.at != session.at } }
    val opened = garden.bloomByDay[session.day]?.takeIf { it.open }
    var fixing by remember { mutableStateOf<Int?>(null) }
    SubScreen("수고했어요,\n${session.minutes}분 움직였어요", onClose, footer = { MainButton("정원으로", onClick = onClose) }) {
        Text(
            (if (earlier.isEmpty()) "첫 운동이에요!" else "${earlier.size + 1}번째 운동이에요.") + if (opened == null) "" else " ${josa(Flora.species[opened.species].name, "을", "를")} 만났어요.",
            Modifier.padding(start = 6.dp, bottom = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, gardenColors.inkSoft, style = MaterialTheme.typography.bodyLarge,
        )
        if (garden.habits.any { it.kind == Kind.WORKOUT && it.activeOn(session.day) }) TodaysPlant(garden, session.day)
        val done = run.plan.blocks.indices.mapNotNull { i -> run.log(i)?.let { log -> Done(i, log, earlier.asReversed().firstNotNullOfOrNull { s -> s.sets.find { it.move == log.move } }) } }
        if (done.isNotEmpty()) {
            Group {
                done.forEachIndexed { i, (block, log, before) ->
                    val gain = done[i].gain
                    ListRow(
                        log.move.label, index = i, count = done.size, minHeight = 76.dp, support = listOfNotNull(log.counts(), log.rating?.label).joinToString(" · "), onClick = { fixing = block }, clickLabel = "고치기",
                        leading = { RowFigure(log.move) },
                        trailing = {
                            if (gain > 0) Tag("+$gain", Modifier.padding(end = 10.dp).semantics { contentDescription = "지난번보다 $gain 회 더" })
                            else if (before == null) Tag("처음", Modifier.padding(end = 10.dp))
                        },
                    )
                }
            }
            Hint((if (done.any { it.gain > 0 }) "+는 지난번보다 늘어난 횟수예요. " else "") + "실제와 다르면 줄을 눌러 고쳐요.", Modifier.padding(top = 10.dp))
        }
        if (summary.offers.isNotEmpty()) {
            SectionLabel("다음 운동부터")
            Group { summary.offers.forEachIndexed { i, change -> OfferRow(run, change, i, summary.offers.size) } }
        }
        Hint(
            listOfNotNull(
                "아픈 걸 참으면서 하지 마세요. 하다가 아프면 그림을 눌러 멈추고 '이 동작이 아파요'를 고르면 돼요. 며칠 지나도 아프면 진료를 받아보세요.".takeIf { session.sets.any { it.rating == Rating.PAIN } },
                "천천히 일어나고 물을 마셔요. 혈압은 적어도 30분 뒤에 재야 정확해요.",
            ).joinToString("\n\n"),
            Modifier.padding(top = 20.dp),
        )
        val alarm = MaterialTheme.colorScheme
        ListRow("몸에 이상이 있어요", Modifier.padding(top = 14.dp), support = "가슴 통증, 심한 숨참, 어지러움, 심한 두근거림", container = alarm.errorContainer, content = alarm.onErrorContainer, supportColor = alarm.onErrorContainer, onClick = { model.feelsWrong(run) })
    }
    fixing?.let { block -> CorrectionSheet(model, run, block) { fixing = null } }
}

/** One movement of the plan that was done, and the same movement the last time. Only equal numbers of sets are compared. */
private data class Done(val block: Int, val log: SetLog, val before: SetLog?) {
    val gain get() = before?.takeIf { it.reps.size == log.reps.size }?.let { log.reps.sum() - it.reps.sum() } ?: 0
}

@Composable
private fun OfferRow(run: WorkoutRun, change: Change, index: Int, count: Int) {
    val ladder = change.state.ladder
    val next = accept(change.state, change.offer)
    val move = ladder.rungs[next.level].move
    val start = josa(amount(next.target, move.unit), "으로", "로")
    val up = change.offer == Offer.UP
    val answer = run.answers[ladder]
    ListRow(
        if (up) "${josa(move.label, "으로", "로")} 올라가 볼까요?" else "${josa(move.label, "으로", "로")} 바꿔볼까요?", index = index, count = count, minHeight = 76.dp, leading = { RowFigure(move) },
        support = when (answer) {
            null -> if (up) "이어서 두 번 쉬웠어요. $start 시작해요." else "조금 더 쉬운 동작이에요. $start 시작해요."
            true -> "좋아요. 다음부터 $start 시작해요."
            false -> "그대로 이어갈게요."
        },
        below = {
            Row(Modifier.align(Alignment.End).padding(end = 10.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                if (answer == null) {
                    TextButton({ run.answers[ladder] = false }, Modifier.heightIn(min = 48.dp)) { Text("지금 그대로") }
                    SmallButton("좋아요", Modifier.heightIn(min = 48.dp)) { run.answers[ladder] = true }
                } else TextButton({ run.answers.remove(ladder) }, Modifier.heightIn(min = 48.dp)) { Text("되돌리기") }
            }
        },
    )
}

/** Today's plant under its own piece of sky. It grows, and opens if the workout was the last thing left to do. */
@Composable
private fun TodaysPlant(garden: Garden, day: Long) {
    val dark = gardenColors.dark
    val plot = remember(garden, day, dark) {
        if (garden.bloomByDay[day] == null) null // The workout is still being saved.
        else garden.journey(day).let { sceneOf(garden, it, seasonOf(day, it.start), day, dark) }.plots.find { it.day == day }
    }
    val look = remember(day, dark) { seasonLook(date(day).monthValue, dark) }
    val growth = animateFloatAsState(plot?.growth ?: 0f, spring(0.8f, 200f), label = "growth")
    val opening = animateFloatAsState(if (plot?.open == true) 1f else 0f, tween(900, 500), label = "opening")
    val name = plot?.let { Flora.species[it.species].name }
    val height = if (LocalConfiguration.current.screenHeightDp < 480) 132.dp else 200.dp
    Canvas(
        Modifier.padding(bottom = 14.dp).fillMaxWidth().height(height).clip(RoundedCornerShape(24.dp))
            .semantics { contentDescription = if (name == null) "정원" else if (plot.open) "오늘 만난 꽃, $name" else "오늘 자라는 식물" },
    ) {
        drawBackdrop(look, 1f, clouds = false)
        drawOval(look.hills[3], Offset(-size.width * 0.25f, size.height * 0.78f), Size(size.width * 1.5f, size.height * 0.8f))
        if (plot != null) drawPlant(plot.species, plot.variant, plantSeed(day), Offset(size.width / 2, size.height * 0.92f), size.height * 0.76f, growth.value, opening.value, 0f, plot.rich)
    }
}

/** The counts and the answer of one movement. Every change is saved at once and can be tapped back. */
@Composable
private fun CorrectionSheet(model: AppModel, run: WorkoutRun, block: Int, onDismiss: () -> Unit) = Sheet(onDismiss) { close ->
    val log = run.log(block) ?: return@Sheet
    SheetTitle(log.move.label, support = "계획은 ${amount(log.target, log.move.unit)}였어요")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        log.reps.forEachIndexed { i, n ->
            fun set(to: Int) = run.correct(block, log.reps.toMutableList().also { it[i] = to }, log.rating)
            Stepper("$n${if (log.move.unit == RepUnit.BREATH) "호흡" else "회"}", "${i + 1}세트", { set(n - 1) }.takeIf { n > 0 }, { set(n + 1) }.takeIf { n < 99 })
        }
    }
    SectionLabel("어땠어요?")
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Rating.entries.chunked(2).forEachIndexed { row, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                pair.forEachIndexed { column, rating ->
                    val on = log.rating == rating
                    val corners = List(4) { if (it == row * 2 + column) 22.dp else 6.dp }
                    Box(
                        Modifier.weight(1f).heightIn(min = 60.dp).clip(RoundedCornerShape(corners[0], corners[1], corners[3], corners[2])).background(if (on) gardenColors.leafSoft else gardenColors.row)
                            .selectable(on, role = Role.RadioButton) { run.correct(block, log.reps, rating) }.padding(8.dp),
                        Alignment.Center,
                    ) { Text(rating.label, color = if (on) gardenColors.onLeafSoft else gardenColors.ink, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center) }
                }
            }
        }
    }
    TextButton({
        run.correct(block, emptyList(), log.rating)
        model.say("${josa(log.move.label, "을", "를")} 뺐어요", "되돌리기") { run.correct(block, log.reps, log.rating) }
        close()
    }, Modifier.padding(top = 8.dp)) { Text("이 동작은 안 했어요") }
}

/** Stopped because something was wrong. Nothing here is about the workout. */
@Composable
fun SymptomScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val alarm = MaterialTheme.colorScheme
    SubScreen(
        null, onClose,
        footer = {
            MainButton("119에 전화하기", Modifier.heightIn(min = 88.dp), container = alarm.error, content = alarm.onError) { context.dial119() }
            TextButton(onClose, Modifier.padding(top = 4.dp).heightIn(min = 52.dp)) { Text("정원으로") }
        },
    ) {
        Text("잘 멈췄어요. 앉거나 누워서 쉬세요.", Modifier.padding(start = 6.dp, top = 8.dp, bottom = 14.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        Text("가슴 통증, 숨참, 어지러움이 가라앉지 않거나 심하면 바로 119에 전화하세요.", Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.titleLarge)
        Text("가라앉더라도 다시 운동하기 전에 의사에게 이야기해 주세요.", Modifier.padding(start = 6.dp, end = 6.dp, top = 14.dp), gardenColors.inkSoft, style = MaterialTheme.typography.bodyLarge)
    }
}
