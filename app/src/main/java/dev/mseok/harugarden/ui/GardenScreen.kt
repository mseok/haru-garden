@file:OptIn(ExperimentalFoundationApi::class)

package dev.mseok.harugarden.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.Look
import dev.mseok.harugarden.Page
import dev.mseok.harugarden.R
import dev.mseok.harugarden.WIDE
import dev.mseok.harugarden.data.Bloom
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Journey
import dev.mseok.harugarden.data.seasonOf
import dev.mseok.harugarden.data.seasonStart
import dev.mseok.harugarden.flora.Flora
import dev.mseok.harugarden.flora.drawPlant
import dev.mseok.harugarden.flora.drawPlantSilhouette

val COLOURS = listOf("첫째 색", "둘째 색", "셋째 색")

/** The gardens of earlier seasons, and the album of found plants. */
@Composable
fun GardenScreen(model: AppModel, garden: Garden, today: Long, dark: Boolean, room: PaddingValues) {
    val journey = remember(garden, today) { garden.journey(today) }
    val found = remember(garden.blooms) { garden.found().sortedBy { it.day } }
    // A finished round stays on show until the first plant of the next colour is found.
    val rounds = remember(found) { (found.maxOfOrNull { it.variant } ?: 0) + 1 }
    var chosen by rememberSaveable { mutableStateOf<Int?>(null) }
    val round = chosen ?: (rounds - 1)
    val have = remember(found, round) { found.filter { it.variant == round }.distinctBy { it.species } }
    val sets = remember(have) { have.groupBy { Flora.species[it.species].set } }
    // Sets open one after another. The one being filled comes first, unless it has nothing to show yet.
    val current = Flora.setNames.indices.firstOrNull { sets[it].orEmpty().size < SET } ?: Flora.setNames.lastIndex
    val shown = (current downTo 0).sortedBy { it !in sets }
    val season = seasonOf(today, journey.start)

    BoxWithConstraints(Modifier.fillMaxSize(), Alignment.TopCenter) {
        val width = min(maxWidth, 840.dp)
        val centred = if (width < maxWidth) Modifier.fillMaxWidth(width / maxWidth) else Modifier.fillMaxWidth()
        val columns = if (maxWidth >= WIDE) 6 else 3
        val picture = min(width - 32.dp, min(420.dp, maxHeight * 0.8f)).let { if (season > 1) min(it, width - 56.dp) else it }.let { DpSize(it, it * 9 / 16) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 40.dp, bottom = room.calculateBottomPadding()), horizontalAlignment = Alignment.CenterHorizontally) {
            val across = centred.padding(horizontal = 16.dp)
            item("title") {
                Column(across.padding(horizontal = 6.dp)) {
                    val (title, line) = remember(found) { albumTitle(found) }
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                    Text(line, Modifier.padding(top = 2.dp), gardenColors.inkSoft, style = MaterialTheme.typography.bodyMedium)
                }
            }
            item("seasons") {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    SectionLabel(if (season == 0) "첫 정원" else "지난 정원", across)
                    val list = rememberLazyListState()
                    LazyRow(
                        centred, list, PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), flingBehavior = rememberSnapFlingBehavior(list, SnapPosition.Start),
                    ) {
                        // Months away leave no row of empty pictures.
                        items((season - 1 downTo 0).filter { past -> found.any { seasonOf(it.day, journey.start) == past } }.ifEmpty { listOf(maxOf(season - 1, 0)) }, { it }) { SeasonPicture(garden, journey, it, today, dark, picture) { model.open(Page.PastGarden(it)) } }
                    }
                    if (season == 0) Hint("${shortDate(seasonStart(1, journey.start))}에 완성되어 여기에 걸리고, 새 정원이 시작돼요.", across.padding(top = 10.dp))
                }
            }
            item("album") {
                Column(across) {
                    SectionLabel("꽃 도감")
                    if (rounds > 1) Choices((0 until rounds).map { it to COLOURS[it] }, round, Modifier.padding(bottom = 10.dp)) { chosen = it }
                }
            }
            for (set in shown) {
                val here = sets[set].orEmpty()
                // In the order they were met. What is still to come follows in the order of the album, which says nothing about tomorrow.
                val slots = here.map { Slot(it.species, it, Flora.species[it.species].name) } +
                    Flora.species.filter { s -> s.set == set && here.none { it.species == s.id } }.map { s -> Slot(s.id, known = found.find { it.species == s.id }) }
                item("set$set") {
                    Row(
                        across.padding(top = if (set == shown.first()) 0.dp else 12.dp).background(gardenColors.row, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp)
                            .clearAndSetSemantics { heading(); contentDescription = "${Flora.setNames[set]}, 12종 중 ${here.size}종을 만났어요" },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(Flora.setNames[set], Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        MiniBlossoms(here.size, SET)
                    }
                }
                shelves("$set", slots, columns, width - 32.dp, across, garden) { model.look = Look.Flower(it.species, it.variant) }
            }
            if (current < Flora.setNames.lastIndex) item("next") {
                Hint("${josa(Flora.setNames[current], "을", "를")} 다 만나면 ${Flora.setNames[current + 1]} 꽃이 피기 시작해요.", across.padding(top = 12.dp))
            }
        }
    }
}

