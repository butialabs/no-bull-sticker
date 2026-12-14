package br.com.butialabs.nobullsticker

import android.graphics.Bitmap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

const val CANVAS = 360f
/** Touch margin around a layer. */
const val HIT_SLOP = 15f
/** Distances at which a dragged layer snaps to the middle and lets go. */
const val SNAP_IN = 8f
const val SNAP_OUT = 15f
/** Degrees from upright that snap. */
const val SNAP_ANGLE = 5f
const val DECORATION = 200f
const val MIN_SCALE = 0.05f
const val MAX_SCALE = 16f
const val MAX_SCALE_MOVING = 200f

private val ids = AtomicLong(1)
fun nextId() = ids.getAndIncrement()

class Frames(val pics: List<Bitmap>, val times: List<Int>) {
    val w = pics[0].width
    val h = pics[0].height
    val moving get() = pics.size > 1
    val duration = if (pics.size > 1) times.sum() else 0

    /** Touchable parts of a still, as fractions: left, top, right, bottom. */
    private val touch: List<FloatArray> by lazy { if (moving) emptyList() else touchParts(pics[0]) }

    fun touched(x: Float, y: Float, w: Float, h: Float) = touch.any {
        x >= (it[0] - 0.5f) * w - HIT_SLOP && x < (it[2] - 0.5f) * w + HIT_SLOP &&
            y >= (it[1] - 0.5f) * h - HIT_SLOP && y < (it[3] - 0.5f) * h + HIT_SLOP
    }

    fun at(ms: Long): Bitmap {
        if (!moving) return pics[0]
        var t = (ms % duration).toInt()
        for (i in pics.indices) {
            if (t < times[i]) return pics[i]
            t -= times[i]
        }
        return pics.last()
    }

    companion object {
        fun still(b: Bitmap) = Frames(listOf(b), listOf(0))
    }
}

/** Splits a picture into tenths and keeps the pieces whose middle is opaque. */
private fun touchParts(b: Bitmap): List<FloatArray> {
    val (w, h) = b.width to b.height
    val (cw, ch) = max(1, w / 10) to max(1, h / 10)
    val out = ArrayList<FloatArray>()
    for (y in 0 until h step ch) for (x in 0 until w step cw) {
        if (b.getPixel(min(x + cw / 2, w - 1), min(y + ch / 2, h - 1)) ushr 24 != 0) {
            out += floatArrayOf(
                x / w.toFloat(), y / h.toFloat(),
                min(x + cw, w - 1) / w.toFloat(), min(y + ch, h - 1) / h.toFloat(),
            )
        }
    }
    return out
}

enum class Kind { BACKGROUND, PICTURE, DECORATION, TEXT }

class Cut(val original: Bitmap, val mask: Bitmap)

sealed interface Content {
    /** One colour, or a diagonal gradient of two. */
    data class Fill(val colors: List<Int>) : Content
    data class Picture(val frames: Frames, val cut: Cut? = null, val crop: Crop? = null) : Content
    data class Words(val spec: TextSpec, val frames: Frames) : Content
}

