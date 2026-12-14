package br.com.butialabs.nobullsticker

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min

enum class CutTool(val icon: ImageVector, @param:StringRes val text: Int, @param:StringRes val hint: Int) {
    RECT(Ic.RECT, R.string.cut_rect, R.string.cut_hint_rect),
    LASSO(Ic.LASSO, R.string.cut_lasso, R.string.cut_hint_lasso),
    BRUSH(Ic.BRUSH, R.string.cut_brush, R.string.cut_hint_brush),
    ERASE(Ic.ERASER, R.string.cut_erase, R.string.cut_hint_erase),
}

class Adjust(val e: Editor, val layer: Long?, val original: Bitmap, from: Bitmap?) {
    /** Opaque where the picture is kept. */
    var mask: Bitmap = from?.copy(Bitmap.Config.ALPHA_8, true) ?: Cutout.emptyMask(original)
        private set
    val undo = mutableStateListOf<Bitmap>()
    val redo = mutableStateListOf<Bitmap>()
    var tool by mutableStateOf(CutTool.LASSO)
    var brush by mutableFloatStateOf(BRUSH)
    var zoom by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    var finger by mutableStateOf<Offset?>(null)
    var trace by mutableStateOf<List<Offset>>(emptyList())
    /** Changes with the mask, to trigger a redraw. */
    var looks by mutableIntStateOf(0)
    var problem by mutableStateOf<Int?>(null)
    var full by mutableStateOf(hasArea())
        private set

    private fun hasArea(): Boolean {
        val small = Bitmap.createScaledBitmap(mask, 64, 64, true)
        val a = ByteArray(small.rowBytes * small.height)
        small.copyPixelsToBuffer(java.nio.ByteBuffer.wrap(a))
        return a.any { it.toInt() != 0 }
    }

    fun changed() {
        looks++
        full = hasArea()
    }

    fun remember() {
        undo += mask.copy(Bitmap.Config.ALPHA_8, true)
        if (undo.size > 20) undo.removeAt(0)
        redo.clear()
        problem = null
    }

    fun step(forward: Boolean) {
        val (from, to) = if (forward) redo to undo else undo to redo
        val m = from.removeLastOrNull() ?: return
        to += mask
        mask = m
        changed()
    }

    fun ai() = e.app.work(R.string.cut_finding) {
        val m = Cutout.find(original)
        if (m == null) {
            problem = R.string.cut_nothing
        } else {
            remember()
            mask = m.copy(Bitmap.Config.ALPHA_8, true)
            changed()
        }
    }

    fun all() {
        remember()
        mask.eraseColor(android.graphics.Color.BLACK)
        changed()
    }

    fun stroke(a: Offset, b: Offset, width: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = width
            if (tool == CutTool.ERASE) xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
        // Some phones draw nothing for a zero-length line.
        android.graphics.Canvas(mask).drawLine(a.x, a.y, b.x + 0.01f, b.y, p)
        looks++
    }

    /** Keeps what's inside the outline. [len] is its on-screen length in dp. */
    fun keepInside(pts: List<Offset>, len: Float) {
        if (len < MIN_TRACE) {
            problem = R.string.cut_small
            return
        }
        remember()
        val path = android.graphics.Path().apply {
            fillType = android.graphics.Path.FillType.EVEN_ODD
            moveTo(pts[0].x, pts[0].y)
            pts.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
        mask.eraseColor(0)
        android.graphics.Canvas(mask).drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG))
        changed()
        if (!full) problem = R.string.cut_missed
    }

    companion object {
        const val ZOOM_MIN = 0.1f
        const val ZOOM_MAX = 9f
        const val BRUSH = 20f
        /** Shorter outlines are ignored as slips. */
        const val MIN_TRACE = 200f
        val TINT = android.graphics.Color.argb(127, 46, 95, 255)
    }
}

