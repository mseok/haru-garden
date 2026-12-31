package dev.mseok.harugarden.ui

import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Finished pictures, at most 16 MB of them. The ones that were not looked at for longest make room for new ones. */
val pictures = object : LruCache<Any, ImageBitmap>(16 shl 20) {
    override fun sizeOf(key: Any, value: ImageBitmap) = value.width * value.height * 4
}

/**
 * A drawing that is costly and never changes, such as a plant on a shelf. It is painted once, away from the main
 * thread, and from then on only moved. [what] has to name everything the picture depends on, except how [strong] it is shown.
 */
@Composable
fun Painted(what: Any, size: DpSize, strong: Float = 1f, paint: DrawScope.() -> Unit) {
    val density = LocalDensity.current
    val pixels = with(density) { IntSize(size.width.roundToPx(), size.height.roundToPx()) }
    val key = what to pixels
    var picture by remember(key) { mutableStateOf(pictures[key]) }
    val shown = remember(key) { Animatable(if (picture == null) 0f else 1f) }
    LaunchedEffect(key) {
        if (picture != null) return@LaunchedEffect
        picture = withContext(Dispatchers.Default) {
            ImageBitmap(pixels.width, pixels.height).also {
                CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(it), pixels.toSize(), paint)
                it.prepareToDraw()
                pictures.put(key, it)
            }
        }
        shown.animateTo(1f, tween(150))
    }
    Canvas(Modifier.size(size)) { picture?.let { drawImage(it, alpha = shown.value * strong) } }
}
