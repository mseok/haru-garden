package dev.mseok.harugarden.ui

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.Page
import dev.mseok.harugarden.R
import dev.mseok.harugarden.data.Entry
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.data.Snapshot
import dev.mseok.harugarden.data.clock
import dev.mseok.harugarden.data.journey
import dev.mseok.harugarden.data.mondayOf
import dev.mseok.harugarden.data.unannouncedRest
import dev.mseok.harugarden.system.Chime
import dev.mseok.harugarden.system.GardenWidgetReceiver
import dev.mseok.harugarden.system.Reminders
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class Panel { REST, DAY_START, BACKUP, ABOUT }

/** One line per setting with its value. Anything that needs explaining opens a sheet. */
@Composable
fun SettingsScreen(model: AppModel, garden: Garden, today: Long, onClose: () -> Unit) {
    val context = LocalContext.current
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var restoring by remember { mutableStateOf<Pair<String, Snapshot>?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(model::export) }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) model.readBackup(uri) { text, content -> restoring = text to content } }
    SubScreen("설정", onClose) {
        SettingRow("습관과 알림 시간", "${garden.habits.count { it.archived == null }}개") { model.open(Page.Habits) }

        SectionLabel("알림")
        ReminderRows(model, garden)

        SectionLabel("하루")
        Group {
            val rest = garden.pauses.find { it.last >= today }
            SettingRow("쉬어가기", if (rest == null) "안 쉬는 중" else if (today in rest) "${shortDate(rest.last)}까지" else "${shortDate(rest.first)}부터", 0, 2) { panel = Panel.REST }
            SettingRow("하루가 바뀌는 시간", hourText(garden.dayStartsAt), 1, 2) { panel = Panel.DAY_START }
        }

        SectionLabel("재미")
        Group {
            ToggleRow("이어온 날수 보여주기", garden.flag(Prefs.SHOW_CHAIN), 0, 3) { model.setPref(Prefs.SHOW_CHAIN, "$it") }
            ToggleRow("체크할 때 소리", garden.flag(Prefs.SOUND), 1, 3) {
                model.setPref(Prefs.SOUND, "$it")
                if (it) model.viewModelScope.launch(Dispatchers.Default) { Chime.check(1) } // The answer to "what does it sound like?"
            }
            ToggleRow("운동 음성 안내", garden.flag(Prefs.VOICE), 2, 3, "횟수와 숨, 다음 동작을 말해줘요. 끄면 신호음만 나요") { model.setPref(Prefs.VOICE, "$it") }
        }

        SectionLabel("백업")
        Group {
            val folder = garden.prefs[Prefs.BACKUP_FOLDER]
            val last = garden.prefs[Prefs.BACKUP_DAY]?.toLongOrNull()
            val late = folder != null && (last == null || today - last > 8)
            SettingRow("매주 저절로 저장", if (folder == null) "꺼짐" else "켜짐", 0, 3, support = if (late) "폴더에 저장하지 못하고 있어요. 다시 골라 주세요." else last?.takeIf { folder != null }?.let { "마지막 저장 ${shortDate(it)}" }) { panel = Panel.BACKUP }
            SettingRow("지금 파일로 저장", null, 1, 3, support = garden.prefs[Prefs.SAVED_DAY]?.toLongOrNull()?.let { "마지막 저장 ${shortDate(it)}" }) { save.launch("harugarden-${LocalDate.now(clock)}.json") }
            SettingRow("백업 불러오기", null, 2, 3) { load.launch(BACKUP_TYPES) }
        }
        Hint("기록은 이 휴대폰에만 있어요. 파일을 드라이브에 두면 휴대폰을 잃어버려도 남아요.", Modifier.padding(top = 8.dp))

        SectionLabel("앱")
        val widgets = remember { AppWidgetManager.getInstance(context) }
        val widget = remember { ComponentName(context, GardenWidgetReceiver::class.java) }
        val pin = remember { widgets.isRequestPinAppWidgetSupported }
        Group {
            if (pin) SettingRow("홈 화면에 위젯 놓기", if (widgets.getAppWidgetIds(widget).isEmpty()) null else "놓여 있어요", 0, 2) { widgets.requestPinAppWidget(widget, null, null) }
            SettingRow("앱 정보", version(context), if (pin) 1 else 0, if (pin) 2 else 1) { panel = Panel.ABOUT }
        }
    }
    val done = { panel = null }
    when (panel) {
        Panel.REST -> RestSheet(model, garden, today, done)
        Panel.DAY_START -> DayStartSheet(model, garden, done)
        Panel.BACKUP -> BackupSheet(model, garden, done)
        Panel.ABOUT -> AboutSheet(done)
        null -> Unit
    }
    restoring?.let { (text, backup) ->
        val days = backup.entries.map { it.day }
        fun contents(entries: List<Entry>, flowers: Int) = if (entries.isEmpty()) "아직 기록이 없어요" else "${shortDate(entries.maxOf { it.day })}까지 ${entries.distinctBy { it.day }.size}일 기록, 꽃 ${flowers}송이"
        AlertDialog(
            onDismissRequest = { restoring = null },
            title = { Text("백업으로 바꿀까요?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("지금 휴대폰에 있는 기록은 모두 지워지고 백업 파일의 내용으로 바뀌어요.")
                    Column { Text("지금 휴대폰", style = MaterialTheme.typography.titleSmall); Text(contents(garden.entries, garden.found().size)) }
                    Column { Text("백업 파일", style = MaterialTheme.typography.titleSmall); Text(contents(backup.entries, backup.blooms.count { it.open })) }
                }
            },
            confirmButton = { TextButton({ model.restore(text); restoring = null }) { Text("바꾸기", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ restoring = null }) { Text("닫기") } },
        )
    }
}

