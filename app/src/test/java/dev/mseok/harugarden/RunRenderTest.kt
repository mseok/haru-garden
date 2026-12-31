package dev.mseok.harugarden

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.mseok.harugarden.ui.GardenTheme
import dev.mseok.harugarden.ui.RunActions
import dev.mseok.harugarden.ui.RunContent
import dev.mseok.harugarden.workout.*
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class RunRenderTest {
    private fun shot(name: String, run: WorkoutRun, dark: Boolean = false) {
        val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        a.setContent { GardenTheme(1, dark) { RunContent(run, RunActions()) } }
        repeat(5) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        val v = a.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File("build/renders/run").mkdirs(); File("build/renders/run/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun WorkoutRun.until(stop: () -> Boolean) { while (!stop()) tick(0.05f) }
    private fun run(vararg blocks: Block) = WorkoutRun(Plan(SessionType.FULL, emptyList(), blocks.toList(), listOf(Timed(Move.SLOW_WALK, 90))), emptyMap(), 1, 0)
    private fun all(tag: String) {
        val push = Block(LadderId.PUSH, Move.CHAIR_PUSHUP, 12, 3); val w = Block(LadderId.ROW, Move.PRONE_W, 8, 3); val split = Block(LadderId.SQUAT, Move.BULGARIAN_SQUAT, 12, 1)
        run(push, w).let { r -> r.tick(5f); shot("$tag-1ready", r); r.until { r.moment(r.step as Step.Work).rep == 10 }; r.tick(2.4f); shot("$tag-2going", r); shot("$tag-2going-dark", r, true); r.until { r.moment(r.step as Step.Work).phase == Phase.OVER }; shot("$tag-3over", r); r.until { r.step is Step.Rest }; r.tick(3f); shot("$tag-4rest", r) }
        run(push, w).let { r -> r.until { r.moment(r.step as Step.Work).rep == 7 }; r.paused = true; shot("$tag-5pause", r); r.paused = false; r.endHere(); shot("$tag-6early", r) }
        run(split, w).let { r -> r.until { r.moment(r.step as Step.Work).phase == Phase.TURN }; shot("$tag-7turn", r); r.until { r.step is Step.Rate }; shot("$tag-8rate", r) }
        run(split).let { r -> r.until { r.step is Step.Hold }; shot("$tag-9hold", r); r.until { r.asking }; shot("$tag-A-late", r) }
    }
    @Test @Config(qualifiers = "ko-rKR-w411dp-h866dp-port-420dpi") fun phone() = all("p")
    @Test @Config(qualifiers = "ko-rKR-w360dp-h616dp-port-320dpi") fun small() = all("s")
    @Test @Config(qualifiers = "ko-rKR-w866dp-h363dp-land-420dpi") fun wide() = all("w")
    @Test @Config(qualifiers = "ko-rKR-w411dp-h866dp-port-420dpi") fun bigFont() { RuntimeEnvironment.setFontScale(1.5f); all("f") }
}
