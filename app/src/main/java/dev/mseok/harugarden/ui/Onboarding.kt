package dev.mseok.harugarden.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.WIDE
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.Mark
import dev.mseok.harugarden.flora.Flora
import java.time.LocalTime

private const val NO_TIME = -1

/** The first minute: what to take care of, then when to be reminded. The flower of the day opens in between, which is all there is to explain. */
@Composable
fun Onboarding(model: AppModel, today: Long, dark: Boolean) = GardenTheme(SPRING, dark) {
    var chosen by rememberSaveable { mutableStateOf(arrayListOf(0, 1, 2)) }
    var times by rememberSaveable { mutableStateOf(ArrayList(PRESETS.map { it.reminder ?: NO_TIME })) }
    var planted by rememberSaveable { mutableStateOf(false) }
    val askNotifications = rememberNotificationPermission()
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) model.readBackup(uri) { text, _ -> model.restore(text); askNotifications() } }
    val scroll = rememberScrollState()
    LaunchedEffect(planted) { scroll.animateScrollTo(0) }
    BackHandler(planted) { planted = false }
    val letters = LocalDensity.current.fontScale
    val large = letters > 1.3f
    val scene = remember(dark, planted, large) {
        // A picture of what the garden can become, not of anything the user has done.
        val plots = PICTURE.mapIndexed { i, flower ->
            val name = if (large && i < 14) "" else flower // The far flowers make room for large letters.
            val now = i == PICTURE.lastIndex
            Plot(today + i - PICTURE.lastIndex, if (name.isEmpty()) Mark.REST else Mark.ACTIVE, Flora.species.indexOfFirst { it.name == name }.coerceAtLeast(0), 0, if (now && !planted) 0.8f else 1f, !now || planted, false)
        }
        Scene(plots, 3, today, seasonLook(SPRING, dark), 2, 0, true)
    }
    val picture = @Composable { modifier: Modifier ->
        Box(modifier) {
            GardenScene(scene, Modifier.fillMaxSize(), celebrate = if (planted) 1 else 0, description = "꽃이 가득한 정원")
            Column(Modifier.statusBarsPadding().padding(start = 22.dp, top = 8.dp).fillMaxWidth(0.62f)) { // Never over the sun or the moon.
                val fit = minOf(1f, 1.4f / letters) // A picture does not grow with the letters.
                Text("하루정원", Modifier.semantics { heading() }, scene.look.ink, style = MaterialTheme.typography.displaySmall.copy(fontSize = 34.sp * fit, lineHeight = 42.sp * fit))
                Text("하루를 챙기면 꽃이 한\u00A0송이 펴요", color = scene.look.ink, style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp * fit, lineHeight = 22.sp * fit))
            }
        }
    }
    val questions = @Composable { modifier: Modifier ->
        AnimatedContent(planted, modifier, { fadeIn(tween(210, 90)).togetherWith(fadeOut(tween(90))) }, label = "question") { second ->
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 28.dp)) {
                if (!second) What(chosen) { chosen = it } else When(chosen, times) { times = it }
            }
        }
    }
    val room = LocalFooterRoom.current
    DisposableEffect(room) { onDispose { room.height = 0 } }
    val footer = @Composable {
        Column(Modifier.onSizeChanged { room.height = it.height }.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!planted) {
                MainButton("씨앗 심기", enabled = chosen.isNotEmpty()) { planted = true }
                TextButton({ load.launch(BACKUP_TYPES) }) { Text("백업 불러오기", color = gardenColors.inkSoft) }
            } else {
                val habits = chosen.sorted().map { i -> PRESETS[i].copy(reminder = times[i].takeIf { it != NO_TIME }) }
                val reminds = habits.any { it.reminder != null }
                if (reminds && Build.VERSION.SDK_INT >= 33) Hint(if (large) "이어서 알림을 허용해 주세요." else "이어서 알림을 허용해 주세요. 그래야 제시간에 알려드려요.", Modifier.padding(bottom = 10.dp))
                MainButton("시작하기") { if (reminds) askNotifications(); model.act { begin(habits, System.nanoTime()) } }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
    CompositionLocalProvider(LocalContentColor provides gardenColors.ink) {
        BoxWithConstraints(Modifier.fillMaxSize().background(gardenColors.page)) {
            if (maxWidth >= WIDE) Row {
                picture(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.weight(1f).statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f)) { questions(Modifier.verticalScroll(scroll)); Fade(Modifier.align(Alignment.BottomCenter), 24.dp) }
                    footer()
                }
            } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val height = (this@BoxWithConstraints.maxHeight * 0.42f).coerceIn(220.dp, 360.dp)
                Box(Modifier.weight(1f)) {
                    Box(Modifier.verticalScroll(scroll)) {
                        picture(Modifier.fillMaxWidth().height(height))
                        questions(Modifier.padding(top = height - 40.dp).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(gardenColors.page))
                    }
                    Fade(Modifier.align(Alignment.BottomCenter), 24.dp)
                }
                footer()
            }
        }
    }
}

