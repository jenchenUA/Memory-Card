package ua.jenchen.saveshelf.feature.library.media

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import kotlin.math.max
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.min

/**
 * A save drawn as its console's physical medium. Shapes are our own simplified drawings — no
 * console maker's artwork. The label carries a per-game colour and a short title until box art
 * arrives (design §9).
 */
@Composable
fun MediaIcon(kind: MediaKind, title: String, seed: String, modifier: Modifier = Modifier, artUrl: String? = null) {
    val measurer = rememberTextMeasurer()
    val color = remember(seed) { labelColor(seed) }
    val short = remember(title) { shortTitle(title) }
    // Box art replaces the coloured label once it has loaded (cached on disk by Coil).
    val painter = artUrl?.let { rememberAsyncImagePainter(it) }
    val loaded = painter?.state?.collectAsState()?.value is AsyncImagePainter.State.Success
    val l = LabelStyle(color, short, measurer, painter.takeIf { loaded })
    Canvas(modifier.aspectRatio(kind.aspect)) {
        when (kind) {
            MediaKind.CARTRIDGE_TALL -> cartridgeTall(l)
            MediaKind.CARTRIDGE_WIDE -> cartridgeWide(l)
            MediaKind.CARTRIDGE_BLACK -> cartridgeBlack(l)
            MediaKind.CARTRIDGE_POCKET -> cartridgePocket(l)
            MediaKind.CARTRIDGE_SHORT -> cartridgeShort(l)
            MediaKind.CARTRIDGE_TRAPEZOID -> cartridgeTrapezoid(l)
            MediaKind.GAME_CARD -> gameCard(l)
            MediaKind.JEWEL_CASE -> jewelCase(l)
            MediaKind.DVD_CASE -> keepCase(Color(0xFF16171C), Color(0xFF2A2C33), l)
            MediaKind.DVD_CASE_WHITE -> keepCase(Color(0xFFE9ECF1), Color(0xFFC9CED6), l)
            MediaKind.DVD_CASE_BLUE -> keepCase(Color(0xFF1E9BD7), Color(0xFF137AB0), l)
            MediaKind.MINI_DISC -> miniDisc(l)
            MediaKind.UMD -> umd(l)
            MediaKind.GENERIC -> generic(l)
        }
    }
}

/** What goes on a medium's label: box art when loaded, else a colour and a short title. */
private class LabelStyle(val color: Color, val text: String, val measurer: TextMeasurer, val art: Painter?)

/** Stable, pleasant colour per game: hue from the key, fixed saturation/value. */
internal fun labelColor(seed: String): Color {
    val hue = (abs(seed.hashCode()) % 360).toFloat()
    return Color.hsv(hue, 0.55f, 0.85f)
}

/** "The Legend of Zelda - Oracle of Ages" → "Oracle of Ages"; long single words are cut. */
internal fun shortTitle(title: String): String {
    val main = title.substringAfterLast(" - ", title).trim()
    return if (main.length <= 18) main else main.take(17).trimEnd() + "…"
}

// --- shared helpers ---

private fun DrawScope.body(rect: Rect, base: Color, radius: Float, path: Path? = null) {
    val shade = Brush.verticalGradient(
        listOf(lerp(base, Color.White, 0.18f), base, lerp(base, Color.Black, 0.28f)),
        startY = rect.top, endY = rect.bottom,
    )
    if (path != null) {
        drawPath(path, shade)
        drawPath(path, Color.White.copy(alpha = 0.18f), style = Stroke(width = size.minDimension * 0.012f))
    } else {
        drawRoundRect(shade, rect.topLeft, rect.size, CornerRadius(radius))
        drawRoundRect(Color.White.copy(alpha = 0.18f), rect.topLeft, rect.size, CornerRadius(radius), style = Stroke(size.minDimension * 0.012f))
    }
}

