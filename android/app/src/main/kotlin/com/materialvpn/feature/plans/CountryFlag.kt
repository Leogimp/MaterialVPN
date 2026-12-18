package com.materialvpn.feature.plans

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp

private val FLAG_WHITE = Color(0xFFFFFFFF)
private val FLAG_BLACK = Color(0xFF141414)
private val FLAG_US_RED = Color(0xFFC8102E)
private val FLAG_US_BLUE = Color(0xFF23386B)
private val FLAG_GB_BLUE = Color(0xFF012169)
private val FLAG_GB_RED = Color(0xFFC8102E)
private val FLAG_DE_RED = Color(0xFFDD0000)
private val FLAG_DE_GOLD = Color(0xFFFFCE00)
private val FLAG_FR_BLUE = Color(0xFF0055A4)
private val FLAG_FR_RED = Color(0xFFEF4135)
private val FLAG_NL_RED = Color(0xFFAE1C28)
private val FLAG_NL_BLUE = Color(0xFF21468B)
private val FLAG_PL_RED = Color(0xFFDC143C)
private val FLAG_SE_BLUE = Color(0xFF006AA7)
private val FLAG_SE_YELLOW = Color(0xFFFECB00)
private val FLAG_JP_RED = Color(0xFFBC002D)
private val FLAG_SG_RED = Color(0xFFED2939)
private val FLAG_CA_RED = Color(0xFFD80621)
private val FLAG_KR_RED = Color(0xFFCD2E3A)
private val FLAG_KR_BLUE = Color(0xFF0047A0)
private val FLAG_CH_RED = Color(0xFFD52B1E)
private val FLAG_ES_RED = Color(0xFFAA151B)
private val FLAG_ES_YELLOW = Color(0xFFF1BF00)
private val FLAG_IT_GREEN = Color(0xFF009246)
private val FLAG_IT_RED = Color(0xFFCE2B37)
private val FLAG_BR_GREEN = Color(0xFF009B3A)
private val FLAG_BR_YELLOW = Color(0xFFFEDF00)
private val FLAG_BR_BLUE = Color(0xFF002776)
private val FLAG_TR_RED = Color(0xFFE30A17)
private val FLAG_UA_BLUE = Color(0xFF005BBB)
private val FLAG_UA_YELLOW = Color(0xFFFFD500)
private val FLAG_IN_ORANGE = Color(0xFFFF9933)
private val FLAG_IN_GREEN = Color(0xFF138808)
private val FLAG_IN_NAVY = Color(0xFF000080)
private val FLAG_FI_BLUE = Color(0xFF003580)
private val FLAG_FALLBACK = Color(0xFF49454F)

/**
 * A tiny vector flag painted from a two-letter ISO country code, mirroring the
 * Windows client's `CountryFlag` control (Windows has no flag emoji glyphs, so
 * both platforms share the same simplified compositions: stripes, crosses,
 * discs). A hairline border keeps light flags visible on dark surfaces.
 */
@Composable
fun CountryFlag(
    code: String,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier =
            modifier
                .requiredWidth(20.dp)
                .aspectRatio(20f / 14f)
                .clip(RoundedCornerShape(3.dp)),
    ) {
        val size = size.takeIf { it.width > 0f && it.height > 0f } ?: Size(1f, 1f)
        when (code.uppercase()) {
            "US" -> us(size)
            "GB" -> gb(size)
            "AU" -> au(size)
            "DE" -> rows(size, listOf(FLAG_BLACK, FLAG_DE_RED, FLAG_DE_GOLD))
            "FR" -> cols(size, listOf(FLAG_FR_BLUE, FLAG_WHITE, FLAG_FR_RED))
            "IT" -> cols(size, listOf(FLAG_IT_GREEN, FLAG_WHITE, FLAG_IT_RED))
            "NL" -> rows(size, listOf(FLAG_NL_RED, FLAG_WHITE, FLAG_NL_BLUE))
            "PL" -> rows(size, listOf(FLAG_WHITE, FLAG_PL_RED))
            "UA" -> rows(size, listOf(FLAG_UA_BLUE, FLAG_UA_YELLOW))
            "SE" -> cross(size, FLAG_SE_BLUE, FLAG_SE_YELLOW)
            "FI" -> cross(size, FLAG_WHITE, FLAG_FI_BLUE)
            "JP" -> jp(size)
            "SG" -> sg(size)
            "CA" -> ca(size)
            "KR" -> kr(size)
            "CH" -> ch(size)
            "ES" -> es(size)
            "BR" -> br(size)
            "TR" -> tr(size)
            "IN" -> ind(size)
            else -> drawRect(FLAG_FALLBACK)
        }
        // hairline border so light flags (JP, PL, FI…) stay visible on dark surfaces
        drawRect(
            color = Color(0x40000000),
            topLeft = Offset(0.5f, 0.5f),
            size = Size(size.width - 1f, size.height - 1f),
            style = Stroke(width = 1f),
        )
    }
}

// ----- composition helpers -----

