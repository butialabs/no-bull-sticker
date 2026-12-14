package br.com.butialabs.nobullsticker

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Soft = Easing { cos((it + 1) * PI).toFloat() / 2 + 0.5f }

private fun square(s: Size, foot: Float): Rect {
    val side = min(s.width, s.height - foot)
    val left = (s.width - side) / 2
    val top = (s.height - foot - side) / 2
    return Rect(left, top, left + side, top + side)
}

fun DrawScope.checker(r: Rect, n: Int = 16) {
    drawRect(CheckA, r.topLeft, r.size)
    val c = r.width / n
    var y = 0
    while (y * c < r.height) {
        for (x in (y % 2) until n step 2) {
            drawRect(CheckB, Offset(r.left + x * c, r.top + y * c), Size(c, min(c, r.height - y * c)))
        }
        y++
    }
}

private fun Rect.forLayers(d: Doc) = d.border?.let { deflate(width * it.room / CANVAS) } ?: this

private const val RIM_SIDE = 384

private class Hold(val id: Long) {
    var guideX by mutableStateOf(false)
    var guideY by mutableStateOf(false)
    var upright by mutableStateOf(false)
    var overBin by mutableStateOf(false)
}

@Composable
fun CanvasView(e: Editor, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var hold by remember { mutableStateOf<Hold?>(null) }
    val sink = remember { Animatable(0f) }
    val flash = remember { Animatable(1f) }
    var now by remember { mutableLongStateOf(0L) }
    val moving = e.doc.moving
    LaunchedEffect(moving) {
        while (moving) withFrameMillis { now = it }
    }
    var rim by remember { mutableStateOf<Bitmap?>(null) }
    val border = e.doc.border != null
    LaunchedEffect(e, border) {
        rim = null
        // Off the main thread; a slow phone skips frames instead of lagging.
        if (border) snapshotFlow { Triple(e.doc, if (e.doc.moving) now else 0L, hold?.takeIf { it.overBin }?.id) }.conflate().collect { (d, ms, going) ->
            d.border?.let { rim = withContext(Dispatchers.Default) { Render.rim(d.remove(going), it, RIM_SIDE, ms) } }
        }
    }
    LaunchedEffect(e.flashes) {
        if (e.flashes > 0) {
            flash.snapTo(0f)
            flash.animateTo(1f, tween(500, 200, LinearEasing))
        }
    }
    LaunchedEffect(hold?.overBin) {
        if (hold?.overBin == true) {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            sink.animateTo(1f, tween(300, easing = Soft))
        } else {
            sink.animateTo(0f, tween(300, easing = Soft))
        }
    }

    val name = stringResource(R.string.canvas)
    val state = layerState(e)
    val acts = layerActions(e)
    Box(modifier) {
        Canvas(
            Modifier.fillMaxSize()
                .semantics {
                    contentDescription = name
                    if (state != null) stateDescription = state
                    customActions = acts
                }
                .pointerInput(e) { fingers(e, { hold = it }) { scope.launch { sink.snapTo(0f) } } },
        ) {
            val r = square(size, FOOT.dp.toPx())
            val q = r.forLayers(e.doc)
            val k = q.width / CANVAS
            checker(r)
            val held = hold
            val (behind, front) = e.doc.layers.partition { it.kind == Kind.BACKGROUND }
            for (l in behind) drawIntoCanvas {
                val c = it.nativeCanvas
                c.save()
                c.clipRect(r.left, r.top, r.right, r.bottom)
                c.translate(r.left, r.top)
                c.scale(r.width / CANVAS, r.width / CANVAS)
                Render.layer(c, l, now)
                c.restore()
            }
            if (border && front.isNotEmpty()) rim?.let { b ->
                drawIntoCanvas { it.nativeCanvas.drawBitmap(b, null, RectF(r.left, r.top, r.right, r.bottom), SMOOTH) }
            }
            for (l in front) {
                val mine = held?.id == l.id
                val paint = if (e.flashId == l.id && flash.value < 1f) {
                    Paint(SMOOTH).apply {
                        colorFilter = PorterDuffColorFilter(Primary.copy(alpha = 1 - flash.value).toArgb(), PorterDuff.Mode.SRC_ATOP)
                    }
                } else {
                    SMOOTH
                }
                val draw: DrawScope.() -> Unit = {
                    drawIntoCanvas {
                        val c = it.nativeCanvas
                        c.save()
                        c.translate(q.left, q.top)
                        c.scale(k, k)
                        Render.layer(c, l, now, paint, if (mine) 1 - sink.value else 1f)
                        c.restore()
                    }
                }
                // It may hang over the edge while dragged.
                if (mine) draw() else clipRect(r.left, r.top, r.right, r.bottom) { draw() }
            }
            if (held != null) {
                if (held.guideX) drawLine(Guide, r.topCenter, r.bottomCenter, 1.dp.toPx())
                if (held.guideY) drawLine(Guide, r.centerLeft, r.centerRight, 1.dp.toPx())
                val l = e.doc[held.id]
                if (held.upright && l != null) {
                    val y = q.top + l.y * k
                    val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.6f.dp.toPx()))
                    drawLine(Orange, Offset(r.left, y), Offset(r.right, y), 1.5f.dp.toPx(), pathEffect = dash)
                }
            }
            e.doc[e.sel]?.let { l -> if (sink.value == 0f) outline(l, q, k) }
        }
        hold?.let {
            val big = if (it.overBin) 1.2f else 1f
            Box(
                Modifier.align(Alignment.BottomCenter).size((48 * big).dp).background(if (it.overBin) Red else Night3, CircleShape),
                Alignment.Center,
            ) { Icon(Ic.TRASH, (22 * big).dp, Color.White) }
        }
    }
}