private fun DrawScope.label(rect: Rect, l: LabelStyle, radius: Float = rect.minDimension * 0.08f) {
    l.art?.let { art(rect, it, radius); return }
    val color = l.color
    val text = l.text
    val measurer = l.measurer
    drawRoundRect(
        Brush.verticalGradient(listOf(lerp(color, Color.White, 0.25f), color, lerp(color, Color.Black, 0.2f)), rect.top, rect.bottom),
        rect.topLeft, rect.size, CornerRadius(radius),
    )
    val ink = if (color.luminance() > 0.45f) Color(0xE6101015) else Color(0xF2FFFFFF)
    val maxWidth = (rect.width * 0.88f).toInt().coerceAtLeast(1)
    // Shrink until the longest word fits on one line, so words never break in the middle.
    val longestWord = text.split(' ').maxByOrNull { it.length }.orEmpty()
    var fontSize = (rect.height * 0.22f).coerceIn(6f, 64f)
    repeat(6) {
        val word = measurer.measure(longestWord, TextStyle(fontSize = (fontSize / density).sp, fontWeight = FontWeight.Bold), maxLines = 1)
        if (word.size.width <= maxWidth) return@repeat
        fontSize *= 0.85f
    }
    val layout = measurer.measure(
        text,
        style = TextStyle(color = ink, fontSize = (fontSize / density).sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
        maxLines = 3,
        constraints = Constraints.fixedWidth(maxWidth),
    )
    if (layout.size.height <= rect.height) {
        drawText(layout, topLeft = Offset(rect.center.x - layout.size.width / 2f, rect.center.y - layout.size.height / 2f))
    }
}

private fun DrawScope.ridges(x0: Float, x1: Float, y0: Float, count: Int, gap: Float, color: Color) {
    repeat(count) { i -> drawLine(color, Offset(x0, y0 + i * gap), Offset(x1, y0 + i * gap), strokeWidth = gap * 0.35f) }
}

private fun lerp(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, a.alpha,
)

private fun DrawScope.disc(center: Offset, radius: Float, label: Color?) {
    drawCircle(
        Brush.sweepGradient(listOf(Color(0xFFD9DDE4), Color(0xFF9EA6B3), Color(0xFFE8ECF2), Color(0xFFB8C6D9), Color(0xFFD9DDE4)), center),
        radius, center,
    )
    if (label != null) drawCircle(label.copy(alpha = 0.85f), radius * 0.62f, center)
    drawCircle(Color(0xFFBFC6D1), radius * 0.28f, center)
    drawCircle(Color(0xFF0B0E1A), radius * 0.12f, center)
}

/** Box art filling [rect] (rounded), cropped to keep the top of the cover where titles usually are. */
private fun DrawScope.art(rect: Rect, painter: Painter, radius: Float) {
    clipPath(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(rect, CornerRadius(radius))) }) {
        drawArtCropped(rect, painter)
    }
    drawRoundRect(Color.White.copy(alpha = 0.12f), rect.topLeft, rect.size, CornerRadius(radius), style = Stroke(rect.minDimension * 0.02f))
}

private fun DrawScope.drawArtCropped(rect: Rect, painter: Painter, verticalAnchor: Float = 0.2f) {
    val src = painter.intrinsicSize
    if (!src.isSpecified || src.width <= 0f || src.height <= 0f) return
    // A much wider cover (a logo banner) is fitted whole on a dark backing instead of losing its
    // sides; covers close to the label's shape fill it.
    val fit = src.width / src.height > (rect.width / rect.height) * 1.25f
    if (fit) drawRect(Color(0xFF101423), rect.topLeft, rect.size)
    val scale = if (fit) rect.width / src.width else max(rect.width / src.width, rect.height / src.height)
    val w = src.width * scale
    val h = src.height * scale
    // 0.2 keeps more of a cover's top (where titles usually are); 0.5 is centred.
    val top = rect.top - (h - rect.height) * verticalAnchor
    translate(rect.center.x - w / 2f, top) { with(painter) { draw(Size(w, h)) } }
}

// --- media ---

private fun DrawScope.cartridgeTall(l: LabelStyle) {
    val w = size.width; val h = size.height
    body(Rect(0f, 0f, w, h), Color(0xFF8E8F95), w * 0.05f)
    ridges(w * 0.08f, w * 0.92f, h * 0.05f, 6, h * 0.028f, Color(0x55000000))
    label(Rect(w * 0.12f, h * 0.26f, w * 0.88f, h * 0.84f), l)
    drawRect(Color(0xFF2C2D31), Offset(0f, h * 0.93f), Size(w, h * 0.07f))
}

