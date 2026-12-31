package app.darkio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOMotion
import app.darkio.ui.theme.DarkIOShadow
import app.darkio.ui.theme.DarkIOSize
import java.io.File
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Test

class TokensTest {
    private val json = File("../docs/tokens.json").takeIf { it.exists() } ?: File("docs/tokens.json")

    private val kotlinColors = mapOf(
        "bg" to DarkIOColors.Bg, "surface" to DarkIOColors.Surface, "surface-glass" to DarkIOColors.SurfaceGlass,
        "scrim-top" to DarkIOColors.ScrimTop, "scrim-mid" to DarkIOColors.ScrimMid, "scrim-bottom" to DarkIOColors.ScrimBottom, "scrim-sheet" to DarkIOColors.ScrimSheet,
        "line" to DarkIOColors.Line, "line-strong" to DarkIOColors.LineStrong,
        "ink" to DarkIOColors.Ink, "ink-soft" to DarkIOColors.InkSoft, "ink-muted" to DarkIOColors.InkMuted,
        "accent" to DarkIOColors.AccentLime, "pastel-coral" to DarkIOColors.Coral, "pastel-lilac" to DarkIOColors.Lilac,
        "pastel-sun" to DarkIOColors.Sun, "pastel-mint" to DarkIOColors.Mint, "pastel-sky" to DarkIOColors.Sky,
        "positive" to DarkIOColors.Positive, "danger" to DarkIOColors.Danger,
    )

    @Test
    fun everyColorTokenMatchesDarkIOColors() {
        val tokens = Regex(""""name":\s*"([a-z-]+)",\s*"value":\s*"([^"]+)"""")
            .findAll(json.readText()).associate { it.groupValues[1] to it.groupValues[2] }
            .filterKeys { it in kotlinColors }
        assertEquals(kotlinColors.keys, tokens.keys)
        tokens.forEach { (name, value) ->
            val resolved = Regex("""\{(.+)}""").matchEntire(value)?.let { tokens.getValue(it.groupValues[1]) } ?: value
            assertEquals(name, parse(resolved).toArgb(), kotlinColors.getValue(name).toArgb())
        }
    }

    @Test
    fun typewriterAndCursorTokensMatch() {
        val tokens = Regex(""""name":\s*"([a-z-]+)",\s*"value":\s*"([^"]+)"""")
            .findAll(json.readText()).associate { it.groupValues[1] to it.groupValues[2] }

        assertEquals("16ms", tokens["typewriter-char-ms"])
        assertEquals("1500ms", tokens["typewriter-max-ms"])
        assertEquals("530ms", tokens["typewriter-blink-ms"])
        assertEquals("7px", tokens["cursor-width"])
        assertEquals("15px", tokens["cursor-height"])

        assertEquals(16L, DarkIOMotion.TypewriterCharMs)
        assertEquals(1500L, DarkIOMotion.TypewriterMaxMs)
        assertEquals(530L, DarkIOMotion.TypewriterBlinkMs)
        assertEquals(7.dp, DarkIOSize.CursorWidth)
        assertEquals(15.dp, DarkIOSize.CursorHeight)
    }

    @Test
    fun textShadowTokensMatch() {
        val tokens = Regex(""""name":\s*"([a-z-]+)",\s*"value":\s*"([^"]+)"""")
            .findAll(json.readText()).associate { it.groupValues[1] to it.groupValues[2] }
        val shadow = DarkIOShadow.Text
        assertEquals(parse(tokens.getValue("text-shadow-color")).toArgb(), shadow.color.toArgb())
        assertEquals(tokens.getValue("text-shadow-offset-y"), "${shadow.offset.y.roundToInt()}px")
        assertEquals(tokens.getValue("text-shadow-blur"), "${shadow.blurRadius.roundToInt()}px")
    }

    @Test
    fun gridTokensMatch() {
        val tokens = Regex(""""name":\s*"([a-z-]+)",\s*"value":\s*"([^"]+)"""")
            .findAll(json.readText()).associate { it.groupValues[1] to it.groupValues[2] }

        assertEquals("8px", tokens["grid-cell-size"])
        assertEquals("2px", tokens["grid-cell-gap"])
        assertEquals("4px", tokens["grid-dot-size"])
        assertEquals("2px", tokens["grid-dash"])

        assertEquals(8.dp, DarkIOSize.GridCellSize)
        assertEquals(2.dp, DarkIOSize.GridCellGap)
        assertEquals(4.dp, DarkIOSize.GridDotSize)
        assertEquals(2.dp, DarkIOSize.GridDash)
    }

    @Test
    fun fractionsMatchTokens() {
        val tokens = Regex(""""name":\s*"([a-z-]+)",\s*"value":\s*"([^"]+)"""")
            .findAll(json.readText()).associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals(tokens.getValue("drawer-max-fraction").toFloat(), DarkIOSize.DrawerMaxFraction, 0.0001f)
        assertEquals(tokens.getValue("media-controls-fraction").toFloat(), DarkIOSize.MediaControlsFraction, 0.0001f)
    }

    @Test
    fun touchAndPageDotTokensMatch() {
        val tokens = Regex(""""name":\s*"([a-z-]+)",\s*"value":\s*"([^"]+)"""")
            .findAll(json.readText()).associate { it.groupValues[1] to it.groupValues[2] }

        assertEquals("44px", tokens["touch-min"])
        assertEquals("48px", tokens["touch-target"])
        assertEquals("6px", tokens["page-dot"])
        assertEquals("20px", tokens["page-dot-active-width"])
        assertEquals("44px", tokens["page-dot-hit-height"])

        assertEquals(44.dp, DarkIOSize.TouchMin)
        assertEquals(48.dp, DarkIOSize.TouchTarget)
        assertEquals(6.dp, DarkIOSize.PageDot)
        assertEquals(20.dp, DarkIOSize.PageDotActiveWidth)
        assertEquals(44.dp, DarkIOSize.PageDotHitHeight)
    }

    private fun parse(v: String): Color =
        if (v.startsWith("#")) Color(0xFF000000 or v.drop(1).toLong(16))
        else v.substringAfter("(").substringBefore(")").split(",").map { it.trim() }.let { (r, g, b, a) ->
            Color(r.toInt(), g.toInt(), b.toInt(), (a.toFloat() * 255).roundToInt())
        }
}
