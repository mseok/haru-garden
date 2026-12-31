package dev.mseok.harugarden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.data.clock
import dev.mseok.harugarden.workout.Move
import dev.mseok.harugarden.workout.SessionType
import dev.mseok.harugarden.workout.Timed
import dev.mseok.harugarden.workout.WorkoutRun
import dev.mseok.harugarden.workout.buildPlan
import dev.mseok.harugarden.workout.gear
import dev.mseok.harugarden.workout.minutes
import dev.mseok.harugarden.workout.seconds

/** Today's workout on one page: how long, what to fetch, what comes, and above the button when not to do it. */
@Composable
fun PlanScreen(model: AppModel, garden: Garden, today: Long, onLadders: () -> Unit, onClose: () -> Unit) {
    val last = garden.strengthDays.maxOrNull()
    val doctorOk = garden.flag(Prefs.DOCTOR_OK, false)
    val resting = last == today || last == today - 1
    val onlyLight = !doctorOk || resting
    var chosen by rememberSaveable { mutableStateOf(SessionType.FULL) }
    val type = if (onlyLight) SessionType.LIGHT else chosen
    val states = remember(garden) { garden.ladders.associateBy { it.ladder } }
    val plans = remember(garden, today) {
        val strength = garden.sessions.count { it.type != SessionType.LIGHT }
        SessionType.entries.associateWith { buildPlan(it, states, strength, last?.let { day -> today - day }, garden.flag(Prefs.HAS_BAR, false)) }
    }
    val plan = plans.getValue(type)
    val gear = remember(plan) { plan.gear() }
    var looking by remember { mutableStateOf<Pair<Move, String>?>(null) }
    SubScreen(
        if (type == SessionType.LIGHT) "오늘은 ${plan.minutes()}분, 가볍게" else "오늘은 ${plan.minutes()}분, ${things(plan.blocks.size)}", onClose,
        actions = { if (garden.ladders.isNotEmpty()) TextButton(onLadders) { Text("내 사다리") } },
        footer = {
            Text(
                "혈압이 180/110을 넘거나 몸이 이상하면 오늘은 쉬어요.\n" + if (type == SessionType.LIGHT) "어지럽거나 가슴이 불편할 때도 쉬어요." else "높은 쪽 혈압이 160을 넘으면 '가볍게'만 해요.",
                Modifier.padding(start = 6.dp, end = 6.dp, bottom = 10.dp), style = MaterialTheme.typography.bodySmall.copy(lineBreak = LineBreak.Heading), textAlign = TextAlign.Center,
            )
            MainButton("몸 괜찮아요, 시작") { model.run = WorkoutRun(plan, states, today, clock.millis()) }
        },
    ) {
        if (!onlyLight) Choices(SessionType.entries.map { it to "${it.label} ${plans.getValue(it).minutes()}분" }, type, Modifier.padding(bottom = 12.dp)) { chosen = it }
        when {
            !doctorOk -> Notice("근력 운동은 의사 확인 뒤에 열려요. 혈압약을 먹는 동안의 근력 운동은 먼저 의사와 상의하는 게 안전해요. 다음 진료 때 물어보고, 그 전에는 '가볍게'로 몸을 풀어요.") {
                TextButton({
                    model.setPref(Prefs.DOCTOR_OK, "true")
                    model.say("근력 운동을 열었어요", "되돌리기") { model.setPref(Prefs.DOCTOR_OK, "false") }
                }) { Text("의사가 괜찮다고 했어요") }
            }
            last == today -> Notice("오늘 근력 운동은 끝났어요. 더 움직이고 싶으면 가볍게 풀어요.")
            resting -> Notice("어제 근력 운동을 했어요. 근육은 쉬는 날 자라요. 원하면 가볍게만 움직여요.")
            plan.eased -> Notice("오랜만이네요. 오늘은 조금 덜어낸 계획이에요.")
        }
        if (gear.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 12.dp).semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("준비물", color = gardenColors.inkSoft, style = MaterialTheme.typography.titleSmall)
            Text(gear.joinToString(", "), style = MaterialTheme.typography.titleSmall)
        }
        Group {
            if (plan.blocks.isEmpty()) (plan.warmup + plan.cooldown).let { all ->
                all.forEachIndexed { i, it -> MoveRow(it.move, span(it.seconds), i, all.size) { looking = it.move to span(it.seconds) } }
            } else {
                val count = plan.blocks.size + 2
                HoldsRow("몸풀기", plan.warmup, 0, count)
                plan.blocks.forEachIndexed { i, block ->
                    val how = "${amount(block.target, block.move.unit)} × ${block.sets}세트"
                    MoveRow(block.move, listOfNotNull(how, garden.lastTime(block.move)?.let { "지난번 ${it.second.counts()}".replace(' ', '\u00A0') }).joinToString(" · "), i + 1, count) { looking = block.move to how }
                }
                HoldsRow("마무리", plan.cooldown, count - 1, count)
            }
        }
        if (plan.blocks.isNotEmpty()) Text(
            "힘쓸 때 숨을 참지 말고, 두 개쯤 더 할 수 있을 때 세트를 끝내요. 어지럽거나 가슴이 불편하면 쉬는 게 맞아요.",
            Modifier.padding(top = 12.dp).fillMaxWidth().background(gardenColors.sunk, RoundedCornerShape(22.dp)).padding(16.dp), style = MaterialTheme.typography.bodySmall,
        )
    }
    looking?.let { (move, how) -> MoveSheet(move, garden, how, { looking = null }) }
}

/** "1분 30초" */
private fun span(seconds: Int): String = listOfNotNull("${seconds / 60}분".takeIf { seconds >= 60 }, "${seconds % 60}초".takeIf { seconds % 60 > 0 }).joinToString(" ")

@Composable
private fun Notice(text: String, action: (@Composable () -> Unit)? = null) = Column(Modifier.padding(bottom = 12.dp).fillMaxWidth().background(gardenColors.sunk, RoundedCornerShape(22.dp)).padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = if (action == null) 14.dp else 4.dp)) {
    Text(text, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
    if (action != null) Box(Modifier.align(Alignment.End)) { action() }
}

@Composable
private fun MoveRow(move: Move, how: String, index: Int, count: Int, onClick: () -> Unit) =
    ListRow(move.label, index = index, count = count, support = how, minHeight = 80.dp, onClick = onClick, clickLabel = "동작 자세히 보기", leading = { RowFigure(move) }, trailing = { Next() })

/** The warm-up or the end, closed to one line because it is the same every time. A tap opens the names. */
@Composable
private fun HoldsRow(title: String, holds: List<Timed>, index: Int, count: Int) {
    var open by rememberSaveable { mutableStateOf(false) }
    ListRow(
        "$title ${things(holds.size)}", Modifier.semantics { stateDescription = if (open) "펼침" else "접힘" }, index, count, minHeight = 56.dp, content = gardenColors.inkSoft,
        onClick = { open = !open }, clickLabel = if (open) "접기" else "이름 보기",
        trailing = { Text(span(holds.sumOf { it.seconds }), Modifier.padding(end = 10.dp), style = MaterialTheme.typography.bodySmall) },
        below = if (!open) null else {
            {
                holds.forEach { hold ->
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                        Text(hold.move.label, Modifier.weight(1f), gardenColors.ink, style = MaterialTheme.typography.bodyMedium)
                        Text(span(hold.seconds), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        },
    )
}