private fun DrawScope.cartridgeWide(l: LabelStyle) {
    val w = size.width; val h = size.height
    body(Rect(0f, 0f, w, h), Color(0xFFC6C7CC), w * 0.06f)
    // Side grips.
    listOf(w * 0.04f, w * 0.85f).forEach { x -> ridges(x, x + w * 0.11f, h * 0.2f, 7, h * 0.08f, Color(0x40000000)) }
    // A square label between the grips: SNES covers are fetched square, so they fit whole.
    val side = h * 0.66f
    label(Rect((w - side) / 2f, h * 0.08f, (w + side) / 2f, h * 0.08f + side), l)
    drawRoundRect(Color(0xFF8B8C92), Offset(w * 0.3f, h * 0.8f), Size(w * 0.4f, h * 0.1f), CornerRadius(h * 0.03f))
}

private fun DrawScope.cartridgeBlack(l: LabelStyle) {
    val w = size.width; val h = size.height
    body(Rect(0f, 0f, w, h), Color(0xFF222328), w * 0.05f)
    label(Rect(w * 0.08f, h * 0.06f, w * 0.92f, h * 0.62f), l)
    ridges(w * 0.15f, w * 0.85f, h * 0.72f, 5, h * 0.045f, Color(0x33FFFFFF))
}

private fun DrawScope.cartridgePocket(l: LabelStyle) {
    val w = size.width; val h = size.height
    val cut = w * 0.16f
    val path = Path().apply {
        moveTo(w * 0.06f, 0f); lineTo(w - cut, 0f); lineTo(w, cut)
        lineTo(w, h * 0.94f); quadraticTo(w, h, w * 0.94f, h)
        lineTo(w * 0.06f, h); quadraticTo(0f, h, 0f, h * 0.94f)
        lineTo(0f, h * 0.06f); quadraticTo(0f, 0f, w * 0.06f, 0f); close()
    }
    body(Rect(0f, 0f, w, h), Color(0xFFBCBDC2), 0f, path)
    drawLine(Color(0x40000000), Offset(w * 0.08f, h * 0.12f), Offset(w * 0.78f, h * 0.12f), strokeWidth = h * 0.012f)
    label(Rect(w * 0.12f, h * 0.2f, w * 0.88f, h * 0.78f), l)
    drawPath(Path().apply { moveTo(w * 0.42f, h * 0.84f); lineTo(w * 0.58f, h * 0.84f); lineTo(w * 0.5f, h * 0.92f); close() }, Color(0x55000000))
}

private fun DrawScope.cartridgeShort(l: LabelStyle) {
    val w = size.width; val h = size.height
    val path = Path().apply {
        moveTo(0f, h * 0.3f); quadraticTo(0f, 0f, w * 0.18f, 0f); lineTo(w * 0.82f, 0f); quadraticTo(w, 0f, w, h * 0.3f)
        lineTo(w, h); lineTo(0f, h); close()
    }
    body(Rect(0f, 0f, w, h), Color(0xFF5C5E66), 0f, path)
    label(Rect(w * 0.1f, h * 0.12f, w * 0.9f, h * 0.74f), l)
    repeat(10) { i -> drawRect(Color(0xFFC9A44A), Offset(w * (0.14f + i * 0.075f), h * 0.84f), Size(w * 0.04f, h * 0.12f)) }
}

private fun DrawScope.cartridgeTrapezoid(l: LabelStyle) {
    val w = size.width; val h = size.height
    val path = Path().apply {
        moveTo(w * 0.12f, 0f); lineTo(w * 0.88f, 0f); lineTo(w, h * 0.32f); lineTo(w, h); lineTo(0f, h); lineTo(0f, h * 0.32f); close()
    }
    body(Rect(0f, 0f, w, h), Color(0xFF7B7C82), 0f, path)
    ridges(w * 0.2f, w * 0.8f, h * 0.06f, 4, h * 0.05f, Color(0x40000000))
    label(Rect(w * 0.14f, h * 0.34f, w * 0.86f, h * 0.9f), l)
}

private fun DrawScope.gameCard(l: LabelStyle) {
    val w = size.width; val h = size.height
    val cut = w * 0.14f
    val path = Path().apply {
        moveTo(0f, 0f); lineTo(w - cut, 0f); lineTo(w, cut); lineTo(w, h); lineTo(0f, h); close()
    }
    body(Rect(0f, 0f, w, h), Color(0xFF2B2C32), 0f, path)
    label(Rect(w * 0.1f, h * 0.1f, w * 0.88f, h * 0.68f), l)
    repeat(8) { i -> drawRect(Color(0xFFC9A44A), Offset(w * (0.12f + i * 0.098f), h * 0.8f), Size(w * 0.05f, h * 0.14f)) }
}