data class Layer(
    val kind: Kind,
    val content: Content,
    val w: Float,
    val h: Float,
    val maxScale: Float = MAX_SCALE,
    val x: Float = CANVAS / 2,
    val y: Float = CANVAS / 2,
    val scale: Float = 1f,
    /** Degrees, clockwise. */
    val turn: Float = 0f,
    val flipped: Boolean = false,
    val id: Long = nextId(),
) {
    val frames: Frames?
        get() = when (content) {
            is Content.Picture -> content.frames
            is Content.Words -> content.frames
            is Content.Fill -> null
        }

    fun sized(s: Float) = copy(scale = s.coerceIn(MIN_SCALE, maxScale))

    fun hit(px: Float, py: Float): Boolean {
        val a = Math.toRadians(-turn.toDouble())
        val (dx, dy) = (px - x) to (py - y)
        var lx = (dx * cos(a) - dy * sin(a)).toFloat()
        val ly = (dx * sin(a) + dy * cos(a)).toFloat()
        if (flipped) lx = -lx
        val f = frames
        val whole = (content as? Content.Picture)?.crop == null
        // Transparent parts of stills ignore touches.
        if (f != null && whole && !f.moving && kind != Kind.TEXT) return f.touched(lx, ly, w * scale, h * scale)
        return abs(lx) <= w * scale / 2 + HIT_SLOP && abs(ly) <= h * scale / 2 + HIT_SLOP
    }

    companion object {
        fun picture(f: Frames, cut: Cut? = null, crop: Crop? = null): Layer {
            // Shapes are cut from a square, so they fill the canvas.
            val (w, h) = if (crop != null) CANVAS to CANVAS else fit(f.w.toFloat(), f.h.toFloat(), CANVAS)
            return Layer(Kind.PICTURE, Content.Picture(f, cut, crop), w, h, if (f.moving) MAX_SCALE_MOVING else MAX_SCALE)
        }

        fun decoration(b: Bitmap): Layer {
            val (w, h) = fit(b.width.toFloat(), b.height.toFloat(), DECORATION)
            return Layer(Kind.DECORATION, Content.Picture(Frames.still(b)), w, h)
        }

        fun fill(colors: List<Int>) = Layer(Kind.BACKGROUND, Content.Fill(colors), CANVAS, CANVAS)

        /** A photo behind everything covers the whole square. */
        fun backdrop(b: Bitmap): Layer {
            val k = CANVAS / min(b.width, b.height)
            return Layer(Kind.BACKGROUND, Content.Picture(Frames.still(b)), b.width * k, b.height * k)
        }

        fun words(spec: TextSpec): Layer {
            val (b, w, h) = TextArt.render(spec)
            return Layer(Kind.TEXT, Content.Words(spec, Frames.still(b)), w, h)
        }
    }
}

fun fit(w: Float, h: Float, side: Float): Pair<Float, Float> {
    val k = min(side / max(1f, w), side / max(1f, h))
    return w * k to h * k
}

class Snap(var live: Float) {
    var on = false
        private set

    fun step(by: Float): Float {
        val mid = CANVAS / 2
        val now = abs(mid - live)
        val next = abs(mid - live - by)
        if (now >= SNAP_IN && next < SNAP_IN) {
            live = mid
            on = true
            return mid
        }
        live += by
        on = on && now < SNAP_OUT && next < SNAP_OUT
        return if (on) mid else live
    }
}

fun isUpright(deg: Float): Boolean {
    val r = abs(deg) % 360
    return r < SNAP_ANGLE || r > 360 - SNAP_ANGLE
}

/** Snaps upright when near, until turned well past. */
class Upright(private var live: Float) {
    var on = false
        private set
    private var shown = live

    fun step(by: Float): Float {
        val was = isUpright(live)
        val will = isUpright(live + by)
        if (!was && will) {
            live = 0f
            on = true
        } else {
            live += by
            on = on && will
        }
        if (on) shown = 0f else if (!will) shown = live
        return shown
    }
}

data class Doc(
    val layers: List<Layer> = emptyList(),
    val border: Edge? = null,
) {
    operator fun get(id: Long?) = layers.find { it.id == id }
    val moving get() = layers.any { it.frames?.moving == true }
    val duration get() = layers.maxOfOrNull { it.frames?.duration ?: 0 } ?: 0

    private fun ordered(l: List<Layer>) = copy(layers = l.sortedBy { it.kind })

    /** Adds on top of its own kind; kinds keep a fixed order. */
    fun add(l: Layer) = ordered(layers.filter { l.kind != Kind.BACKGROUND || it.kind != Kind.BACKGROUND } + l)
    fun change(id: Long?, f: (Layer) -> Layer) = copy(layers = layers.map { if (it.id == id) f(it) else it })
    fun remove(id: Long?) = copy(layers = layers.filter { it.id != id })
    fun noBackground() = copy(layers = layers.filter { it.kind != Kind.BACKGROUND })
    fun toFront(id: Long) = this[id]?.let { l -> ordered(layers.filter { it.id != id } + l) } ?: this
    fun toBack(id: Long) = this[id]?.let { l -> ordered(listOf(l) + layers.filter { it.id != id }) } ?: this

    /** Topmost layer under a point, except backgrounds. */
    fun pick(x: Float, y: Float) = layers.lastOrNull { it.kind != Kind.BACKGROUND && it.hit(x, y) }
}