private fun DrawScope.rows(
    size: Size,
    bands: List<Color>,
) {
    val bandHeight = size.height / bands.size
    bands.forEachIndexed { index, color ->
        drawRect(color, topLeft = Offset(0f, index * bandHeight), size = Size(size.width, bandHeight + 0.5f))
    }
}

private fun DrawScope.cols(
    size: Size,
    bands: List<Color>,
) {
    val bandWidth = size.width / bands.size
    bands.forEachIndexed { index, color ->
        drawRect(color, topLeft = Offset(index * bandWidth, 0f), size = Size(bandWidth + 0.5f, size.height))
    }
}

private fun DrawScope.disc(
    color: Color,
    cx: Float,
    cy: Float,
    radius: Float,
) {
    drawCircle(color, radius = radius, center = Offset(cx, cy))
}

private fun DrawScope.poly(
    color: Color,
    points: List<Offset>,
) {
    val path = Path()
    path.moveTo(points[0].x, points[0].y)
    points.drop(1).forEach { path.lineTo(it.x, it.y) }
    path.close()
    drawPath(path, color)
}

/** Nordic cross (Sweden / Finland): offset vertical bar + centered horizontal bar. */
private fun DrawScope.cross(
    size: Size,
    base: Color,
    crossColor: Color,
) {
    drawRect(base, size = size)
    drawRect(crossColor, topLeft = Offset(size.width * 0.28f, 0f), size = Size(size.width * 0.17f, size.height))
    drawRect(crossColor, topLeft = Offset(0f, size.height * 0.40f), size = Size(size.width, size.height * 0.20f))
}

// ----- individual flags -----

private fun DrawScope.us(size: Size) {
    drawRect(FLAG_WHITE, size = size)
    val stripe = size.height / 13f
    var index = 0
    while (index < 13) {
        drawRect(FLAG_US_RED, topLeft = Offset(0f, index * stripe), size = Size(size.width, stripe + 0.5f))
        index += 2
    }
    drawRect(FLAG_US_BLUE, topLeft = Offset(0f, 0f), size = Size(size.width * 0.42f, size.height * 7f / 13f))
}

private fun DrawScope.gb(size: Size) {
    drawRect(FLAG_GB_BLUE, size = size)
    // white diagonals then red diagonals, then the white and red crosses
    listOf(
        size.height * 0.28f to FLAG_WHITE,
        size.height * 0.11f to FLAG_GB_RED,
    ).forEach { (width, color) ->
        drawLine(color, start = Offset(0f, 0f), end = Offset(size.width, size.height), strokeWidth = width)
        drawLine(color, start = Offset(size.width, 0f), end = Offset(0f, size.height), strokeWidth = width)
    }
    drawRect(
        FLAG_WHITE,
        topLeft = Offset(size.width / 2 - size.width * 0.17f, 0f),
        size = Size(size.width * 0.34f, size.height),
    )
    drawRect(
        FLAG_WHITE,
        topLeft = Offset(0f, size.height / 2 - size.height * 0.27f),
        size =
            Size(
                size.width,
                size.height * 0.54f,
            ),
    )
    drawRect(
        FLAG_GB_RED,
        topLeft = Offset(size.width / 2 - size.width * 0.09f, 0f),
        size = Size(size.width * 0.18f, size.height),
    )
    drawRect(
        FLAG_GB_RED,
        topLeft = Offset(0f, size.height / 2 - size.height * 0.15f),
        size =
            Size(
                size.width,
                size.height * 0.30f,
            ),
    )
}

private fun DrawScope.au(size: Size) {
    drawRect(FLAG_GB_BLUE, size = size)
    // simplified canton: white cross
    drawRect(FLAG_WHITE, topLeft = Offset(size.width * 0.22f, 0f), size = Size(size.width * 0.07f, size.height * 0.5f))
    drawRect(FLAG_WHITE, topLeft = Offset(0f, size.height * 0.22f), size = Size(size.width * 0.5f, size.height * 0.07f))
    drawRect(
        FLAG_GB_RED,
        topLeft = Offset(size.width * 0.245f, 0f),
        size = Size(size.width * 0.035f, size.height * 0.5f),
    )
    drawRect(
        FLAG_GB_RED,
        topLeft = Offset(0f, size.height * 0.238f),
        size =
            Size(
                size.width * 0.5f,
                size.height * 0.035f,
            ),
    )
    // stars
    disc(FLAG_WHITE, size.width * 0.78f, size.height * 0.22f, size.height * 0.07f)
    disc(FLAG_WHITE, size.width * 0.90f, size.height * 0.50f, size.height * 0.07f)
    disc(FLAG_WHITE, size.width * 0.68f, size.height * 0.55f, size.height * 0.07f)
    disc(FLAG_WHITE, size.width * 0.82f, size.height * 0.82f, size.height * 0.07f)
    disc(FLAG_WHITE, size.width * 0.25f, size.height * 0.78f, size.height * 0.10f)
}

private fun DrawScope.jp(size: Size) {
    drawRect(FLAG_WHITE, size = size)
    disc(FLAG_JP_RED, size.width / 2, size.height / 2, size.height * 0.30f)
}

