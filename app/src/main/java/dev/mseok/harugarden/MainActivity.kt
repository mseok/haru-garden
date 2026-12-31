package dev.mseok.harugarden

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawn
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mseok.harugarden.R
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.system.Anki
import dev.mseok.harugarden.system.Reminders
import dev.mseok.harugarden.ui.DaySheet
import dev.mseok.harugarden.ui.DoseSheet
import dev.mseok.harugarden.ui.Fade
import dev.mseok.harugarden.ui.FlowerSheet
import dev.mseok.harugarden.ui.GardenScreen
import dev.mseok.harugarden.ui.GardenTheme
import dev.mseok.harugarden.ui.HabitDetail
import dev.mseok.harugarden.ui.HabitEditor
import dev.mseok.harugarden.ui.HabitsScreen
import dev.mseok.harugarden.ui.HistoryScreen
import dev.mseok.harugarden.ui.LadderScreen
import dev.mseok.harugarden.ui.LocalFooterRoom
import dev.mseok.harugarden.ui.LocalToasts
import dev.mseok.harugarden.ui.Onboarding
import dev.mseok.harugarden.ui.PILL_ROOM
import dev.mseok.harugarden.ui.Pages
import dev.mseok.harugarden.ui.PastGardenScreen
import dev.mseok.harugarden.ui.SettingsScreen
import dev.mseok.harugarden.ui.SkyEdge
import dev.mseok.harugarden.ui.TabPill
import dev.mseok.harugarden.ui.Tabs
import dev.mseok.harugarden.ui.Toasts
import dev.mseok.harugarden.ui.TodayScreen
import dev.mseok.harugarden.ui.WorkoutScreen
import dev.mseok.harugarden.ui.date
import dev.mseok.harugarden.ui.gardenColors
import dev.mseok.harugarden.ui.skyTop
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) take(intent)
        var ready = false
        val latest = SystemClock.uptimeMillis() + 1_000 // Whatever goes wrong while loading, the start screen must not stay.
        setContent {
            val today by model.today.collectAsStateWithLifecycle()
            GardenTheme(date(today).monthValue) { Root(model) { ready = true } }
        }
        // The start screen stays until the garden is loaded, so that nothing empty is ever shown.
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val draw = ready || SystemClock.uptimeMillis() > latest
                if (draw) content.viewTreeObserver.removeOnPreDrawListener(this)
                return draw
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
    }

    private fun take(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return // An old tap, repeated by the list of recent apps.
        val habit = intent.getLongExtra(Reminders.HABIT, 0)
        if (habit == 0L) return
        model.goHome()
        model.wanted.value = Wanted(habit, intent.getLongExtra(Reminders.DAY, 0).takeIf { it != 0L }, intent.getBooleanExtra(Reminders.TAKE, false))
    }
}

enum class Tab(val label: String, val icon: Int, val iconOn: Int) {
    TODAY("오늘", R.drawable.tab_today, R.drawable.tab_today_on),
    GARDEN("정원", R.drawable.tab_garden, R.drawable.tab_garden_on),
    HISTORY("기록", R.drawable.tab_history, R.drawable.tab_history_on),
}

/** Screens that cover the tabs. */
sealed interface Page {
    data object Settings : Page
    data object Habits : Page
    data object Workout : Page
    data object Ladders : Page
    data class Edit(val habit: Long?) : Page
    data class Detail(val habit: Long) : Page
    data class PastGarden(val season: Int) : Page
}