private const val SET = 12

/** How far the album is, and what comes next. */
fun albumTitle(found: List<Bloom>): Pair<String, String> {
    val kinds = (0..2).map { v -> found.filter { it.variant == v }.distinctBy { it.species }.size }
    val all = Flora.species.size
    return when {
        found.isEmpty() -> "첫 꽃을 기다리고 있어요" to "오늘 할 일을 다 하면 첫 꽃이 펴요."
        kinds[0] < all -> "꽃 ${kinds[0]}종을 만났어요" to "겹치는 꽃 없이 ${all}종이 차례로 나와요."
        kinds[1] == 0 -> "${all}종을 모두 만났어요" to "이제 둘째 색으로 다시 피어요."
        kinds[1] < all -> "${all}종을 모두 만났어요" to "둘째 색으로는 ${kinds[1]}종을 만났어요."
        kinds[2] < all -> "두 가지 색을 모두 만났어요" to if (kinds[2] == 0) "이제 셋째 색으로 다시 피어요." else "셋째 색으로는 ${kinds[2]}종을 만났어요."
        else -> "세 가지 색을 모두 만났어요" to "이제 어떤 꽃이든 다시 찾아와요."
    }
}

private fun seasonDays(season: Int, journey: Journey) = maxOf(seasonStart(season, journey.start), journey.start)..<seasonStart(season + 1, journey.start)
private fun seasonDates(days: LongRange, today: Long) = "${yearOnce(days.last, today)}${shortDate(days.first)} ~ ${shortDate(days.last)}"
/** The year, for days so long ago that the date alone would be taken for a newer one. */
fun yearOnce(day: Long, today: Long): String = if (today - day > 300) "${date(day).year}년 " else ""

