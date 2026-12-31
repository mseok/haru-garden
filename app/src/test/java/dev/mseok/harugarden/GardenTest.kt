package dev.mseok.harugarden

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import dev.mseok.harugarden.data.Mark
import dev.mseok.harugarden.flora.Flora
import dev.mseok.harugarden.ui.Land
import dev.mseok.harugarden.ui.Plot
import dev.mseok.harugarden.ui.Scene
import dev.mseok.harugarden.ui.dayAt
import dev.mseok.harugarden.ui.seasonLook
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

private const val BEGAN = 20745L

/** The demo garden as it was on the morning of [day]. */
private fun demoBefore(day: Long): String {
    val all = Json.parseToJsonElement(Screen::class.java.getResource("/demo.json")!!.readText()).jsonObject
    fun before(name: String) = name to JsonArray(all.getValue(name).jsonArray.filter { it.jsonObject.getValue("day").jsonPrimitive.long < day })
    return JsonObject(all + listOf(before("entries"), before("blooms"), before("sessions"))).toString()
}
private fun morning(day: Long): LocalDateTime = LocalDate.ofEpochDay(day).atTime(9, 10)

private fun Screen.openGarden() { rule.onNode(hasText("정원") and hasClickAction()).performClick(); rule.waitForIdle() }
/** The plants are painted on other threads, which the test clock knows nothing about. */
private fun Screen.picture(name: String) { rule.waitForIdle(); Thread.sleep(400); rule.mainClock.advanceTimeBy(2_000); shot(name) }
private fun Screen.scrollTo(label: String) = rule.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(hasContentDescription(label, substring = true) or hasText(label))

class GardenTest : Screen() {
    @Test fun albumFlowerAndDay() {
        openGarden()
        waitFor("48종을 모두 만났어요")
        assertFalse("there is no second colour yet", sees("둘째 색으로는"))
        picture("garden")
        scrollTo("들꽃, 12종 중 12종")
        picture("garden-full")
        val order = model.garden.value!!.found().sortedBy { it.day }.map { Flora.species[it.species].name }
        scrollTo(order[0]); tap(order[0])
        waitFor("첫 번째로 만났어요")
        picture("flower")
        tap("다음에 만난 꽃"); waitFor("2번째로 만났어요")
        rule.onAllNodes(hasContentDescription("하늘 아래 핀", substring = true)).onLast().performTouchInput { swipeLeft() }
        rule.waitUntil(5_000) { (model.look as? Look.Flower)?.species == Flora.species.first { it.name == order[2] }.id }
        val day = model.garden.value!!.found().sortedBy { it.day }[2].day
        tap("처음 만난 날")
        assertEquals(Look.Day(day), model.look)
    }

    @Test fun pastGardenLeadsToItsDays() {
        openGarden()
        tap("11월 16일부터 12월 13일까지의 정원")
        assertEquals(Page.PastGarden(1), model.pages.last())
        picture("garden-past")
        rule.onNode(hasContentDescription("이 4주의 정원", substring = true)).performTouchInput { click(Offset(width * 0.31f, height * 0.75f)) }
        rule.waitForIdle()
        val day = (model.look as Look.Day).day
        assertTrue("$day is not in the last week of that garden", day in 20794L..20800L)
        rule.runOnUiThread { model.look = null }
        tap("뒤로")
        waitFor("지난 정원")
    }

    @Test fun coloursOfOnePlant() {
        rule.runOnUiThread { model.garden.value!!.habits.filter { it.name != "오늘의 운동" && it.name != "혈압약" }.forEach { model.check(it) } }
        waitFor("만났어요")
        openGarden()
        waitFor("둘째 색으로는 1종을 만났어요")
        picture("garden-second")
        val new = model.garden.value!!.bloomByDay.getValue(model.today.value)
        tap(Flora.species[new.species].name)
        waitFor("둘째 색으로 만난 날")
        picture("flower-colours")
        rule.onAllNodes(hasText("첫째 색") and hasClickAction()).onLast().performClick()
        waitFor("처음 만난 날")
    }

    private fun looks(name: String) {
        openGarden(); picture("garden-$name")
        rule.runOnUiThread { model.look = Look.Flower(25) }; picture("flower-$name")
        rule.runOnUiThread { model.look = null; model.open(Page.PastGarden(1)) }; picture("garden-past-$name")
    }
    @Test @Config(qualifiers = NIGHT) fun night() = looks("night")
    @Test @Config(qualifiers = SMALL, fontScale = 2f) fun smallWithLargeText() = looks("small")
    @Test @Config(qualifiers = SIDEWAYS) fun sideways() = looks("wide")
}

class FirstFlowersTest : Screen(now = morning(BEGAN + 4), prepare = { import(demoBefore(BEGAN + 4)) }) {
    @Test fun firstSeason() {
        openGarden()
        waitFor("꽃 3종을 만났어요")
        assertTrue("says when the garden is finished", sees("11월 16일에 완성되어 여기에 걸리고"))
        picture("garden-first")
        // What is still to come stays a surprise.
        val met = model.garden.value!!.found().map { it.species }.toSet()
        rule.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(hasText("숲속 꽃이 피기 시작해요", substring = true))
        for (s in Flora.species) if (s.id !in met) assertFalse("${s.name} is given away", sees(s.name))
    }
}

/** The lie of the land: nothing is cut off, nothing covers the text above or below, and every plant can be touched. */
class LandTest {
    private fun scene(today: Int?) = Scene(List(28) { Plot(it.toLong(), if (today == null || it <= today) Mark.ACTIVE else null, it, 0, 1f, true, false) }, (today ?: 27) / 7, today?.toLong(), seasonLook(1, false), 0, 0, true)
    private val sizes = listOf(Size(411f, 398f), Size(360f, 300f), Size(433f, 411f), Size(379f, 213f))

    @Test fun everyPlantIsWhollyInThePicture() {
        for (size in sizes) for (today in 0..27) {
            val land = Land(size, sky = 90f, soil = 74f)
            val week = today / 7
            for (i in 0..27) {
                val spot = land.spot(i, week, today) ?: continue
                val name = "$size, plant $i, today $today: $spot"
                assertTrue(name, spot.base.x - spot.height * 0.42f >= 0 && spot.base.x + spot.height * 0.42f <= size.width)
                assertTrue(name, spot.base.y <= size.height - 74f)
                assertTrue(name, spot.base.y - spot.height >= 0)
            }
            val own = land.spot(today, week, today)!!
            if (size.height >= 300) assertTrue("$size: today's plant reaches into the date", own.base.y - own.height >= 90f)
            for (i in week * 7 until today) assertTrue(land.spot(i, week, today)!!.height < own.height)
        }
    }

    @Test fun everyPlantCanBeTouched() {
        for (size in sizes) for (today in listOf(null, 3, 20, 21, 27)) {
            val scene = scene(today)
            val land = Land(size, 0f, 40f)
            for (i in 0..(today ?: 27)) {
                val spot = land.spot(i, scene.week, today ?: -1)!!
                val top = spot.base - Offset(0f, spot.height * 0.9f)
                val hit = dayAt(scene, top, land)!!.toInt()
                // The large plant of today may cover others. All the rest show at least their top.
                if (today == null || hit != today) assertEquals("$size, today $today", i, hit)
            }
        }
        assertNull(dayAt(scene(3), Land(sizes[0]).spot(5, 0, 3)!!.base, Land(sizes[0])))
        assertNull(dayAt(scene(3), Offset(200f, 5f), Land(sizes[0])))
    }
}