/** Some phones call a file they do not know plain text or bytes. */
internal val BACKUP_TYPES = arrayOf("application/json", "application/octet-stream", "text/plain")

private fun version(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
private fun hourText(hour: Int) = if (hour == 0) "자정" else "새벽 ${hour}시"

@Composable
private fun SettingRow(title: String, value: String?, index: Int = 0, count: Int = 1, support: String? = null, onClick: () -> Unit) = ListRow(
    title, index = index, count = count, support = support, minHeight = 60.dp, wrap = value != null && title.length + value.length > 11, onClick = onClick,
    trailing = { if (value != null) Text(value, Modifier.padding(end = 4.dp), gardenColors.inkSoft, style = MaterialTheme.typography.bodyMedium); Next() },
)

// ---------------------------------------------------------------- reminders

/** What can keep a reminder from arriving in time, worst first. Only the first one that applies is shown. */
enum class Trouble(val title: String, val support: String, val fix: String) {
    OFF("알림이 꺼져 있어요", "켜야 정한 시간에 알려드릴 수 있어요.", "켜기"),
    QUIET("약 알림이 소리 없이 와요", "소리가 나야 놓치지 않아요.", "바꾸기"),
    LATE("알림이 늦게 올 수 있어요", "정확한 시간에 울리게 허용해 주세요.", "허용"),
    SLEEPS("며칠 안 열면 알림이 끊길 수 있어요", "배터리 제한을 풀면 계속 와요.", "풀기"),
}

private fun Context.trouble(garden: Garden): Trouble? = when {
    !canNotify(garden) -> Trouble.OFF
    garden.habits.any { it.kind == Kind.MEDICATION && it.reminder != null && it.archived == null } && lets("medicine") < NotificationManager.IMPORTANCE_DEFAULT -> Trouble.QUIET
    Build.VERSION.SDK_INT >= 31 && !getSystemService(AlarmManager::class.java).canScheduleExactAlarms() -> Trouble.LATE
    !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) -> Trouble.SLEEPS
    else -> null
}

/** An alarm as it is kept in the settings: when it was due, and when it rang, or 0. */
private fun alarm(text: String?): Pair<Long, Long>? = text?.split('~')?.mapNotNull(String::toLongOrNull)?.takeIf { it.size == 2 && it[0] > 0 }?.let { it[0] to it[1] }

private const val TEST_PATIENCE = 60_000L
private const val TEST_FRESH = 60 * 60_000L

