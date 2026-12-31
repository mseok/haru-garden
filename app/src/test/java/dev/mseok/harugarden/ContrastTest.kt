package dev.mseok.harugarden

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.mseok.harugarden.ui.DarkMed
import dev.mseok.harugarden.ui.DarkSeasons
import dev.mseok.harugarden.ui.LightMed
import dev.mseok.harugarden.ui.LightSeasons
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every pair of colours that text or a mark is drawn with stays readable in every season, by day and by night. */
class ContrastTest {
    private fun ratio(a: Color, b: Color): Float { val (x, y) = listOf(a.luminance(), b.luminance()).sortedDescending(); return (x + 0.05f) / (y + 0.05f) }
    private fun check(name: String, least: Float, a: Color, b: Color) = assertTrue("$name ${ratio(a, b)}", ratio(a, b) >= least)

    @Test fun text() = (LightSeasons + DarkSeasons).forEachIndexed { i, c ->
        for ((name, ground) in mapOf("page" to c.page, "row" to c.row, "sunk" to c.sunk)) { check("$i ink on $name", 7f, c.ink, ground); check("$i soft on $name", 4.5f, c.inkSoft, ground) }
        check("$i leaf on row", 4.5f, c.leaf, c.row); check("$i leaf on page", 4.5f, c.leaf, c.page)
        check("$i on leaf", 4.5f, c.onLeaf, c.leaf); check("$i on soft leaf", 4.5f, c.onLeafSoft, c.leafSoft); check("$i leaf on soft leaf", 4.5f, c.leaf, c.leafSoft)
        check("$i on petal", 4.5f, c.onPetal, c.petal); check("$i on soft petal", 4.5f, c.onPetalSoft, c.petalSoft)
        check("$i petal on row", 3f, c.petal, c.row); check("$i outline on row", 3f, c.outline, c.row); check("$i outline on page", 3f, c.outline, c.page)
    }

    @Test fun medicine() = listOf(LightMed, DarkMed).forEach { m ->
        check("on button", 4.5f, m.onMed, m.med); check("on row", 7f, m.onMedSoft, m.medSoft); check("link", 4.5f, m.med, m.medSoft)
    }
}
