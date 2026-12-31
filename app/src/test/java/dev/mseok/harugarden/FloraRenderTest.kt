package dev.mseok.harugarden

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.mseok.harugarden.flora.Flora
import dev.mseok.harugarden.flora.drawPlant
import dev.mseok.harugarden.flora.drawPlantSilhouette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** Contact sheets to look at (build/renders/flora-*.png) and checks of what the rest of the app relies on. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class FloraRenderTest {
    private val grounds = listOf(Color(0xFFCFE8B4), Color(0xFFC79A6B), Color(0xFFF7FAFC), Color(0xFF17333A))

    /** A grid of cells, each with a point on its lower edge to stand a plant on. */
    private fun sheet(name: String, columns: Int, rows: Int, plantHeight: Float, ground: (Int, Int) -> Color, cell: DrawScope.(Int, Int, Offset) -> Unit) {
        val w = plantHeight * .92f
        val h = plantHeight * 1.12f
        renderPng(name, (w * columns).toInt(), (h * rows).toInt()) {
            for (r in 0 until rows) for (c in 0 until columns) {
                drawRect(ground(c, r), Offset(c * w, r * h), Size(w + 1, h + 1))
                cell(c, r, Offset(c * w + w / 2, r * h + h - plantHeight * .05f))
            }
        }
    }

    @Test fun everyPlantOpen() {
        for (half in 0..1) sheet("flora-open-$half", 8, 3, 230f, { _, _ -> grounds[0] }) { c, r, base ->
            drawPlant(half * 24 + r * 8 + c, 0, 7 + c, base, 230f, 1f, 1f)
        }
    }

    @Test fun grounds() {
        for ((i, ground) in grounds.withIndex()) sheet("flora-ground-$i", 8, 6, 180f, { _, _ -> ground }) { c, r, base ->
            drawPlant(r * 8 + c, 0, 3, base, 180f, 1f, 1f)
        }
    }

    @Test fun growthAndBloom() {
        val steps = listOf(0f to 0f, .15f to 0f, .35f to 0f, .6f to 0f, .8f to 0f, 1f to 0f, 1f to .2f, 1f to .4f, 1f to .6f, 1f to .8f, 1f to 1f)
        val groups = listOf(listOf(1, 11, 14, 15, 24, 27, 29, 41), listOf(0, 4, 12, 17, 22, 33, 44, 47), listOf(5, 7, 18, 30, 34, 39, 43, 45), listOf(2, 9, 13, 21, 26, 32, 36, 46))
        for ((g, ids) in groups.withIndex()) sheet("flora-steps-$g", steps.size, ids.size, 170f, { _, _ -> grounds[0] }) { c, r, base ->
            drawPlant(ids[r], 0, 5, base, 170f, steps[c].first, steps[c].second)
        }
    }

    @Test fun variantsAndRich() {
        for (half in 0..1) sheet("flora-variants-$half", 12, 8, 150f, { c, _ -> if (c / 4 % 2 == 0) grounds[0] else Color(0xFFC2DFA6) }) { c, r, base ->
            drawPlant(half * 24 + r * 3 + c / 4, if (c % 4 == 3) 0 else c % 4, 5, base, 150f, 1f, 1f, rich = c % 4 == 3)
        }
    }

    /** How it looks in use: a month of different plants, some of them still growing. */
    @Test fun gardens() {
        for ((i, ground) in grounds.withIndex()) sheet("flora-garden-$i", 7, 4, 170f, { _, _ -> ground }) { c, r, base ->
            val day = r * 7 + c + i * 28
            val growing = day % 9 == 4
            drawPlant(day * 17 % 48, day % 3, day, base, 165f, if (growing) .3f + c * .1f else 1f, if (growing) 0f else 1f, if (c % 2 == 0) .3f else -.3f, rich = day % 5 == 0)
        }
    }

    @Test fun silhouettes() {
        sheet("flora-silhouettes", 8, 6, 180f, { _, r -> if (r < 3) Color(0xFFF3EFE6) else Color(0xFF22302F) }) { c, r, base ->
            drawPlantSilhouette(r * 8 + c, base, 180f, if (r < 3) Color(0xFFC9C2B2) else Color(0x66FFFFFF))
        }
    }

    @Test fun speciesTable() {
        val all = Flora.species
        assertEquals(48, all.size)
        assertEquals(4, Flora.setNames.size)
        assertEquals(48, all.map { it.name }.toSet().size)
        for ((i, s) in all.withIndex()) {
            assertEquals(i, s.id)
            assertEquals(i / 12, s.set)
            assertTrue("${s.name}: name length", s.name.length in 2..7)
            assertTrue("${s.name}: line is ${s.line.length} long", s.line.length <= 28)
            assertTrue("${s.name}: line ends in 요", s.line.endsWith("요."))
        }
    }

    private fun pixels(block: DrawScope.() -> Unit): IntArray {
        val image = ImageBitmap(SIDE, SIDE)
        CanvasDrawScope().draw(Density(2f), LayoutDirection.Ltr, Canvas(image), Size(SIDE.toFloat(), SIDE.toFloat()), block)
        val soft = image.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        return IntArray(SIDE * SIDE).also { soft.getPixels(it, 0, SIDE, 0, 0, SIDE, SIDE) }
    }

    /** Left, right, top and bottom of what was drawn, as shares of the plant height seen from its base. */
    private fun extent(px: IntArray): FloatArray {
        var left = SIDE; var right = 0; var top = SIDE; var bottom = 0
        for (i in px.indices) if (px[i] ushr 24 > 40) {
            left = minOf(left, i % SIDE); right = maxOf(right, i % SIDE)
            top = minOf(top, i / SIDE); bottom = maxOf(bottom, i / SIDE)
        }
        return floatArrayOf((left - BASE.x) / TALL, (right - BASE.x) / TALL, (BASE.y - top) / TALL, (BASE.y - bottom) / TALL)
    }

    @Test fun staysInItsBox() {
        val wrong = StringBuilder()
        for (s in Flora.species) for (seed in 1..6) for (rich in listOf(false, true)) for (sway in listOf(0f, 1f, -1f)) {
            val (left, right, top, bottom) = extent(pixels { drawPlant(s.id, 0, seed, BASE, TALL, 1f, 1f, sway, rich) })
            val side = if (sway == 0f) .42f else .5f
            if (left < -side || right > side || top > 1.03f || bottom < -.05f)
                wrong.append("${s.id} ${s.name} seed $seed rich $rich sway $sway: $left..$right, $bottom..$top\n")
        }
        assertTrue("outside the box:\n$wrong", wrong.isEmpty())
    }

    @Test fun samePictureEveryTime() {
        for (s in Flora.species) {
            fun draw(seed: Int) = pixels { drawPlant(s.id, 1, seed, BASE, TALL, .8f, .7f, .3f) }
            val first = draw(11)
            assertTrue("${s.name} differs between two calls", first.contentEquals(draw(11)))
            assertTrue("${s.name} ignores the seed", !first.contentEquals(draw(12)))
        }
    }

    @Test fun silhouetteHasOneColour() {
        for (color in listOf(Color(0xFF336699), Color(0x80336699))) for (s in Flora.species) {
            val px = pixels { drawPlantSilhouette(s.id, BASE, TALL, color) }
            val strongest = px.maxOf { it ushr 24 }
            assertTrue("${s.name} alpha $strongest", strongest <= (color.alpha * 255).toInt() + 2)
            // Fully covered pixels only, because edges are smoothed. Blending rounds, so channels may differ a little.
            val inside = px.filter { it ushr 24 == strongest }
            for (shift in listOf(16, 8, 0)) {
                val levels = inside.map { it shr shift and 255 }
                assertTrue("${s.name} has more than one colour: ${levels.min()}..${levels.max()}", levels.max() - levels.min() <= 10)
            }
        }
    }

    /** Animating in small steps must never make the picture jump. */
    @Test fun growsAndOpensSmoothly() {
        val wrong = StringBuilder()
        for (s in Flora.species) {
            val frames = (0..50).map { it / 50f to 0f } + (1..50).map { 1f to it / 50f }
            var before: IntArray? = null
            var beforeCount = 0
            for ((growth, bloom) in frames) {
                val now = pixels { drawPlant(s.id, 0, 4, BASE, TALL, growth, bloom) }
                val count = now.count { it ushr 24 > 128 }
                if (before != null && abs(count - beforeCount) > SIDE * SIDE * .012f)
                    wrong.append("${s.name} jumps at growth $growth bloom $bloom: $beforeCount to $count px\n")
                before = now
                beforeCount = count
            }
        }
        assertTrue(wrong.toString(), wrong.isEmpty())
    }

    /** Opening must take the whole animation: something still moves in its last part, for every plant. */
    @Test fun opensUntilTheEnd() {
        for (s in Flora.species) for ((from, to) in listOf(0f to .3f, .3f to .6f, .6f to 1f)) {
            val a = pixels { drawPlant(s.id, 0, 4, BASE, TALL, 1f, from) }
            val b = pixels { drawPlant(s.id, 0, 4, BASE, TALL, 1f, to) }
            val changed = a.indices.count { a[it] != b[it] }
            assertTrue("${s.name}: only $changed px change from bloom $from to $to", changed > 150)
        }
    }

    /** The garden shows 28 plants at once, so no plant may need too many drawing calls. */
    @Test fun drawingCalls() {
        class Counter(bitmap: Bitmap) : android.graphics.Canvas(bitmap) {
            var calls = 0
            override fun drawPath(path: android.graphics.Path, paint: android.graphics.Paint) { calls++ }
            override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: android.graphics.Paint) { calls++ }
        }
        val calls = Flora.species.associate { s ->
            val counter = Counter(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888))
            CanvasDrawScope().draw(Density(2f), LayoutDirection.Ltr, Canvas(counter), Size(10f, 10f)) { drawPlant(s.id, 0, 1, BASE, TALL, 1f, 1f) }
            s.name to counter.calls
        }
        println("calls: average ${calls.values.average().toInt()}, " + calls.entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}" })
        assertTrue("average ${calls.values.average()}", calls.values.average() < 110)
        assertTrue("too many: ${calls.filterValues { it > 260 }}", calls.values.max() <= 260)
    }

    @Test fun speed() {
        val canvas = Canvas(ImageBitmap(1080, 1000))
        fun frame(n: Int) = CanvasDrawScope().draw(Density(3f), LayoutDirection.Ltr, canvas, Size(1080f, 1000f)) {
            for (i in 0 until 28) drawPlant((i + n * 28) % 48, i % 3, i, Offset(70f + i % 7 * 150f, 300f + i / 7 * 200f), 260f, 1f, 1f, .2f)
        }
        repeat(20) { frame(it) }
        val start = System.nanoTime()
        repeat(12) { frame(it) }
        println("28 plants on the CPU: ${(System.nanoTime() - start) / 12 / 1_000_000f} ms per frame")
    }

    private companion object {
        const val SIDE = 200
        const val TALL = 150f
        val BASE = Offset(100f, 180f)
    }
}