/** What stands in the way of reminders now, and what repairs it. */
@Composable
fun rememberTrouble(garden: Garden): Pair<Trouble?, () -> Unit> {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var looked by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { looked++ }
    val trouble = remember(looked, garden) { context.trouble(garden) }
    val allow = rememberNotificationPermission { granted ->
        looked++
        // After two refusals Android answers for the user without asking. The phone's settings are the only way then.
        if (!granted && activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) != true) context.openNotificationSettings()
    }
    return trouble to {
        when (trouble) {
            Trouble.OFF -> if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) allow() else context.openNotificationSettings()
            Trouble.QUIET -> context.open(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, "medicine"))
            Trouble.LATE -> if (Build.VERSION.SDK_INT >= 31) context.open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, context.itself()))
            Trouble.SLEEPS -> context.open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, context.itself()), Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            null -> {}
        }
    }
}

@Composable
fun TroubleRow(trouble: Trouble, fix: () -> Unit, modifier: Modifier = Modifier, count: Int = 1) = ListRow(
    trouble.title, modifier, index = 0, count = count, support = trouble.support, onClick = fix, clickLabel = trouble.fix, wrap = true, leading = { StateIcon(false) },
    trailing = { Text(trouble.fix, Modifier.padding(end = 12.dp), gardenColors.leaf, style = MaterialTheme.typography.labelLarge) },
)

@Composable
private fun ReminderRows(model: AppModel, garden: Garden) {
    val context = LocalContext.current
    val (trouble, fix) = rememberTrouble(garden)
    var pickEvening by rememberSaveable { mutableStateOf(false) }
    val evening = garden.prefs[Prefs.EVENING]?.toIntOrNull()
    val samsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
    val count = if (samsung) 3 else 2
    Group {
        if (trouble != null) TroubleRow(trouble, fix, count = count) else TestRow(garden, count)
        SettingRow("저녁에 한 번 묻기", evening?.let(::minuteOfDay) ?: "꺼짐", 1, count, "안 적은 게 있을 때만 알려드려요") { pickEvening = true }
        if (samsung) SettingRow("갤럭시 절전 예외", "직접 확인", 2, count, "'절전 예외 앱'에 하루정원을 넣어 주세요") {
            context.open(Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY").setPackage("com.samsung.android.lool").putExtra("activity_type", 2), Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, context.itself()))
        }
    }
    if (pickEvening) TimeDialog(
        LocalTime.ofSecondOfDay((evening ?: (21 * 60)) * 60L), "저녁에 묻는 시간", onPick = { model.setPref(Prefs.EVENING, "${it.hour * 60 + it.minute}"); pickEvening = false; if (trouble == Trouble.OFF) fix() },
        onDismiss = { pickEvening = false }, clearLabel = "끄기", onClear = if (evening == null) null else { { model.setPref(Prefs.EVENING, "off"); pickEvening = false } },
    )
}

/** All is well as far as the phone tells. Ten seconds of waiting show it for certain. */
@Composable
private fun TestRow(garden: Garden, count: Int) {
    val context = LocalContext.current
    val test = alarm(garden.prefs[Prefs.TEST_ALARM])
    var now by remember { mutableLongStateOf(clock.millis()) }
    LaunchedEffect(test) {
        now = clock.millis()
        while (test != null && test.second == 0L && now < test.first + TEST_PATIENCE) { delay(1000 - Math.floorMod(now - test.first, 1000L)); now = clock.millis() }
    }
    val waiting = test != null && test.second == 0L && now < test.first + TEST_PATIENCE
    val lost = test != null && test.second == 0L && !waiting && now - test.first < TEST_FRESH
    val last = alarm(garden.prefs[Prefs.LAST_ALARM])
    val left = if (test == null) 0 else ((test.first - now + 999) / 1000).coerceAtLeast(0)
    ListRow(
        if (lost) "시험 알림이 오지 않았어요" else if (waiting) "곧 울려요" else "알림이 잘 와요", index = 0, count = count, leading = { StateIcon(!lost) }, wrap = !waiting, clickLabel = "울려보기",
        onClick = { if (!waiting) Reminders.test(context, 10) },
        support = when {
            lost -> if (count == 3) "아래 '갤럭시 절전 예외'에 하루정원이 들어 있는지 봐 주세요." else "휴대폰의 절전 설정에서 하루정원을 예외로 해 주세요."
            waiting -> "화면을 꺼도 와요."
            test != null && now - test.second < TEST_FRESH -> "시험 알림이 " + ((test.second - test.first) / 1000).let { if (it < 5) "제시간에 울렸어요." else "${it}초 늦게 울렸어요." }
            last != null -> "마지막 알림 ${shortDate(time2day(last.second))} ${clock(last.second)}" + ((last.second - last.first) / 60_000).let { if (it <= 1) ", 제시간" else ", ${it}분 늦음" }
            else -> "울려보면 확실히 알 수 있어요."
        },
        trailing = if (lost) null else { {
            if (waiting) Text(if (left > 0) "$left" else "", Modifier.padding(end = 16.dp), gardenColors.leaf, style = MaterialTheme.typography.headlineSmall)
            else Text("울려보기", Modifier.padding(end = 12.dp), gardenColors.leaf, style = MaterialTheme.typography.labelLarge)
        } },
        below = if (!lost) null else { {
            FlowRow(Modifier.padding(start = 48.dp, bottom = 6.dp)) {
                TextButton({ context.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, context.itself())) }) { Text("앱 설정 열기") }
                TextButton({ Reminders.test(context, 10) }) { Text("다시 울려보기") }
            }
        } },
    )
}