private fun DrawScope.jewelCase(l: LabelStyle) {
    val w = size.width; val h = size.height
    disc(Offset(w * 0.58f, h * 0.5f), min(w, h) * 0.42f, null)
    drawRoundRect(Color(0x55DCE3EE), Offset.Zero, size, CornerRadius(w * 0.03f))
    drawRect(Color(0xCC1C1F27), Offset.Zero, Size(w * 0.1f, h))
    label(Rect(w * 0.14f, h * 0.06f, w * 0.95f, h * 0.94f), l, radius = 0f)
    drawRoundRect(Color.White.copy(alpha = 0.35f), Offset.Zero, size, CornerRadius(w * 0.03f), style = Stroke(w * 0.015f))
    // Glare.
    drawPath(Path().apply { moveTo(w * 0.55f, 0f); lineTo(w * 0.75f, 0f); lineTo(w * 0.35f, h); lineTo(w * 0.15f, h); close() }, Color.White.copy(alpha = 0.08f))
}

private fun DrawScope.keepCase(case: Color, spine: Color, l: LabelStyle) {
    val w = size.width; val h = size.height
    body(Rect(0f, 0f, w, h), case, w * 0.06f)
    drawRect(spine, Offset(0f, 0f), Size(w * 0.08f, h))
    label(Rect(w * 0.13f, h * 0.04f, w * 0.95f, h * 0.96f), l, radius = w * 0.02f)
    drawPath(Path().apply { moveTo(w * 0.6f, 0f); lineTo(w * 0.8f, 0f); lineTo(w * 0.4f, h); lineTo(w * 0.2f, h); close() }, Color.White.copy(alpha = 0.07f))
}

private fun DrawScope.miniDisc(l: LabelStyle) {
    val center = Offset(size.width / 2, size.height / 2)
    val r = size.minDimension * 0.48f
    disc(center, r, l.color)
    l.art?.let { art ->
        // Printed disc: the cover fills the disc up to a thin silver rim, centred (no top bias).
        val printed = r * 0.94f
        clipPath(Path().apply { addOval(Rect(center, printed)) }) { drawArtCropped(Rect(center, printed), art, verticalAnchor = 0.5f) }
        // Sheen over the print, then the clear hub and the hole.
        drawCircle(
            Brush.sweepGradient(listOf(Color.White.copy(alpha = 0.0f), Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.0f), Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.0f)), center),
            printed, center,
        )
        drawCircle(Color(0xFFD5DAE2).copy(alpha = 0.9f), r * 0.24f, center)
        drawCircle(Color(0xFF9EA6B3), r * 0.24f, center, style = Stroke(r * 0.02f))
        drawCircle(Color(0xFF0B0E1A), r * 0.11f, center)
        return
    }
    // Title on the label ring.
    label(Rect(center.x - r * 0.78f, center.y - r * 0.74f, center.x + r * 0.78f, center.y - r * 0.2f), l)
}

private fun DrawScope.umd(l: LabelStyle) {
    val w = size.width; val h = size.height
    val path = Path().apply {
        moveTo(0f, h * 0.45f); arcTo(Rect(0f, 0f, w, h * 0.9f), 180f, 180f, false)
        lineTo(w, h * 0.92f); quadraticTo(w, h, w * 0.92f, h); lineTo(w * 0.08f, h); quadraticTo(0f, h, 0f, h * 0.92f); close()
    }
    body(Rect(0f, 0f, w, h), Color(0xFF2E323C), 0f, path)
    disc(Offset(w * 0.5f, h * 0.42f), w * 0.34f, null)
    drawPath(path, Color(0x44101524))
    label(Rect(w * 0.1f, h * 0.62f, w * 0.9f, h * 0.94f), l)
}

private fun DrawScope.generic(l: LabelStyle) {
    val w = size.width; val h = size.height
    body(Rect(0f, 0f, w, h), Color(0xFF3A4152), w * 0.12f)
    label(Rect(w * 0.12f, h * 0.18f, w * 0.88f, h * 0.82f), l)
}
