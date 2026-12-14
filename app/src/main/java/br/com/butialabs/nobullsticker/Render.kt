package br.com.butialabs.nobullsticker

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val STICKER = 512
const val FPS = 12
const val FULL_FPS_MS = 7000
const val MOVING_MAX_MS = 10_000

val SMOOTH = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

object Render {
    fun layer(c: Canvas, l: Layer, ms: Long, paint: Paint = SMOOTH, shrink: Float = 1f) {
        when (val k = l.content) {
            is Content.Fill -> {
                val p = Paint().apply { color = k.colors[0] }
                if (k.colors.size > 1) {
                    p.shader = LinearGradient(0f, 0f, CANVAS, CANVAS, k.colors.toIntArray(), null, Shader.TileMode.CLAMP)
                }
                c.drawRect(0f, 0f, CANVAS, CANVAS, p)
            }
            else -> {
                val b = l.frames?.at(ms) ?: return
                val s = l.scale * shrink
                if (s <= 0f) return
                c.save()
                c.translate(l.x, l.y)
                c.rotate(l.turn)
                c.scale(if (l.flipped) -s else s, s)
                val r = RectF(-l.w / 2, -l.h / 2, l.w / 2, l.h / 2)
                val crop = (k as? Content.Picture)?.crop
                if (crop == null) c.drawBitmap(b, null, r, paint) else crop.draw(c, b, r, paint)
                c.restore()
            }
        }
    }

    fun compose(doc: Doc, side: Int = STICKER, ms: Long = 0): Bitmap {
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.scale(side / CANVAS, side / CANVAS)
        val edge = doc.border
        if (edge == null) {
            for (l in doc.layers) layer(c, l, ms)
            return out
        }
        for (l in doc.layers) if (l.kind == Kind.BACKGROUND) layer(c, l, ms)
        val front = front(doc, edge, side, ms)
        c.setMatrix(null)
        c.drawBitmap(Border.under(front, edge), 0f, 0f, null)
        c.drawBitmap(front, 0f, 0f, null)
        return out
    }

    /** All but the background, shrunk to leave room for the border. */
    private fun front(doc: Doc, edge: Edge, side: Int, ms: Long): Bitmap {
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.scale(side / CANVAS, side / CANVAS)
        c.translate(edge.room, edge.room)
        c.scale(edge.shrink, edge.shrink)
        for (l in doc.layers) if (l.kind != Kind.BACKGROUND) layer(c, l, ms)
        return out
    }

    fun rim(doc: Doc, edge: Edge, side: Int, ms: Long) = Border.under(front(doc, edge, side, ms), edge)

    fun gap(totalMs: Int): Int {
        val fps = if (totalMs > FULL_FPS_MS) max(1, floor(FULL_FPS_MS.toFloat() / totalMs * FPS).toInt()) else FPS
        return 1000 / fps
    }

    /** Frame count and step. The slowest layer sets the pace and the longest one the length, up to [MOVING_MAX_MS]. */
    fun timeline(doc: Doc): Pair<Int, Int> {
        val moving = doc.layers.mapNotNull { it.frames }.filter { it.moving }
        val slowest = moving.maxOfOrNull { (it.duration / it.pics.size.toFloat()).roundToInt() } ?: 0
        val step = max(1000 / FPS, slowest)
        val n = ceil(doc.duration / step.toFloat()).toInt()
        return max(2, min(n, MOVING_MAX_MS / step)) to step
    }

    fun square(b: Bitmap, side: Int): Bitmap {
        val (w, h) = fit(b.width.toFloat(), b.height.toFloat(), side.toFloat())
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        b.setHasMipMap(true)
        Canvas(out).drawBitmap(b, null, RectF((side - w) / 2, (side - h) / 2, (side + w) / 2, (side + h) / 2), SMOOTH)
        return out
    }

    fun limit(b: Bitmap, side: Int): Bitmap {
        if (max(b.width, b.height) <= side) return b
        val (w, h) = fit(b.width.toFloat(), b.height.toFloat(), side.toFloat())
        b.setHasMipMap(true)
        val out = Bitmap.createBitmap(max(1, w.roundToInt()), max(1, h.roundToInt()), Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, null, RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), SMOOTH)
        return out
    }
}
