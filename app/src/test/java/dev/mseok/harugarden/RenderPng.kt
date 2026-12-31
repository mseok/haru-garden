package dev.mseok.harugarden

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.io.File

/** Draws [block] to build/renders/[name].png so a drawing can be looked at without a device. */
fun renderPng(name: String, width: Int, height: Int, block: DrawScope.() -> Unit): File {
    val image = ImageBitmap(width, height)
    CanvasDrawScope().draw(Density(2f), LayoutDirection.Ltr, Canvas(image), Size(width.toFloat(), height.toFloat()), block)
    val file = File("build/renders/$name.png").apply { parentFile!!.mkdirs() }
    file.outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    return file
}
