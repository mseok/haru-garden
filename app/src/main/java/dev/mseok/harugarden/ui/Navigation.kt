package dev.mseok.harugarden.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.mseok.harugarden.Page
import dev.mseok.harugarden.Tab
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** The three tabs, floating over the page so that the lists run on under them. */
@Composable
fun TabPill(selected: Tab, modifier: Modifier = Modifier, onSelect: (Tab) -> Unit) {
    val colors = gardenColors
    Row(
        modifier.shadow(if (colors.dark) 0.dp else 6.dp, CircleShape, ambientColor = colors.ink.copy(alpha = 0.3f), spotColor = colors.ink.copy(alpha = 0.3f))
            .background(colors.row, CircleShape).border(1.dp, colors.line, CircleShape).padding(6.dp).selectableGroup(),
    ) {
        Tab.entries.forEach { tab ->
            val on = tab == selected
            val fill = animateFloatAsState(if (on) 1f else 0f, spring(1f, 1600f), label = "tab")
            val content = if (on) colors.onLeafSoft else colors.inkSoft
            Column(
                Modifier.heightIn(min = 48.dp).widthIn(min = 76.dp).clip(CircleShape).drawBehind { drawRect(colors.leafSoft, alpha = fill.value) }
                    .selectable(on, role = Role.Tab) { onSelect(tab) }.padding(vertical = 4.dp),
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Icon(painterResource(if (on) tab.iconOn else tab.icon), null, Modifier.size(24.dp), content)
                Text(tab.label, color = content, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** What a list has to leave free at its end, so that its last row can be pulled out from under the pill. */
val PILL_ROOM = 100.dp

private const val ENTER = 210
private const val LEAVE = 90

/** Tabs fade through each other; a page slides in a little from the side and leaves the same way. */
private fun AnimatedContentTransitionScope<Page?>.pageChange(from: Int, to: Int, shift: Int): ContentTransform {
    val deeper = to > from
    val move = spring<IntOffset>(0.8f, 380f)
    val side = if (deeper) 1 else -1
    return ContentTransform(
        slideInHorizontally(move) { side * shift } + fadeIn(tween(ENTER)),
        slideOutHorizontally(move) { -side * shift / if (deeper) 3 else 1 } + fadeOut(tween(LEAVE)),
        targetContentZIndex = to.toFloat(), // Also when a page is closed before it has fully come in, it stays above the one below.
    )
}

/**
 * Shows the last of [pages], or [tabs] when there is none. The back gesture is followed by the finger, and every
 * screen comes back scrolled to where it was left.
 */
@Composable
fun Pages(pages: List<Page>, onBack: () -> Unit, content: @Composable (Page?) -> Unit) {
    val saved = rememberSaveableStateHolder()
    val state = remember { SeekableTransitionState(pages.lastOrNull()) }
    val shift = with(LocalDensity.current) { 48.dp.roundToPx() }
    val depth = remember { mutableMapOf<Page?, Int>(null to 0) }
    pages.forEachIndexed { i, page -> depth[page] = i + 1 }
    val top = pages.lastOrNull()
    PredictiveBackHandler(pages.isNotEmpty()) { progress ->
        val previous = pages.getOrNull(pages.size - 2)
        try {
            progress.collect { state.seekTo(it.progress * 0.5f, previous) }
            onBack()
        } catch (stopped: CancellationException) {
            withContext(NonCancellable) { state.animateTo(top) }
            throw stopped
        }
    }
    LaunchedEffect(top) {
        state.animateTo(top)
        // A page that was left for good starts at its top the next time.
        depth.keys.filter { it != null && it !in pages }.forEach { depth.remove(it); saved.removeState("$it") }
    }
    rememberTransition(state, "pages").AnimatedContent(Modifier.fillMaxSize(), { pageChange(depth[initialState] ?: 0, depth[targetState] ?: 0, shift) }) { page ->
        // A page on its way out takes no more taps: the second half of a double tap would hit whatever has moved there.
        Box(if (page == top) Modifier else Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }) {
            saved.SaveableStateProvider("$page") { content(page) }
        }
    }
}

@Composable
fun Tabs(tab: Tab, content: @Composable (Tab) -> Unit) {
    val saved = rememberSaveableStateHolder()
    AnimatedContent(tab, Modifier.fillMaxSize(), { (fadeIn(tween(ENTER, LEAVE)) + scaleIn(tween(ENTER, LEAVE), 0.97f)).togetherWith(fadeOut(tween(LEAVE))) }, label = "tabs") {
        saved.SaveableStateProvider(it.name) { content(it) }
    }
}

/** One line in place of a dialog, with a way to take back what was just done. */
@Composable
fun Toasts(state: SnackbarHostState, modifier: Modifier = Modifier) = SnackbarHost(state, modifier) { data ->
    val dismiss = rememberSwipeToDismissBoxState()
    LaunchedEffect(dismiss.currentValue) { if (dismiss.currentValue != SwipeToDismissBoxValue.Settled) data.dismiss() }
    SwipeToDismissBox(dismiss, {}, Modifier.widthIn(max = 560.dp).padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().background(gardenColors.ink, RoundedCornerShape(30.dp)).heightIn(min = 60.dp).padding(start = 20.dp, end = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(data.visuals.message, Modifier.weight(1f).padding(vertical = 12.dp), gardenColors.page, style = MaterialTheme.typography.bodyMedium)
            data.visuals.actionLabel?.let { TextButton(data::performAction) { Text(it, color = gardenColors.leafSoft) } }
        }
    }
}
