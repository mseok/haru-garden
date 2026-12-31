package dev.mseok.harugarden.workout

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.toArgb
import dev.mseok.harugarden.renderPng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders every move for looking at (build/renders/move) and checks what a machine can check about the drawings. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class MoveFigureRenderTest {
    private class Palette(val name: String, val paper: Color, val ink: Color, val soft: Color, val accent: Color)

    private val light = Palette("light", Color(0xFFFBF7EE), Color(0xFF2F4A3A), Color(0xFFBFCBB8), Color(0xFFE8794F))
    private val dark = Palette("dark", Color(0xFF161D18), Color(0xFFE4ECDF), Color(0xFF55655A), Color(0xFFF29A72))
    private val phases = listOf(0f, 0.5f, 1f)
    private val manyPhases = List(41) { it / 40f }

    @Test fun everyMoveStaysInsideThePicture() {
        val outside = Move.entries.flatMap { move -> phases.map { move to it } }.filterNot { (move, phase) ->
            val image = decode("move/${move.name}_${(phase * 100).toInt()}", 640, 480, light, move, phase)
            val paper = light.paper.toArgb()
            val edge = (0 until 640).flatMap { listOf(image.getPixel(it, 0), image.getPixel(it, 479)) } +
                (0 until 480).flatMap { listOf(image.getPixel(0, it), image.getPixel(639, it)) }
            assertTrue("$move at $phase is empty", image.getPixels().any { it != paper })
            edge.all { it == paper }
        }
        assertEquals("touching the edge", emptyList<Pair<Move, Float>>(), outside)
    }

    /** Contact sheets: one row per move, phases left to right. */
    @Test fun contactSheets() = listOf(light, dark).forEach { palette ->
        sheet(palette, "sheet", 400, 300, rows = 4)
        sheet(palette, "small", 220, 165, rows = 6)
    }

    /** Nine steps in one row, to judge the movement itself. */
    @Test fun filmStrips() = Move.entries.chunked(9).forEachIndexed { page, moves ->
        renderPng("move/film_$page", 160 * 9, 120 * moves.size) {
            drawRect(light.paper)
            moves.forEachIndexed { row, move ->
                repeat(9) { step ->
                    tile(step, row, 160f, 120f) { cell(light, move, step / 8f) }
                }
            }
        }
    }

    /** See-through theme colours and a canvas that is not 4:3 must not leave overlaps or spill over. */
    @Test fun translucentColoursInOddSizes() {
        val glass = with(light) { Palette("glass", paper, ink.copy(alpha = 0.8f), ink.copy(alpha = 0.3f), accent.copy(alpha = 0.8f)) }
        listOf(Move.CHAIR_PUSHUP, Move.BACKPACK_ROW, Move.ASSISTED_PULLUP).forEach { move ->
            renderPng("move/odd_${move.name}", 400, 500) { cell(glass, move, 0.7f) }
        }
        renderPng("move/odd_wide", 800, 300) { cell(glass, Move.PLANK, 1f) }
    }

    @Test fun samePhaseSamePicture() = Move.entries.forEach { move ->
        val first = decode("move/repeat", 220, 165, dark, move, 0.3f)
        val second = decode("move/repeat", 220, 165, dark, move, 0.3f)
        assertTrue("$move", first.sameAs(second))
    }

    /** A hand or foot that is told to be somewhere gets there, so nothing planted ever slides or floats. */
    @Test fun limbsReachTheirTargets() {
        val misses = sortedMapOf<Move, Float>()
        everyLimb { move, _, limb, bones, side ->
            val miss = if (limb is Hold) (bones.end - limb.at.mirrored(side)).length else 0f
            if (miss > 0.5f) misses.merge(move, miss, ::maxOf)
        }
        assertEquals("centimetres short of the target", emptyMap<Move, Float>(), misses)
    }

    @Test fun limbsNeverStretchOrSinkIntoTheFloor() {
        val length = HashMap<String, Float>()
        everyLimb { move, phase, _, bones, side ->
            val isArm = bones.root.z * side > 10f
            val upper = (bones.joint - bones.root).length
            val lower = (bones.end - bones.joint).length
            assertEquals("$move at $phase", length.getOrPut("upper $isArm") { upper }, upper, 0.05f)
            assertEquals("$move at $phase", length.getOrPut("lower $isArm") { lower }, lower, 0.05f)
            listOf(bones.joint, bones.end).forEach { assertTrue("$move at $phase is below the floor: ${it.y}", it.y > 3.8f) }
            if (!isArm) {
                val toe = bones.end + turn(TOE_AT, bones.tip)
                assertTrue("$move at $phase has its toes below the floor: ${toe.y}", toe.y > TOE_RADIUS - 0.3f)
            }
        }
    }

    /** No knee or elbow flips over between two neighbouring frames. */
    @Test fun jointsMoveSmoothly() = Move.entries.forEach { move ->
        val frames = manyPhases.map { Skeleton(SCENES.getValue(move).pose(it)) }
        frames.zipWithNext().forEachIndexed { i, (a, b) ->
            a.limbs().zip(b.limbs()).forEach { (before, after) ->
                val jump = (after.joint - before.joint).length
                assertTrue("$move jumps $jump cm after phase ${manyPhases[i]}", jump < 6f)
            }
        }
    }

    /** Feet in the standing moves are found by turning the leg over the planted foot. They must not drift either. */
    @Test fun standingFootStaysPut() {
        val standing = listOf(
            Move.SKY_REACH_SQUAT, Move.CHAIR_SQUAT, Move.SQUAT, Move.SHRIMP_SQUAT, Move.RDL, Move.SINGLE_LEG_RDL,
            Move.WALL_PUSHUP, Move.CALF_STRETCH, Move.BACKPACK_ROW, Move.CHEST_STRETCH,
        )
        standing.forEach { move ->
            val feet = manyPhases.map { Skeleton(SCENES.getValue(move).pose(it)).nearLeg.end }
            feet.forEach { assertTrue("$move slides", (it - feet.first()).length < 0.2f) }
        }
    }

    private fun Skeleton.limbs() = listOf(nearArm, farArm, nearLeg, farLeg)

    private fun everyLimb(check: (Move, Float, Limb, Bones, Float) -> Unit) = Move.entries.forEach { move ->
        manyPhases.forEach { phase ->
            val pose = SCENES.getValue(move).pose(phase)
            val body = Skeleton(pose)
            check(move, phase, pose.nearArm, body.nearArm, 1f)
            check(move, phase, pose.farArm, body.farArm, -1f)
            check(move, phase, pose.nearLeg, body.nearLeg, 1f)
            check(move, phase, pose.farLeg, body.farLeg, -1f)
        }
    }

    private fun decode(name: String, w: Int, h: Int, palette: Palette, move: Move, phase: Float): Bitmap =
        BitmapFactory.decodeFile(renderPng(name, w, h) { cell(palette, move, phase) }.path)

    private fun Bitmap.getPixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    private fun sheet(palette: Palette, name: String, w: Int, h: Int, rows: Int) =
        Move.entries.chunked(rows).forEachIndexed { page, moves ->
            renderPng("move/${name}_${palette.name}_$page", w * phases.size, h * rows) {
                drawRect(palette.paper)
                moves.forEachIndexed { row, move ->
                    phases.forEachIndexed { column, phase ->
                        tile(column, row, w.toFloat(), h.toFloat()) { cell(palette, move, phase) }
                    }
                }
            }
        }

    private fun DrawScope.tile(column: Int, row: Int, w: Float, h: Float, draw: DrawScope.() -> Unit) =
        inset(column * w, row * h, size.width - (column + 1) * w, size.height - (row + 1) * h, draw)

    private fun DrawScope.cell(palette: Palette, move: Move, phase: Float) {
        drawRect(palette.paper)
        drawMove(move, phase, palette.ink, palette.soft, palette.accent)
    }
}