private const val SPRING = 5
/** Four weeks of flowers that look well together, up to today's on a Saturday. The empty ones were days off. */
private val PICTURE = listOf(
    "나팔꽃", "매화나무", "민들레", "할미꽃", "진달래", "", "금낭화",
    "동백나무", "복수초", "도라지", "작약", "", "꽃무릇", "연꽃",
    "해바라기", "꽃양귀비", "", "붓꽃", "장미", "접시꽃", "참나리",
    "튤립", "라벤더", "구절초", "유채", "수국", "코스모스",
)

@Composable
private fun ColumnScope.What(chosen: ArrayList<Int>, onChange: (ArrayList<Int>) -> Unit) {
    SheetTitle("무엇을 챙길까요?", support = "적게 시작할수록 오래가요.")
    val (medicine, others) = PRESETS.indices.partition { PRESETS[it].kind == Kind.MEDICATION }
    listOf(medicine, others).forEach { group ->
        Group(Modifier.padding(bottom = 12.dp).semantics { isTraversalGroup = true }) {
            group.forEachIndexed { at, i ->
                val habit = PRESETS[i]
                val med = habit.kind == Kind.MEDICATION
                val on = i in chosen
                ListRow(
                    habit.name, index = at, count = group.size, icon = habit.icon, medicine = med,
                    support = when (habit.kind) {
                        Kind.MEDICATION -> "먹은 시간을 남겨요. 꽃과는 따로예요"
                        Kind.ANKI -> "복습하면 저절로 체크돼요"
                        Kind.WORKOUT -> "월·수·금 20분 남짓"
                        else -> daysText(habit.days)
                    },
                    gesture = Modifier.toggleable(on, role = Role.Checkbox) { onChange(ArrayList(if (it) chosen + i else chosen - i)) },
                    trailing = {
                        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                            if (!med) BlossomMark(on) else if (on) MedTick(size = 30.dp) else Box(Modifier.size(28.dp).border(1.75.dp, medColors.med, CircleShape))
                        }
                    },
                )
            }
        }
    }
    Hint("기록은 이 휴대폰에만 남아요. 계정도 서버도 없어요.")
}

@Composable
private fun ColumnScope.When(chosen: ArrayList<Int>, times: ArrayList<Int>, onChange: (ArrayList<Int>) -> Unit) {
    var picking by rememberSaveable { mutableStateOf<Int?>(null) }
    fun set(i: Int, minute: Int) { onChange(ArrayList(times).also { it[i] = minute }); picking = null }
    SheetTitle("언제 알려드릴까요?", support = "정하지 않아도 괜찮아요. 언제든 바꿀 수 있어요.")
    val (medicine, others) = chosen.sorted().partition { PRESETS[it].kind == Kind.MEDICATION }
    listOf(medicine, others).filter { it.isNotEmpty() }.forEach { group ->
        Group(Modifier.padding(bottom = 12.dp)) {
            group.forEachIndexed { at, i ->
                val habit = PRESETS[i]
                val med = habit.kind == Kind.MEDICATION
                val time = times[i].takeIf { it != NO_TIME }
                ListRow(
                    habit.name, index = at, count = group.size, icon = habit.icon, medicine = med,
                    wrap = true, onClick = { picking = i }, clickLabel = "알림 시간 정하기",
                    trailing = {
                        Text(
                            time?.let(::minuteOfDay) ?: "알림 없음", Modifier.padding(end = 12.dp), if (med) medColors.onMedSoft else if (time == null) gardenColors.inkSoft else gardenColors.leaf,
                            style = if (time == null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium.tabular,
                        )
                    },
                )
            }
        }
    }
    picking?.let { i ->
        TimeDialog(
            LocalTime.ofSecondOfDay((times[i].takeIf { it != NO_TIME } ?: (20 * 60)) * 60L), "${PRESETS[i].name} 알림", onPick = { set(i, it.hour * 60 + it.minute) }, onDismiss = { picking = null },
            onClear = if (times[i] == NO_TIME) null else { { set(i, NO_TIME) } },
        )
    }
}