@Composable
fun Root(model: AppModel, onReady: () -> Unit = {}) {
    val garden = model.garden.collectAsStateWithLifecycle().value ?: return Box(Modifier.fillMaxSize().background(gardenColors.page))
    SideEffect(onReady)
    ReportDrawn()
    val today by model.today.collectAsStateWithLifecycle()
    val dark = isSystemInDarkTheme()
    val snackbar = remember { SnackbarHostState() }
    val accessible = LocalAccessibilityManager.current
    LaunchedEffect(Unit) {
        model.toasts.collectLatest { toast ->
            if (toast == null) return@collectLatest
            // It lies over the tabs, so it may not stay for long, except for those who need more time.
            val stays = accessible?.calculateRecommendedTimeoutMillis(TOAST_MILLIS, containsText = true, containsControls = toast.action != null) ?: TOAST_MILLIS
            if (withTimeoutOrNull(stays) { snackbar.showSnackbar(toast.text, toast.action, duration = SnackbarDuration.Indefinite) } == SnackbarResult.ActionPerformed) toast.onAction()
        }
    }
    CompositionLocalProvider(LocalContentColor provides gardenColors.ink, LocalToasts provides snackbar) {
        BoxWithConstraints(Modifier.fillMaxSize().background(gardenColors.page)) {
            if (garden.start == null) {
                Onboarding(model, today, dark)
                Toasts(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp + with(LocalDensity.current) { LocalFooterRoom.current.height.toDp() }))
                return@BoxWithConstraints
            }
            Wants(model, garden, today)
            BackHandler(model.pages.isEmpty() && model.tab != Tab.TODAY) { model.tab = Tab.TODAY }
            val wide = maxWidth >= WIDE
            Pages(model.pages, model::close) { page ->
                when (page) {
                    null -> Home(model, garden, today, dark, wide)
                    Page.Settings -> SettingsScreen(model, garden, today, model::close)
                    Page.Habits -> HabitsScreen(model, garden, today, model::close)
                    Page.Workout -> WorkoutScreen(model, garden, today, { model.open(Page.Ladders) }, model::close)
                    Page.Ladders -> LadderScreen(model, garden, model::close)
                    is Page.Edit -> HabitEditor(model, garden.habits.find { it.id == page.habit }, today, model::close)
                    is Page.Detail -> garden.habits.find { it.id == page.habit }
                        ?.let { HabitDetail(model, garden, it, today, { model.open(Page.Edit(it.id)) }, model::close) }
                        ?: LaunchedEffect(page) { model.close() }
                    is Page.PastGarden -> PastGardenScreen(model, garden, page.season, today, dark, model::close)
                }
            }
            when (val look = model.look) {
                is Look.Day -> DaySheet(model, garden, look.day, today, dark, { model.look = Look.Day(it) }) { model.look = null }
                is Look.Flower -> FlowerSheet(garden, look.species, today, dark, { model.look = Look.Day(it) }, { model.look = Look.Flower(it) }, look.variant) { model.look = null }
                null -> Unit
            }
            model.question?.let { DoseSheet(model, garden, it, today) { model.question = null } }
            val clear = 12.dp + with(LocalDensity.current) { (LocalFooterRoom.current.height - WindowInsets.navigationBars.getBottom(this)).coerceAtLeast(0).toDp() }
            val beside = wide && model.pages.isEmpty()
            Toasts(snackbar, Modifier.align(if (beside) Alignment.BottomEnd else Alignment.BottomCenter).then(if (beside) Modifier.fillMaxWidth(0.5f) else Modifier.widthIn(max = 640.dp)).navigationBarsPadding().padding(bottom = clear))
        }
    }
}

private const val TOAST_MILLIS = 6_000L

/** From here on the garden stands beside the list and not above it. */
val WIDE = 640.dp

@Composable
private fun Home(model: AppModel, garden: Garden, today: Long, dark: Boolean, wide: Boolean) = Box(Modifier.fillMaxSize()) {
    val room = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + PILL_ROOM)
    Tabs(model.tab) { tab ->
        // A navigation bar or camera hole can sit at the side when the phone is turned.
        Box(Modifier.fillMaxSize().background(gardenColors.page).then(if (tab == Tab.TODAY) Modifier else Modifier.skyTop()).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            when (tab) {
                Tab.TODAY -> TodayScreen(model, garden, today, dark, wide, room)
                Tab.GARDEN -> GardenScreen(model, garden, today, dark, room)
                Tab.HISTORY -> HistoryScreen(model, garden, today, dark, room)
            }
            if (tab != Tab.TODAY) SkyEdge(0.dp, WindowInsets.statusBars.asPaddingValues().calculateTopPadding())
        }
    }
    if (wide && model.tab != Tab.TODAY) Fade(Modifier.align(Alignment.BottomCenter), 120.dp) // These two reach across the whole width.
    Box(Modifier.align(if (wide) Alignment.BottomEnd else Alignment.BottomCenter).fillMaxWidth(if (wide) 0.5f else 1f), contentAlignment = Alignment.BottomCenter) {
        if (!wide || model.tab == Tab.TODAY) Fade(height = 120.dp)
        TabPill(model.tab, Modifier.navigationBarsPadding().padding(bottom = 12.dp)) { model.tab = it }
    }
}

/** Does what a notification or the widget was tapped for. */
@Composable
private fun Wants(model: AppModel, garden: Garden, today: Long) {
    val wanted by model.wanted.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(wanted, garden.habits.size) {
        val wish = wanted ?: return@LaunchedEffect
        val habit = garden.habits.find { it.id == wish.habit } ?: return@LaunchedEffect
        model.wanted.value = null
        when {
            wish.take && habit.kind == Kind.MEDICATION && (wish.day == null || wish.day == today) -> model.take(habit)
            wish.day != null && wish.day != today -> model.look = Look.Day(wish.day)
            habit.kind == Kind.WORKOUT -> if (Page.Workout !in model.pages) model.open(Page.Workout)
            habit.kind == Kind.ANKI -> Anki.open(context)
            garden.entry(habit.id, today) != null -> model.look = Look.Day(today)
        }
    }
}
