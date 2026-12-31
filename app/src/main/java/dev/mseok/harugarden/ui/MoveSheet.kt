package dev.mseok.harugarden.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.mseok.harugarden.R
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Session
import dev.mseok.harugarden.workout.Beat
import dev.mseok.harugarden.workout.Move
import dev.mseok.harugarden.workout.RepUnit
import dev.mseok.harugarden.workout.SetLog
import dev.mseok.harugarden.workout.drawMove
import dev.mseok.harugarden.workout.poseAt

/** The colours of a figure on a page of [ground]: its body, the things around it, and what is working. */
private class FigureColors(val ink: Color, val soft: Color, val accent: Color)

@Composable
private fun figureColors(ground: Color): FigureColors = gardenColors.let { FigureColors(it.ink, lerp(it.outline, ground, 0.3f), it.petal) }

/**
 * The figure doing [move]. [beat] is read while drawing and never while composing, so a moving figure composes
 * nothing again. The circle behind it is the breath: it grows with the air coming in and shrinks as it goes out.
 */
@Composable
fun Figure(move: Move, modifier: Modifier = Modifier, ground: Color = gardenColors.page, disc: Color = Color.Transparent, flip: Boolean = false, beat: () -> Beat) {
    val colors = figureColors(ground)
    Canvas(modifier.graphicsLayer().semantics { contentDescription = "${move.label} 동작 그림" }) {
        val now = beat()
        if (disc.alpha > 0f) drawCircle(disc, minOf(size.width, size.height) / 2 * (0.84f + 0.16f * (now.air ?: 0.5f)))
        scale(if (flip) -1f else 1f, 1f) { drawMove(move, now.phase, colors.ink, colors.soft, colors.accent) }
    }
}

/** The figure as a still picture for lists. It is painted once and then only moved about, however far the list is scrolled. */
@Composable
fun FigurePicture(move: Move, modifier: Modifier = Modifier, ground: Color = gardenColors.row) {
    val colors = figureColors(ground)
    Canvas(modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) { drawMove(move, 0.85f, colors.ink, colors.soft, colors.accent) }
}

/** The picture at the start of a row. Large text needs the room more. */
@Composable
fun RowFigure(move: Move, ground: Color = gardenColors.row) =
    FigurePicture(move, Modifier.width(if (LocalDensity.current.fontScale >= 1.3f) 56.dp else 84.dp).aspectRatio(4f / 3f), ground)

/** Follows a clock, but composes its reader again only when the value itself changes. */
@Composable
fun <T> clocked(vararg keys: Any?, read: () -> T): T = remember(*keys) { derivedStateOf(read) }.value

fun amount(target: Int, unit: RepUnit) = if (unit == RepUnit.PER_SIDE) "한쪽 ${target}회씩" else "$target${unit.label}"

/** "8, 8, 7회" */
fun SetLog.counts(): String = (if (move.unit == RepUnit.PER_SIDE) "한쪽 " else "") + reps.joinToString(", ") + if (move.unit == RepUnit.BREATH) "호흡" else "회"

/** The last time [move] was done: something real to compare with. */
fun Garden.lastTime(move: Move): Pair<Session, SetLog>? = sessions.asReversed().firstNotNullOfOrNull { s -> s.sets.find { it.move == move }?.let { s to it } }

private fun Context.openVideo(move: Move) {
    val query = Uri.encode("${move.search} 자세")
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$query"))) }
}

/** One movement close up: how it goes, how to breathe with it, what to keep in mind, and how it went the last time. */
@Composable
fun MoveSheet(move: Move, garden: Garden, support: String?, onDismiss: () -> Unit, action: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null) = Sheet(onDismiss) { close ->
    val context = LocalContext.current
    val still = rememberStill()
    val seconds = remember(move) { mutableFloatStateOf(0f) }
    LaunchedEffect(move, still) {
        if (still) return@LaunchedEffect
        val from = withInfiniteAnimationFrameMillis { it }
        while (true) withInfiniteAnimationFrameMillis { seconds.floatValue = (it - from) / 1000f }
    }
    SheetTitle(move.label, support = support)
    Column(Modifier.fillMaxWidth().background(gardenColors.row, RoundedCornerShape(22.dp)).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Figure(move, Modifier.fillMaxWidth().height(220.dp), gardenColors.row, if (still) Color.Transparent else gardenColors.leafSoft) { if (still) Beat(0.85f, "") else poseAt(move, seconds.floatValue) }
        val cue = clocked(move) { poseAt(move, seconds.floatValue).cue }
        Text(if (still) "${move.lower}, ${move.lift}" else cue, Modifier.padding(top = 10.dp, bottom = 4.dp), gardenColors.leaf, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    }
    Text(move.cue, Modifier.padding(horizontal = 6.dp, vertical = 14.dp), style = MaterialTheme.typography.bodyLarge)
    garden.lastTime(move)?.let { (session, log) ->
        Hint("지난번 ${shortDate(session.day)}에는 ${log.counts()} 했어요." + (log.rating?.let { " ${it.label}." } ?: ""), Modifier.padding(bottom = 14.dp))
    }
    ListRow("자세 영상 찾아보기", support = "유튜브가 열려요", minHeight = 60.dp, onClick = { context.openVideo(move) }, leading = { Icon(painterResource(R.drawable.ic_video), null, Modifier.size(28.dp), gardenColors.leaf) })
    if (action != null) { Spacer(Modifier.height(16.dp)); action(close) }
}
