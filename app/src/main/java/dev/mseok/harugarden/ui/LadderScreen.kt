package dev.mseok.harugarden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.R
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.LadderState
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.workout.LadderId

/** All movement families from easy to hard, with the current step marked. Any step can be chosen by hand. */
@Composable
fun LadderScreen(model: AppModel, garden: Garden, onClose: () -> Unit) {
    var chosen by remember { mutableStateOf<Pair<LadderId, Int>?>(null) }
    val hasBar = garden.flag(Prefs.HAS_BAR, false)
    val ladders = remember(garden) { garden.ladders.sortedBy { it.ladder }.filter { hasBar || it.ladder != LadderId.BAR } }
    val room = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp
    // Thirty pictures: only the ones in view are painted.
    Column(Modifier.fillMaxSize().skyTop().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) { IconAction(R.drawable.ic_back, "뒤로", onClick = onClose) }
        val list = rememberLazyListState()
        Box {
            LazyColumn(Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp).fillMaxSize(), list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = room), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                item {
                    Text("내 사다리", Modifier.padding(start = 6.dp, top = 8.dp, bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                    Hint("쉬웠다고 답하면 먼저 횟수가 늘어요. 횟수를 다 채우고도 두 번 이어서 쉬우면 다음 동작을 권해요. 칸을 눌러 직접 바꿔도 돼요.")
                }
                ladders.forEach { state ->
                    val rungs = state.ladder.rungs
                    item(state.ladder.name) { SectionLabel(state.ladder.label) }
                    items(rungs.size, { "${state.ladder.name}$it" }) { i ->
                        val here = i == state.level
                        val move = rungs[i].move
                        val ground = if (here) gardenColors.leafSoft else gardenColors.row
                        ListRow(
                            move.label, index = i, count = rungs.size, minHeight = 72.dp, container = ground, content = if (here) gardenColors.onLeafSoft else gardenColors.ink, supportColor = if (here) gardenColors.onLeafSoft else gardenColors.inkSoft,
                            support = if (here) "지금 ${amount(minOf(state.target, rungs[i].top), move.unit)}" else null, onClick = { chosen = state.ladder to i }, clickLabel = if (here) "자세히 보기" else "이 동작으로 바꾸기",
                            leading = { RowFigure(move, ground) },
                            trailing = { if (i < state.level) Icon(painterResource(R.drawable.ic_check), "지나온 동작", Modifier.padding(end = 10.dp).size(22.dp), gardenColors.leaf) },
                        )
                    }
                }
                item {
                    SectionLabel("준비")
                    ToggleRow("의사가 근력 운동을 괜찮다고 했어요", garden.flag(Prefs.DOCTOR_OK, false), 0, 2, "끄면 '가볍게'만 열려요") { model.setPref(Prefs.DOCTOR_OK, "$it") }
                    Spacer(Modifier.height(2.dp))
                    ToggleRow("매달릴 철봉이 있어요", hasBar, 1, 2, support = "켜면 철봉 동작이 이틀에 한 번 들어가요") { has ->
                        model.act {
                            setPref(Prefs.HAS_BAR, "$has")
                            if (has && garden.ladders.none { it.ladder == LadderId.BAR }) put(LadderState(LadderId.BAR, 0, LadderId.BAR.rungs[0].start))
                        }
                    }
                }
            }
            SkyEdge(WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp) { list.canScrollBackward }
        }
    }
    chosen?.let { (id, level) ->
        val state = garden.ladders.find { it.ladder == id } ?: return@let
        val rung = id.rungs[level]
        val here = level == state.level
        MoveSheet(rung.move, garden, if (here) "지금 하는 동작이에요" else if (level > state.level) "지금보다 어려운 동작이에요" else "지금보다 쉬운 동작이에요", { chosen = null }) { close ->
            if (here) {
                val target = minOf(state.target, rung.top)
                fun aim(at: Int): (() -> Unit)? = if (at in 1..rung.top) ({ model.act { put(state.copy(target = at)) } }) else null
                Stepper(amount(target, rung.move.unit), "다음 운동에서", aim(target - 1), aim(target + 1))
            } else {
                Hint("다음 운동부터 ${josa(amount(rung.start, rung.move.unit), "으로", "로")} 시작해요.", Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp))
                MainButton("이 동작으로 바꾸기") {
                    model.act { put(LadderState(id, level, rung.start)) }
                    model.say("${josa(rung.move.label, "으로", "로")} 바꿨어요", "되돌리기") { model.act { put(state) } }
                    close()
                }
            }
        }
    }
}

/** A number with a large button on each side. A side without an action is at its end. */
@Composable
fun Stepper(value: String, label: String, onLess: (() -> Unit)?, onMore: (() -> Unit)?, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().background(gardenColors.row, RoundedCornerShape(22.dp)).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
) {
    Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(label, color = gardenColors.inkSoft, style = MaterialTheme.typography.bodySmall)
        Text(value, style = MaterialTheme.typography.headlineSmall)
    }
    val sunk = Modifier.size(56.dp).background(gardenColors.sunk, CircleShape)
    IconAction(R.drawable.ic_remove, "$label 하나 빼기", sunk, enabled = onLess != null) { onLess?.invoke() }
    IconAction(R.drawable.ic_add, "$label 하나 더하기", sunk, enabled = onMore != null) { onMore?.invoke() }
}
