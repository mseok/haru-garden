package dev.mseok.harugarden.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.mseok.harugarden.R
import dev.mseok.harugarden.data.Bloom
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.flora.Flora
import dev.mseok.harugarden.flora.drawPlant
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** A plant that was met, close up under the sky of its day. All others are a swipe away, in the order they were met. */
@Composable
fun FlowerSheet(garden: Garden, species: Int, today: Long, dark: Boolean, onDay: (Long) -> Unit, onFlower: (Int) -> Unit, variant: Int? = null, onDismiss: () -> Unit) {
    val found = remember(garden.blooms) { garden.found().sortedBy { it.day } }
    val order = remember(found) { found.map { it.species }.distinct() }
    if (species !in order) return LaunchedEffect(Unit) { onDismiss() } // Its day was changed while it was open.
    var colour by rememberSaveable { mutableStateOf(variant) }
    /** The newest one, in the chosen colour if it was met in it. */
    fun shown(kind: Int): Bloom = found.last { it.species == kind && (it.variant == colour || found.none { o -> o.species == kind && o.variant == colour }) }

    val pager = rememberPagerState(order.indexOf(species)) { order.size }
    val scope = rememberCoroutineScope()
    var fresh by remember { mutableStateOf(true) } // Only the plant that was asked for opens before one's eyes.
    LaunchedEffect(pager, order) { snapshotFlow { pager.settledPage }.drop(1).collect { fresh = false; onFlower(order[it]) } }
    LaunchedEffect(species) { if (order[pager.currentPage] != species) pager.scrollToPage(order.indexOf(species)) }

    Sheet(onDismiss, PaddingValues(0.dp), bleed = true) {
        val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.let { it.width.toDp() to it.height.toDp() } }
        val scenes: @Composable (Modifier) -> Unit = { modifier ->
            HorizontalPager(pager, modifier, key = { order[it] }) { page -> FlowerScene(garden, shown(order[page]), dark, page == pager.settledPage, opens = fresh && page == pager.settledPage) }
        }
        val words: @Composable (Modifier) -> Unit = { modifier ->
            val bloom = shown(order[pager.currentPage])
            Words(garden, found, bloom, today, modifier, onDay, { colour = it }, pager.currentPage > 0, pager.currentPage < order.lastIndex) { step -> scope.launch { pager.animateScrollToPage(pager.currentPage + step) } }
        }
        if (window.first > window.second && window.second < 560.dp) Box {
            words(Modifier.padding(start = 270.dp).fillMaxWidth().heightIn(min = window.second * 0.75f))
            Box(Modifier.matchParentSize()) { scenes(Modifier.width(270.dp).fillMaxHeight()) }
        } else Column {
            scenes(Modifier.fillMaxWidth().height((window.second * 0.42f).coerceIn(240.dp, 352.dp)))
            words(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun FlowerScene(garden: Garden, bloom: Bloom, dark: Boolean, here: Boolean, opens: Boolean) {
    val look = remember(bloom.day, dark) { seasonLook(date(bloom.day).monthValue, dark) }
    val still = rememberStill()
    val opening = remember { Animatable(if (opens && !still) 0.15f else 1f) }
    LaunchedEffect(Unit) { opening.animateTo(1f, tween(1100, 250, FastOutSlowInEasing)) }
    val wind = rememberWind(here, bloom)
    val rich = garden.richOn(bloom.day)
    Box(Modifier.fillMaxSize().clipToBounds().semantics { contentDescription = "${date(bloom.day).monthValue}월 하늘 아래 핀 ${Flora.species[bloom.species].name}" }) {
        Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) { drawMeadow(look, Spot(Offset(size.width / 2, size.height * GROUND), size.height * TALL)) }
        Canvas(Modifier.standing { Spot(Offset(it.width / 2, it.height * GROUND), it.height * TALL) }.swaying(wind)) {
            drawPlant(bloom.species, bloom.variant, plantSeed(bloom.day), Offset(size.width / 2, size.height * PLANT_FOOT), size.height / PLANT_BOX, 1f, opening.value, rich = rich)
        }
        if (look.snow) Canvas(Modifier.fillMaxSize()) { drawSnow(wind.floatValue, look) }
    }
}

/** Where the plant stands and how tall it is, as shares of the scene. */
private const val GROUND = 0.89f
private const val TALL = 0.80f

@Composable
private fun Words(
    garden: Garden, found: List<Bloom>, bloom: Bloom, today: Long, modifier: Modifier,
    onDay: (Long) -> Unit, onColour: (Int) -> Unit, before: Boolean, after: Boolean, onStep: (Int) -> Unit,
) = Column(modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp)) {
    val species = Flora.species[bloom.species]
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconAction(R.drawable.ic_previous, "앞서 만난 꽃", enabled = before) { onStep(-1) }
        Text(species.name, Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
        IconAction(R.drawable.ic_next, "다음에 만난 꽃", enabled = after) { onStep(1) }
    }
    Text(species.line, Modifier.fillMaxWidth().padding(horizontal = 6.dp), gardenColors.inkSoft, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)

    val met = found.filter { it.species == bloom.species }
    val colours = met.groupBy { it.variant }.toSortedMap()
    if (colours.size > 1) Row(Modifier.fillMaxWidth().padding(top = 16.dp).selectableGroup(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        for ((variant, days) in colours) {
            val on = variant == bloom.variant
            Column(
                Modifier.weight(1f, fill = false).clip(RoundedCornerShape(22.dp)).background(gardenColors.row).border(2.dp, if (on) gardenColors.leaf else Color.Transparent, RoundedCornerShape(22.dp))
                    .selectable(on, role = Role.RadioButton) { onColour(variant) }.padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PlantPicture(garden, days.last(), 84.dp)
                Text(COLOURS[variant], Modifier.padding(top = 4.dp), if (on) gardenColors.ink else gardenColors.inkSoft, style = MaterialTheme.typography.labelMedium)
            }
        }
    }

    val days = met.filter { it.variant == bloom.variant }.reversed()
    val inSet = found.filter { it.variant == bloom.variant && Flora.species[it.species].set == species.set }.distinctBy { it.species }
    Group(Modifier.padding(top = 18.dp)) {
        days.forEachIndexed { i, day ->
            ListRow(
                yearOnce(day.day, today) + longDate(day.day), index = i, count = days.size + 1, minHeight = 60.dp,
                support = when { day == met.first() -> if (day.day == today) "오늘 처음 만났어요" else "처음 만난 날"; i == days.lastIndex -> "${COLOURS[day.variant]}으로 만난 날"; else -> "다시 만난 날" },
                onClick = { onDay(day.day) }, clickLabel = "그날 보기", trailing = { Next() },
            )
        }
        ListRow(
            Flora.setNames[species.set], index = days.size, count = days.size + 1, minHeight = 60.dp, wrap = true,
            support = "12종 중 ${place(inSet.indexOfFirst { it.species == species.id } + 1)} 만났어요", trailing = { MiniBlossoms(inSet.size, 12, Modifier.padding(end = 12.dp)) },
        )
    }
}

private fun place(n: Int) = if (n == 1) "첫 번째로" else "${n}번째로"