@Composable
private fun SeasonPicture(garden: Garden, journey: Journey, season: Int, today: Long, dark: Boolean, size: DpSize, onClick: () -> Unit) {
    val scene = remember(garden, season, today, dark) { sceneOf(garden, journey, season, today, dark) }
    val days = seasonDays(season, journey)
    val flowers = scene.plots.count { it.open }
    Box(
        Modifier.clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = "크게 보기", role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${yearOnce(days.last, today)}${shortDate(days.first)}부터 ${shortDate(days.last)}까지의 정원, 꽃 ${flowers}송이" },
    ) {
        Painted(scene, size) { drawScene(scene, soil = 40.dp.toPx()) }
        // With very large text only the dates fit. The number of flowers is told when the picture is opened.
        FlowRow(Modifier.align(Alignment.BottomStart).size(size.width, 40.dp).padding(horizontal = 16.dp).clearAndSetSemantics { }, maxLines = 1, itemVerticalAlignment = Alignment.CenterVertically) {
            OneLine(seasonDates(days, today), scene.look.ink, MaterialTheme.typography.titleSmall, Modifier.heightIn(min = 40.dp).wrapContentHeight())
            if (flowers > 0) Text("  ·  꽃 ${flowers}송이", color = scene.look.ink, maxLines = 1, softWrap = false, style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** Text that becomes smaller before it needs a second line. */
@Composable
private fun OneLine(text: String, color: Color, style: TextStyle, modifier: Modifier = Modifier) =
    Text(text, modifier, color, TextAutoSize.StepBased(10.sp, style.fontSize), maxLines = 1, style = style)

/** A place on a shelf: a plant that was met on the day of [bloom], or a trace of one still to come, which is pale if it is [known] in another colour. */
class Slot(val species: Int, val bloom: Bloom? = null, val label: String? = null, val known: Bloom? = null)

/** The shelves of one group, each an item of its own, so that only what is on the screen exists. They continue the box that a header began. */
private fun LazyListScope.shelves(name: String, slots: List<Slot>, columns: Int, width: Dp, modifier: Modifier, garden: Garden, onPlant: (Bloom) -> Unit) {
    val rows = slots.chunked(columns)
    items(rows.size, { "$name-$it" }, { "shelf" }) { i ->
        val last = i == rows.lastIndex
        Shelf(
            rows[i], columns, min((width - 24.dp) / columns, 124.dp), garden,
            modifier.background(gardenColors.row, if (last) RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp) else RoundedCornerShape(0.dp)).padding(start = 12.dp, end = 12.dp, bottom = if (last) 10.dp else 0.dp),
            onPlant,
        )
    }
}

/** How much of a plant's picture lies below its foot. */
private const val ROOT = 0.05f

@Composable
private fun Shelf(slots: List<Slot>, columns: Int, side: Dp, garden: Garden, modifier: Modifier, onPlant: (Bloom) -> Unit) {
    val colors = gardenColors
    val large = LocalDensity.current.fontScale > 1.2f
    Row(modifier.drawBehind { drawRect(colors.line, Offset(8.dp.toPx(), side.toPx() * (1 - ROOT)), Size(size.width - 16.dp.toPx(), 2.dp.toPx())) }) {
        repeat(columns) { column ->
            val slot = slots.getOrNull(column)
            val met = slot?.bloom ?: slot?.known
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).then(
                    if (met == null) Modifier.clearAndSetSemantics { }
                    else Modifier.clickable(onClickLabel = "자세히 보기", role = Role.Button) { onPlant(met) }
                        .semantics { contentDescription = Flora.species[met.species].name + if (slot?.bloom == null) ", 이 색으로는 아직 만나지 못했어요" else "" },
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (met != null) PlantPicture(garden, met, side, strong = if (slot?.bloom == null) 0.2f else 1f)
                else if (slot != null) Painted(slot.species to colors.line, DpSize(side, side)) { drawPlantSilhouette(slot.species, Offset(size.width / 2, size.height * (1 - ROOT)), size.height * PLANT_SHARE, colors.line) }
                val under = Modifier.padding(start = 5.dp, end = 5.dp, top = 6.dp, bottom = 12.dp)
                // Fitting takes time, so it is left out where every name fits anyway.
                if (large) OneLine(slot?.label.orEmpty(), Color.Unspecified, MaterialTheme.typography.labelMedium, under)
                else Text(slot?.label.orEmpty(), under, maxLines = 1, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** The height of a plant in its square picture. */
private const val PLANT_SHARE = 0.9f

/** A found plant exactly as it stands in the garden. */
@Composable
fun PlantPicture(garden: Garden, bloom: Bloom, side: Dp, strong: Float = 1f) {
    val rich = garden.richOn(bloom.day)
    Painted(bloom to rich, DpSize(side, side), strong = strong) {
        drawPlant(bloom.species, bloom.variant, plantSeed(bloom.day), Offset(size.width / 2, size.height * (1 - ROOT)), size.height * PLANT_SHARE, 1f, 1f, rich = rich)
    }
}

/** One season, large. Every plant leads to its day. */
@Composable
fun PastGardenScreen(model: AppModel, garden: Garden, season: Int, today: Long, dark: Boolean, onBack: () -> Unit) {
    val journey = remember(garden, today) { garden.journey(today) }
    val scene = remember(garden, season, today, dark) { sceneOf(garden, journey, season, today, dark) }
    val days = seasonDays(season, journey)
    val slots = remember(garden.blooms, season) { garden.found().filter { it.day in days }.sortedBy { it.day }.map { Slot(it.species, it, shortDate(it.day)) } }
    val onDay = { day: Long -> model.look = Look.Day(day) }
    val header = remember { mutableIntStateOf(0) }
    val view: @Composable (Modifier, Dp) -> Unit = { modifier, soil ->
        Box(modifier) {
            Row(Modifier.zIndex(1f).onSizeChanged { header.intValue = it.height }.statusBarsPadding().padding(start = 4.dp, end = 16.dp, top = 4.dp)) {
                IconAction(R.drawable.ic_back, "뒤로", tint = scene.look.ink, onClick = onBack)
                Column(Modifier.padding(start = 4.dp, top = 9.dp)) {
                    OneLine(seasonDates(days, today), scene.look.ink, MaterialTheme.typography.titleLarge, Modifier.semantics { heading() })
                    Text(if (slots.isEmpty()) "쉬어 간 정원" else "꽃 ${slots.size}송이가 피었어요", color = scene.look.ink, style = MaterialTheme.typography.titleSmall)
                }
            }
            GardenScene(scene, Modifier.fillMaxSize(), description = "이 4주의 정원. 꽃 ${slots.size}송이", sky = { header.intValue }, soil = soil, onDay = onDay)
        }
    }
    val list: @Composable (Modifier, Dp) -> Unit = { modifier, width ->
        LazyColumn(modifier, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)) {
            item("hint") { Hint(if (slots.isEmpty()) "이때는 핀 꽃이 없어요." else "꽃을 누르면 그날을 볼 수 있어요.", Modifier.padding(bottom = 12.dp)) }
            if (slots.isNotEmpty()) {
                item("head") { Spacer(Modifier.fillMaxWidth().height(14.dp).background(gardenColors.row, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))) }
                shelves("past", slots, if (width >= WIDE) 6 else 3, width - 32.dp, Modifier.fillMaxWidth(), garden) { onDay(it.day) }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(gardenColors.page)) {
        val across = maxWidth
        if (across >= WIDE) Row(Modifier.fillMaxSize()) {
            view(Modifier.weight(1f).fillMaxHeight(), 32.dp)
            list(Modifier.weight(1f).fillMaxHeight().statusBarsPadding(), across / 2)
        } else {
            val height = (maxHeight * 0.52f).coerceIn(300.dp, 460.dp)
            view(Modifier.fillMaxWidth().height(height), 58.dp)
            list(Modifier.padding(top = height - 26.dp).fillMaxSize().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(gardenColors.page), across)
        }
    }
}