const val FOOT = 60

private val Doc.loose get() = layers.filter { it.kind != Kind.BACKGROUND }

@Composable
private fun layerState(e: Editor): String? {
    val all = e.doc.loose
    val l = e.doc[e.sel]?.takeIf { it in all } ?: return null
    val what = when (val k = l.content) {
        is Content.Words -> k.spec.text
        is Content.Picture -> stringResource(if (l.kind == Kind.PICTURE) R.string.layer_picture else R.string.layer_decoration)
        is Content.Fill -> ""
    }
    return stringResource(R.string.layer_picked, what, all.indexOf(l) + 1, all.size)
}

@Composable
private fun layerActions(e: Editor): List<CustomAccessibilityAction> {
    if (e.doc.loose.isEmpty()) return emptyList()
    return buildList {
        add(CustomAccessibilityAction(stringResource(R.string.layer_next)) {
            e.show(null)
            e.sel = e.doc.loose.let { l -> l.getOrNull((l.indexOfFirst { it.id == e.sel } + 1) % l.size.coerceAtLeast(1))?.id }
            true
        })
        val id = e.doc[e.sel]?.id ?: return@buildList
        for ((text, x, y) in listOf(
            Triple(R.string.layer_left, -NUDGE, 0f), Triple(R.string.layer_right, NUDGE, 0f), Triple(R.string.layer_up, 0f, -NUDGE), Triple(R.string.layer_down, 0f, NUDGE),
        )) add(CustomAccessibilityAction(stringResource(text)) {
            e.endText()
            e.change { d -> d.change(id) { it.copy(x = (it.x + x).coerceIn(0f, CANVAS), y = (it.y + y).coerceIn(0f, CANVAS)) } }
            true
        })
    }
}

private const val NUDGE = 20f