@Composable
fun AdjustScreen(a: Adjust) {
    BackHandler { a.e.adjust = null }
    val busy = a.e.app.busy != null
    Column(Modifier.fillMaxSize().background(Night).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ic.X, stringResource(R.string.cancel), color = Color.White) { a.e.adjust = null }
            IconButton(Ic.UNDO, stringResource(R.string.undo), on = a.undo.isNotEmpty(), color = Color.White) { a.step(false) }
            IconButton(Ic.REDO, stringResource(R.string.redo), on = a.redo.isNotEmpty(), color = Color.White) { a.step(true) }
            Spacer(Modifier.weight(1f))
            BigButton(stringResource(R.string.apply), Modifier.padding(end = 8.dp), Ic.CHECK, a.undo.isNotEmpty() && a.full && !busy) { a.e.applyCut(a) }
        }
        Text(
            stringResource(a.problem ?: a.tool.hint), Modifier.fillMaxWidth().padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
            if (a.problem != null) Orange else Pale, 14.sp, textAlign = TextAlign.Center,
        )
        CutCanvas(a, Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp))
        if (a.tool == CutTool.BRUSH || a.tool == CutTool.ERASE) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                NightSlider(stringResource(R.string.brush_size), a.brush, 4f..80f, "${a.brush.toInt()}", {}) { a.brush = it }
            }
        } else {
            Spacer(Modifier.height(48.dp))
        }
        // Landscape has no height to spare, so the button joins the tools.
        val low = LocalConfiguration.current.screenHeightDp < 480
        if (!low) BigButton(stringResource(R.string.cut_ai), Modifier.fillMaxWidth().padding(16.dp, 4.dp), Ic.WAND, !busy) { a.ai() }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (low) BigButton(stringResource(R.string.cut_ai), Modifier.padding(horizontal = 8.dp), Ic.WAND, !busy) { a.ai() }
            ToolBar(CutTool.entries.size + 1, Modifier.weight(1f)) { m ->
                CutTool.entries.take(2).forEach { t -> Tool(t.icon, stringResource(t.text), m, a.tool == t) { a.tool = t; a.problem = null } }
                Tool(Ic.FULL, stringResource(R.string.cut_full), m) { a.all() }
                CutTool.entries.drop(2).forEach { t -> Tool(t.icon, stringResource(t.text), m, a.tool == t) { a.tool = t; a.problem = null } }
            }
        }
    }
}

@Composable
private fun CutCanvas(a: Adjust, modifier: Modifier) {
    val dp = LocalDensity.current.density
    val (w, h) = a.original.width.toFloat() to a.original.height.toFloat()

    fun place(s: Size): Pair<Rect, Float> {
        val room = 16 * dp
        val k = max(0.01f, min((s.width - room * 2) / w, (s.height - room * 2) / h)) * a.zoom
        val c = Offset(s.width / 2, s.height / 2) + a.pan
        return Rect(c.x - w * k / 2, c.y - h * k / 2, c.x + w * k / 2, c.y + h * k / 2) to k
    }

    val name = stringResource(R.string.canvas)
    Canvas(
        modifier.clipToBounds().semantics { contentDescription = name }.pointerInput(a) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val full = Size(size.width.toFloat(), size.height.toFloat())
                val (r, k) = place(full)
                fun dot(p: Offset) = Offset((p.x - r.left) / k, (p.y - r.top) / k)
                val brushing = a.tool == CutTool.BRUSH || a.tool == CutTool.ERASE
                var two = false
                var begun = false
                var last = dot(down.position)
                val first = last
                val pts = arrayListOf(last)
                if (brushing) a.finger = down.position
                while (true) {
                    val ev = awaitPointerEvent()
                    val on = ev.changes.filter { it.pressed }
                    if (on.isEmpty()) break
                    if (on.size > 1) {
                        // Two fingers pan and zoom, and cancel the stroke.
                        if (!two && begun && brushing) a.step(false)
                        two = true
                        a.finger = null
                        a.trace = emptyList()
                        val f = ev.calculateZoom()
                        val mid = ev.calculateCentroid() - Offset(full.width / 2, full.height / 2)
                        val z = a.zoom * f
                        // A step that would go past the limits does nothing.
                        val g = if (z >= Adjust.ZOOM_MAX || z <= Adjust.ZOOM_MIN) 1f else f
                        a.zoom *= g
                        val p = a.pan + (mid - a.pan) * (1 - g) + ev.calculatePan()
                        val (now, _) = place(full)
                        val lim = Offset(max(0f, (now.width + full.width) / 2 - 60 * dp), max(0f, (now.height + full.height) / 2 - 60 * dp))
                        a.pan = Offset(p.x.coerceIn(-lim.x, lim.x), p.y.coerceIn(-lim.y, lim.y))
                    } else if (!two) {
                        val q = dot(on[0].position)
                        if (brushing) {
                            a.finger = on[0].position
                            if (!begun) a.remember()
                            a.stroke(last, q, a.brush * dp / k)
                            begun = true
                            last = q
                        } else if (a.tool == CutTool.LASSO) {
                            if ((q - last).getDistance() * k > 2 * dp) {
                                pts += q
                                last = q
                            }
                            a.trace = pts.toList()
                        } else {
                            last = q
                            a.trace = listOf(first, Offset(q.x, first.y), q, Offset(first.x, q.y))
                        }
                    }
                    ev.changes.forEach { it.consume() }
                }
                a.finger = null
                if (two) return@awaitEachGesture
                if (brushing) {
                    if (!begun) {
                        a.remember()
                        a.stroke(first, first, a.brush * dp / k)
                    }
                    a.changed()
                } else {
                    val t = a.trace
                    a.trace = emptyList()
                    if (t.size > 2) {
                        val loop = if (a.tool == CutTool.RECT) t + t[0] else t
                        a.keepInside(t, loop.zipWithNext { x, y -> (y - x).getDistance() }.sum() * k / dp)
                    }
                }
            }
        },
    ) {
        val (r, k) = place(size)
        a.looks // draw again when the mask changes
        photo(a, r)
        if (a.trace.size > 1) {
            val p = Path()
            a.trace.forEachIndexed { i, q ->
                val (x, y) = r.left + q.x * k to r.top + q.y * k
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            if (a.tool == CutTool.RECT) p.close()
            drawPath(p, Primary.copy(alpha = 0.7f), style = Stroke(5 * dp, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(p, Color.White, style = Stroke(2 * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * dp, 6 * dp))))
        }
        a.finger?.let { magnifier(a, it, r, k) }
    }
}