private fun DrawScope.sg(size: Size) {
    drawRect(FLAG_WHITE, size = size)
    drawRect(FLAG_SG_RED, topLeft = Offset(0f, 0f), size = Size(size.width, size.height / 2))
    disc(FLAG_WHITE, size.width * 0.28f, size.height * 0.25f, size.height * 0.16f)
}

private fun DrawScope.ca(size: Size) {
    drawRect(FLAG_WHITE, size = size)
    drawRect(FLAG_CA_RED, topLeft = Offset(0f, 0f), size = Size(size.width * 0.25f, size.height))
    drawRect(FLAG_CA_RED, topLeft = Offset(size.width * 0.75f, 0f), size = Size(size.width * 0.25f, size.height))
    val cx = size.width / 2
    val cy = size.height / 2
    // simplified maple leaf as a leaf-shaped polygon
    poly(
        FLAG_CA_RED,
        listOf(
            Offset(cx - size.width * 0.10f, cy),
            Offset(cx - size.width * 0.03f, cy - size.height * 0.22f),
            Offset(cx, cy - size.height * 0.30f),
            Offset(cx + size.width * 0.03f, cy - size.height * 0.22f),
            Offset(cx + size.width * 0.10f, cy),
            Offset(cx + size.width * 0.05f, cy + size.height * 0.08f),
            Offset(cx + size.width * 0.04f, cy + size.height * 0.26f),
            Offset(cx, cy + size.height * 0.30f),
            Offset(cx - size.width * 0.04f, cy + size.height * 0.26f),
            Offset(cx - size.width * 0.05f, cy + size.height * 0.08f),
        ),
    )
}

private fun DrawScope.kr(size: Size) {
    drawRect(FLAG_WHITE, size = size)
    val center = Offset(size.width / 2, size.height / 2)
    val radius = size.height * 0.30f
    disc(FLAG_KR_RED, center.x, center.y, radius)
    // blue bottom half of the taegeuk: the disc intersected with its lower rect
    val ellipse =
        Path().apply {
            addOval(Rect(center - Offset(radius, radius), Size(radius * 2, radius * 2)))
        }
    val lowerRect =
        Rect(
            topLeft = Offset(center.x - radius, center.y),
            bottomRight = Offset(center.x + radius, center.y + radius),
        )
    clipPath(ellipse) {
        clipRect(left = lowerRect.left, top = lowerRect.top, right = lowerRect.right, bottom = lowerRect.bottom) {
            drawCircle(FLAG_KR_BLUE, radius = radius, center = center)
        }
    }
}

private fun DrawScope.ch(size: Size) {
    drawRect(FLAG_CH_RED, size = size)
    drawRect(
        FLAG_WHITE,
        topLeft = Offset(size.width / 2 - size.height * 0.10f, size.height / 2 - size.height * 0.30f),
        size = Size(size.height * 0.20f, size.height * 0.60f),
    )
    drawRect(
        FLAG_WHITE,
        topLeft = Offset(size.width / 2 - size.height * 0.30f, size.height / 2 - size.height * 0.10f),
        size = Size(size.height * 0.60f, size.height * 0.20f),
    )
}

private fun DrawScope.es(size: Size) {
    drawRect(FLAG_ES_RED, topLeft = Offset(0f, 0f), size = Size(size.width, size.height * 0.25f))
    drawRect(
        FLAG_ES_YELLOW,
        topLeft = Offset(0f, size.height * 0.25f),
        size =
            Size(
                size.width,
                size.height * 0.50f + 0.5f,
            ),
    )
    drawRect(
        FLAG_ES_RED,
        topLeft = Offset(0f, size.height * 0.75f),
        size = Size(size.width, size.height * 0.25f + 0.5f),
    )
}

private fun DrawScope.br(size: Size) {
    drawRect(FLAG_BR_GREEN, size = size)
    poly(
        FLAG_BR_YELLOW,
        listOf(
            Offset(size.width / 2, size.height * 0.12f),
            Offset(size.width * 0.88f, size.height / 2),
            Offset(size.width / 2, size.height * 0.88f),
            Offset(size.width * 0.12f, size.height / 2),
        ),
    )
    disc(FLAG_BR_BLUE, size.width / 2, size.height / 2, size.height * 0.24f)
}

private fun DrawScope.tr(size: Size) {
    drawRect(FLAG_TR_RED, size = size)
    val cy = size.height / 2
    disc(FLAG_WHITE, size.width * 0.36f, cy, size.height * 0.26f)
    disc(FLAG_TR_RED, size.width * 0.43f, cy, size.height * 0.21f)
    disc(FLAG_WHITE, size.width * 0.62f, cy, size.height * 0.07f)
}

private fun DrawScope.ind(size: Size) {
    rows(size, listOf(FLAG_IN_ORANGE, FLAG_WHITE, FLAG_IN_GREEN))
    disc(FLAG_IN_NAVY, size.width / 2, size.height / 2, size.height * 0.11f)
}