private fun time2day(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

@Composable
private fun StateIcon(good: Boolean) = Icon(painterResource(if (good) R.drawable.ic_check else R.drawable.ic_warning), null, Modifier.size(28.dp), if (good) gardenColors.leaf else MaterialTheme.colorScheme.error)

/** Both the switch for the whole app and the one for each kind of notification that is in use have to be on. */
fun Context.canNotify(garden: Garden): Boolean = getSystemService(NotificationManager::class.java).areNotificationsEnabled() &&
    garden.habits.none { it.reminder != null && it.archived == null && lets(if (it.kind == Kind.MEDICATION) "medicine" else "habits") == NotificationManager.IMPORTANCE_NONE } &&
    (garden.prefs[Prefs.EVENING]?.toIntOrNull() == null || lets("evening") > NotificationManager.IMPORTANCE_NONE)

private fun Context.lets(channel: String): Int = getSystemService(NotificationManager::class.java).getNotificationChannel(channel)?.importance ?: NotificationManager.IMPORTANCE_DEFAULT

fun Context.openNotificationSettings() = open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

private fun Context.itself() = Uri.parse("package:$packageName")
private fun Context.open(intent: Intent, fallback: Intent? = null) {
    runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { if (fallback != null) runCatching { startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

// ---------------------------------------------------------------- resting

private const val LONGEST_REST = 30

/** Two taps on the calendar, the first and the last day, for a trip that is coming or an illness that is here. */
@Composable
private fun RestSheet(model: AppModel, garden: Garden, today: Long, onDismiss: () -> Unit) = Sheet(onDismiss) { close ->
    val planned = garden.pauses.find { it.last >= today }
    val running = planned != null && planned.first < today
    var from by rememberSaveable { mutableLongStateOf(planned?.first ?: today) }
    var to by rememberSaveable { mutableLongStateOf(planned?.last ?: (today + 6)) }
    var ending by rememberSaveable { mutableStateOf(planned != null) }
    val missed = remember(garden) { unannouncedRest(garden.journey(today)) }
    fun put(pauses: List<LongRange>, text: String) {
        val before = garden.pauses
        model.act { setPauses(pauses.sortedBy { it.first }) }
        model.say(text, "되돌리기") { model.act { setPauses(before) } }
        close()
    }
    val others = if (planned == null) garden.pauses else garden.pauses - listOf(planned).toSet()
    SheetTitle("쉬어가기", support = "빠진 날로 치지 않아요. 약 알림은 그대로 와요.")
    if (missed != null && planned == null) ListRow(
        "${spanText(missed)} 쉬었나요?", Modifier.padding(bottom = 12.dp), support = "쉬는 날로 적어둘게요.", wrap = true, onClick = { put(garden.pauses + listOf(missed), "${spanText(missed)} 쉰 날로 적었어요") },
        trailing = { Text("쉬었어요", Modifier.padding(end = 12.dp), gardenColors.leaf, style = MaterialTheme.typography.labelLarge) },
    )
    Choices(listOf(false to "${shortDate(from)}부터", true to "${shortDate(to)}까지"), ending) { ending = it || running }
    RestCalendar(today, from, to, if (ending) maxOf(from, today)..<from + LONGEST_REST else today..Long.MAX_VALUE, Modifier.padding(top = 8.dp)) { day ->
        if (ending) to = day else { to = (day + (to - from)); from = day; ending = true }
    }
    val days = to - from + 1
    if (planned != from..to) MainButton(if (planned == null) "${days}일 쉬어가기" else "${days}일로 바꾸기", Modifier.padding(top = 12.dp)) {
        put(others + listOf(from..to), if (from <= today) "${shortDate(to)}까지 쉬어가요" else "${shortDate(from)}부터 쉬어가요")
    }
    if (planned != null) SmallButton(
        if (today in planned) "오늘부터 다시 시작" else "쉬어가기 취소", Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp), gardenColors.leafSoft, gardenColors.onLeafSoft,
    ) {
        put(if (running) others + listOf(planned.first..<today) else others, if (today in planned) "오늘부터 다시 시작해요" else "쉬어가기를 취소했어요")
    }
}

/** "1월 3일부터 5일까지", without naming the month twice. */
fun spanText(days: LongRange): String = "${shortDate(days.first)}부터 " + (if (date(days.first).month == date(days.last).month) "${date(days.last).dayOfMonth}일" else shortDate(days.last)) + "까지"

@Composable
private fun RestCalendar(today: Long, from: Long, to: Long, open: LongRange, modifier: Modifier, onPick: (Long) -> Unit) {
    val first = mondayOf(today)
    var weeks by rememberSaveable { mutableIntStateOf(maxOf(5, ((to - first) / 7).toInt() + 2)) }
    val colors = gardenColors
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.clearAndSetSemantics { }) { WEEKDAYS.forEach { Text(it, Modifier.weight(1f).padding(vertical = 4.dp), colors.inkSoft, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall) } }
        repeat(weeks) { week ->
            Row {
                repeat(7) { i ->
                    val day = first + week * 7 + i
                    val end = day == from || day == to
                    val inside = day in from..to
                    Box(
                        Modifier.weight(1f).heightIn(min = 48.dp).drawBehind {
                            val r = 20.dp.toPx()
                            if (inside && from != to) drawRect(colors.leafSoft, Offset(if (day == from) center.x else 0f, center.y - r), Size(if (day == from || day == to) center.x else size.width, 2 * r))
                            if (end) drawCircle(colors.leaf, r)
                        }.then(
                            if (day < today) Modifier.clearAndSetSemantics { }
                            else Modifier.clip(CircleShape).selectable(inside, day in open, Role.Button) { onPick(day) }.semantics { contentDescription = longDate(day) },
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        val color = if (end) colors.onLeaf else if (inside) colors.onLeafSoft else if (day in open) colors.ink else colors.outline
                        if (day >= today || inside) Column(Modifier.clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${date(day).dayOfMonth}", color = color, style = (if (day == today) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium).tabular)
                            if (date(day).dayOfMonth == 1) Text("${date(day).monthValue}월", Modifier.offset(y = (-3).dp), color, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        if (weeks < 26) TextButton({ weeks += 4 }, Modifier.align(Alignment.CenterHorizontally)) { Text("더 뒤의 날짜") }
    }
}

// ---------------------------------------------------------------- the other sheets

@Composable
private fun DayStartSheet(model: AppModel, garden: Garden, onDismiss: () -> Unit) = Sheet(onDismiss) { close ->
    val now = garden.dayStartsAt
    val hours = remember(now) { (listOf(0, 2, 3, 4, 5) + now).distinct().sorted() }
    SheetTitle("하루가 바뀌는 시간", support = "이 시간 전에 한 일은 전날 것으로 쳐요. Anki의 '다음 날 시작'과 같게 맞춰 주세요.")
    Group(Modifier.selectableGroup()) {
        hours.forEachIndexed { i, hour ->
            ListRow(
                hourText(hour), index = i, count = hours.size, minHeight = 60.dp,
                gesture = Modifier.selectable(hour == now, role = Role.RadioButton) {
                    if (hour != now) { model.setPref(Prefs.DAY_STARTS_AT, "$hour"); model.say("이제 ${hourText(hour)}에 하루가 바뀌어요", "되돌리기") { model.setPref(Prefs.DAY_STARTS_AT, "$now") } }
                    close()
                },
                trailing = { if (hour == now) Icon(painterResource(R.drawable.ic_check), null, Modifier.padding(end = 10.dp).size(26.dp), gardenColors.leaf) },
            )
        }
    }
}

@Composable
private fun BackupSheet(model: AppModel, garden: Garden, onDismiss: () -> Unit) = Sheet(onDismiss) { close ->
    val context = LocalContext.current
    val folder = garden.prefs[Prefs.BACKUP_FOLDER]
    val last = garden.prefs[Prefs.BACKUP_DAY]?.toLongOrNull()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) { model.backUpWeekly(it); close() } }
    fun choose() { runCatching { pick.launch(null) }.onFailure { model.say("이 휴대폰에서는 폴더를 고를 수 없어요.") } }
    SheetTitle("매주 저절로 저장", support = "고른 폴더에 한 주에 한 번 저장하고 최근 네 개만 남겨요. 약 기록도 들어 있어요.")
    if (folder == null) MainButton("폴더 고르기", Modifier.padding(top = 4.dp)) { choose() }
    else Group {
        ListRow(folderName(folder), index = 0, count = 3, support = if (last == null) "아직 저장하지 못했어요" else "마지막 저장 ${shortDate(last)}", minHeight = 60.dp)
        ListRow("폴더 바꾸기", index = 1, count = 3, minHeight = 60.dp, onClick = { choose() }, trailing = { Next() })
        ListRow("그만 저장하기", index = 2, count = 3, minHeight = 60.dp, onClick = {
            model.act { clearPref(Prefs.BACKUP_FOLDER) }
            model.say("이제 저절로 저장하지 않아요", "되돌리기") { model.setPref(Prefs.BACKUP_FOLDER, folder) }
            close()
        })
    }
    Hint("이 휴대폰 안의 폴더는 휴대폰을 잃어버리면 함께 사라져요. 가끔 '지금 파일로 저장'으로 드라이브에도 남겨 두세요.", Modifier.padding(top = 12.dp))
}

/** The part of a folder's address that people know it by. */
private fun folderName(folder: String): String = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(folder)) }.getOrNull()?.takeIf { ':' in it }?.substringAfter(':')?.ifEmpty { "내장 저장공간" } ?: "고른 폴더"

@Composable
private fun AboutSheet(onDismiss: () -> Unit) = Sheet(onDismiss) {
    val context = LocalContext.current
    var licence by rememberSaveable { mutableStateOf(false) }
    if (licence) {
        SheetTitle("글꼴 라이선스")
        Hint(remember { context.assets.open("Pretendard-OFL.txt").use { it.readBytes().decodeToString() }.replace(Regex("(?<=[^\\n-])\\n(?=[^\\n-])"), " ") })
        return@Sheet
    }
    SheetTitle("하루정원 ${version(context)}")
    Group {
        ListRow("기록은 이 휴대폰에만 있어요", index = 0, count = 4, support = "계정도 서버도 광고도 없고, 인터넷을 쓰지 않아요.")
        ListRow("의료 조언이 아니에요", index = 1, count = 4, support = "약과 운동은 의사와 약사의 말을 먼저 따라 주세요.")
        ListRow("글꼴", index = 2, count = 4, support = "Pretendard를 줄여 만든 Haru Sans. SIL Open Font License 1.1", onClick = { licence = true }, clickLabel = "라이선스 보기", trailing = { Next() })
        ListRow("작은 그림", index = 3, count = 4, support = "일부는 Google의 Material Symbols. Apache License 2.0")
    }
}