private fun DrawScope.photo(a: Adjust, r: Rect) {
    clipRect(r.left, r.top, r.right, r.bottom) { checker(r) }
    drawIntoCanvas {
        val to = android.graphics.RectF(r.left, r.top, r.right, r.bottom)
        it.nativeCanvas.drawBitmap(a.original, null, to, SMOOTH)
        it.nativeCanvas.drawBitmap(a.mask, null, to, Paint(SMOOTH).apply { color = Adjust.TINT })
    }
}

private const val LOUPE = 66f
private const val LOUPE_ZOOM = 2.2f

/** Shows what the finger covers, in the corner away from it. */
private fun DrawScope.magnifier(a: Adjust, at: Offset, r: Rect, k: Float) {
    val big = LOUPE.dp.toPx()
    val gap = 12.dp.toPx()
    val ring = a.brush.dp.toPx() / 2
    // A very wide brush still has to fit.
    val zoom = min(LOUPE_ZOOM, big * 0.75f / ring).coerceAtLeast(1f)
    val left = at.x > 2 * big + gap + 36.dp.toPx() || at.y > 2 * big + gap + 48.dp.toPx()
    val mid = Offset(if (left) gap + big else size.width - gap - big, gap + big)
    val dot = Offset((at.x - r.left) / k, (at.y - r.top) / k)
    val glass = Path().apply { addOval(Rect(mid, big)) }
    val corner = mid - dot * (k * zoom)
    clipPath(glass) {
        drawRect(Night2)
        photo(a, Rect(corner, Size(a.original.width * k * zoom, a.original.height * k * zoom)))
    }
    fun brush(c: Offset, size: Float) {
        drawCircle(Color.Black.copy(alpha = 0.5f), size, c, style = Stroke(3.dp.toPx()))
        drawCircle(Color.White, size, c, style = Stroke(1.5f.dp.toPx()))
    }
    brush(mid, ring * zoom)
    drawCircle(Color.Black.copy(alpha = 0.35f), big + 2.dp.toPx(), mid, style = Stroke(3.dp.toPx()))
    drawCircle(Color.White, big, mid, style = Stroke(3.dp.toPx()))
    brush(at, ring)
}
