package com.yourfinanceapp.rules.color

import kotlin.math.pow

/** Text drawn on a colored fill (BR-XCT-016). */
enum class Ink(val hex: String) { BLACK("#000000"), WHITE("#FFFFFF") }

object TextOnColor {
    /** Above this WCAG 2 relative luminance a color counts as light and takes black text (DEC-068). */
    const val LIGHT_THRESHOLD = 0.30

    private val hexColor = Regex("^#[0-9A-Fa-f]{6}$")

    fun isValidHex(hex: String): Boolean = hexColor.matches(hex)

    /** WCAG 2 relative luminance of `#RRGGBB`, from 0 (black) to 1 (white). */
    fun relativeLuminance(hex: String): Double {
        require(isValidHex(hex)) { "color must be #RRGGBB" }
        fun channel(index: Int): Double {
            val c = hex.substring(index, index + 2).toInt(16) / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(1) + 0.7152 * channel(3) + 0.0722 * channel(5)
    }

    /** Automatic rule for any color: light or pastel → black; dark or strong → white. */
    fun automaticInk(hex: String): Ink = if (relativeLuminance(hex) > LIGHT_THRESHOLD) Ink.BLACK else Ink.WHITE

    /** Palette colors use the text color chosen by design (DEC-069); any other color, the automatic rule. */
    fun inkFor(hex: String, palette: Map<String, Ink> = DefaultPalettes.textColors): Ink =
        palette[hex.uppercase()] ?: automaticInk(hex)

    fun contrastRatio(a: String, b: String): Double {
        val (high, low) = listOf(relativeLuminance(a), relativeLuminance(b)).sortedDescending()
        return (high + 0.05) / (low + 0.05)
    }
}

/**
 * Default palettes offered when choosing a color (UI-SET-005) and their chosen text colors. The feminine
 * text colors are provisional (Q-SET-002).
 */
object DefaultPalettes {
    private val W = Ink.WHITE
    private val B = Ink.BLACK

    val neutral: List<Pair<String, Ink>> = listOf(
        "#D73337" to W, "#EC6F00" to W, "#F5A400" to W, "#E7C100" to W, "#8AB700" to W,
        "#00943E" to W, "#00917D" to W, "#009BAB" to W, "#0094CE" to W, "#0065D2" to W,
        "#4449C6" to W, "#7544CD" to W, "#8C2FAF" to W, "#C72DA2" to W, "#D8488C" to W,
        "#945820" to W, "#C1A681" to B, "#576574" to W, "#2F3338" to W, "#B9BEC4" to B,
    )

    val feminine: List<Pair<String, Ink>> = listOf(
        "#FDA19A" to W, "#FFB286" to W, "#FBC77C" to B, "#F7DD7D" to B, "#C4E785" to B,
        "#8FE1A1" to B, "#85DECD" to B, "#7BD9E3" to W, "#85CFF3" to W, "#8CBAF7" to W,
        "#9DABF7" to W, "#BDA8FC" to W, "#D79DF0" to W, "#F292D3" to W, "#F6A0C1" to W,
        "#C39B81" to W, "#F8EACE" to B, "#BBC5D5" to W, "#985593" to W, "#C94F7C" to W,
    )

    val textColors: Map<String, Ink> = (neutral + feminine).toMap()
}