private fun DrawScope.outline(l: Layer, r: Rect, k: Float) {
    val a = Math.toRadians(l.turn.toDouble())
    val (s, c) = sin(a).toFloat() to cos(a).toFloat()
    val (w, h) = l.w * l.scale / 2 + 4 to l.h * l.scale / 2 + 4
    val p = Path()
    for ((i, q) in listOf(-w to -h, w to -h, w to h, -w to h).withIndex()) {
        val x = r.left + (l.x + q.first * c - q.second * s) * k
        val y = r.top + (l.y + q.first * s + q.second * c) * k
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    drawPath(p, Color.Black.copy(alpha = 0.35f), style = Stroke(3.dp.toPx()))
    drawPath(p, Color.White, style = Stroke(1.5f.dp.toPx()))
}

/** One finger drags, two resize and turn. A tap picks, and opens words for typing. */
private suspend fun PointerInputScope.fingers(e: Editor, show: (Hold?) -> Unit, settle: () -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    val r = square(size.let { Size(it.width.toFloat(), it.height.toFloat()) }, FOOT.dp.toPx())
    val q = r.forLayers(e.doc)
    val k = q.width / CANVAS
    val bin = Offset(size.width / 2f, size.height - 24.dp.toPx())
    val hit = if (r.contains(down.position)) e.doc.pick((down.position.x - q.left) / k, (down.position.y - q.top) / k) else null
    var id = hit?.id
    var began = false
    var gone = Offset.Zero
    var before = e.doc
    var start: Layer? = null
    var hold: Hold? = null
    var sx = Snap(0f)
    var sy = Snap(0f)
    var up = Upright(0f)
    var last = down.position

    while (true) {
        val ev = awaitPointerEvent()
        val on = ev.changes.filter { it.pressed }
        if (on.isEmpty()) break
        val pan = ev.calculatePan()
        if (!began) {
            gone += pan
            if (on.size > 1 || gone.getDistance() > viewConfiguration.touchSlop) {
                // Two fingers beside a small layer still move the picked one.
                if (id == null && on.size > 1) id = e.doc[e.sel]?.takeIf { it.kind != Kind.BACKGROUND }?.id
                val l = e.doc[id]
                if (l != null) {
                    if (e.typing != null && e.typing?.id != l.id) e.endText()
                    before = e.doc
                    e.doc = e.doc.toFront(l.id)
                    e.sel = l.id
                    start = l
                    sx = Snap(l.x)
                    sy = Snap(l.y)
                    up = Upright(l.turn)
                    hold = Hold(l.id)
                    settle()
                    show(hold)
                }
                began = true
            }
        }
        val h = hold
        if (began && h != null) {
            val zoom = ev.calculateZoom()
            val turn = ev.calculateRotation()
            e.doc = e.doc.change(h.id) {
                var l = it.copy(x = sx.step(pan.x / k), y = sy.step(pan.y / k))
                if (on.size > 1) l = l.sized(l.scale * zoom).copy(turn = up.step(turn))
                l
            }
            h.guideX = sx.on
            h.guideY = sy.on
            h.upright = up.on && on.size > 1
            last = on[0].position
            h.overBin = on.size == 1 && (last - bin).getDistance() < 44.dp.toPx()
        }
        ev.changes.forEach { if (it.positionChanged()) it.consume() }
    }

    val h = hold
    if (h != null) {
        show(null)
        if (h.overBin) {
            e.endText()
            e.doc = e.doc.remove(h.id)
            e.sel = null
            settle()
        } else if (!r.contains(last)) {
            start?.let { s -> e.doc = e.doc.change(h.id) { it.copy(x = s.x, y = s.y) } }
        }
        if (e.typing == null && e.doc != before) e.push(before)
    } else if (!began) {
        val typing = e.typing
        if (hit != null && typing?.id == hit.id) return@awaitEachGesture
        e.endText()
        if (hit == null) {
            e.sel = null
            if (e.panel == Panel.BACK || e.panel == Panel.BORDER) e.show(null)
        } else if (hit.kind == Kind.TEXT) {
            e.beginText(hit.id)
        } else {
            e.sel = hit.id
            e.show(null)
        }
    }
}
