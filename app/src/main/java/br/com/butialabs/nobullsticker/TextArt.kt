package br.com.butialabs.nobullsticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.annotation.StringRes
import androidx.core.content.res.ResourcesCompat
import java.text.BreakIterator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

class Face(
    @param:StringRes val name: Int,
    val font: Int,
    val size: Float = 50f,
    val stroke: Float = 5f,
    val spacing: Float = 0f,
    val boxBottom: Float = 0f,
    val boxTop: Float = 0f,
)

val FACES = listOf(
    Face(R.string.face_normal, R.font.barlowcondensed_extrabold, boxBottom = 4f),
    Face(R.string.face_caption, R.font.familjengrotesk, size = 35f, stroke = 4f),
    Face(R.string.face_meme, R.font.anton_regular),
    Face(R.string.face_elegant, R.font.dmseriftext_italic),
    Face(R.string.face_freehand, R.font.freehand_regular, spacing = -10f),
    Face(R.string.face_coiny, R.font.coiny_regular, spacing = 25f),
    Face(R.string.face_balsamiq, R.font.balsamiqsans_bold),
    Face(R.string.face_monster, R.font.creepster_regular),
    Face(R.string.face_glitch, R.font.rubikglitch_regular),
    Face(R.string.face_groovy, R.font.boogaloo_regular),
    Face(R.string.face_lilita, R.font.lilitaone_regular),
    Face(R.string.face_jelly, R.font.chewy_regular, stroke = 7f, boxBottom = 4f),
    Face(R.string.face_luckiest, R.font.luckiestguy_regular, boxTop = 10f),
    Face(R.string.face_thick, R.font.montserrat_extrabold),
    Face(R.string.face_retro, R.font.pressstart2p_regular, size = 34f, boxBottom = 2f),
    Face(R.string.face_subway, R.font.sedgwickavedisplay_regular, size = 40f, boxBottom = 8f),
    Face(R.string.face_italic, R.font.barlowcondensed_blackitalic, boxBottom = 4f),
    Face(R.string.face_classic, R.font.archivoblack_regular, boxBottom = 4f),
)

class Ink(
    val fill: List<Int>,
    val outline: Int = BLACK,
    val inner: Int = BLACK,
    val onBox: Int = BLACK,
    /** The words keep the colour and the box takes [onBox]. */
    val swapBox: Boolean = false,
)

private fun rgb(v: Int) = v or (0xff shl 24)
private val BLACK = rgb(0x000000)
private val WHITE = rgb(0xffffff)
private val NAVY = rgb(0x3300ff)
private fun fade(vararg c: Int) = c.map(::rgb)

val INKS = listOf(
    Ink(fade(0xffffff)),
    Ink(fade(0x000000), WHITE, WHITE, WHITE),
    Ink(fade(0xff5e5e), BLACK, WHITE, WHITE),
    Ink(fade(0xfeeb5b), BLACK, WHITE, BLACK),
    Ink(fade(0xb87209, 0xfdcc83, 0xb87209)),
    Ink(fade(0xffc1db, 0xff93e7, 0xf57eff), NAVY, NAVY, NAVY),
    Ink(fade(0x005651, 0x36ff6e, 0x005651)),
    Ink(fade(0x27fda7), BLACK, WHITE, BLACK),
    Ink(fade(0x30d6ff), BLACK, WHITE, BLACK),
    Ink(fade(0xfb66d4), BLACK, WHITE, BLACK),
    Ink(fade(0x00fff0, 0x7052ff, 0xff52a5), swapBox = true),
    Ink(fade(0xffb3fc, 0xfffcb0, 0xabffe6, 0x98e3ff, 0xeaceff)),
    Ink(fade(0xff52fc, 0x567aff), BLACK, WHITE, WHITE),
    Ink(fade(0xff8b55, 0xff2476), BLACK, WHITE, WHITE),
    Ink(fade(0xff2222, 0xffe900, 0x58ff40, 0x02c6ff, 0x5076ff, 0xff37e4, 0xff1111), BLACK, WHITE, WHITE),
    Ink(fade(0x92ff9a, 0x2bcaea), BLACK, WHITE, BLACK),
    Ink(fade(0x9c64ff), BLACK, WHITE, WHITE),
)

enum class Effect { PLAIN, OUTLINE, POP, DOUBLE, BOX }
enum class Side { LEFT, CENTER, RIGHT }

data class TextSpec(
    val text: String = "",
    val face: Int = 0,
    val ink: Int = 0,
    val effect: Effect = Effect.OUTLINE,
    val side: Side = Side.CENTER,
)

object TextArt {
    const val RASTER = 4f
    const val MARGIN = 25f
    private const val BOX = 10f

    private lateinit var app: Context
    private val types = HashMap<Int, Typeface>()

    fun init(context: Context) {
        app = context.applicationContext
    }

    @Synchronized
    fun typeface(face: Int): Typeface =
        types.getOrPut(face) { ResourcesCompat.getFont(app, FACES[face].font) ?: Typeface.DEFAULT_BOLD }

    private class Piece(val text: String, val emoji: Int, val w: Float)

    private class Line(
        val path: Path, val emoji: List<Triple<Int, Float, Float>>,
        val x: Float, val w: Float, val top: Float, val bottom: Float,
    )

    private class Setter(val face: Face, type: Typeface) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = type
            textSize = face.size
            hinting = Paint.HINTING_OFF
        }

        fun pieces(s: String): List<Piece> {
            val out = ArrayList<Piece>()
            val run = StringBuilder()
            fun flush() {
                if (run.isNotEmpty()) out += Piece(run.toString(), -1, p.measureText(run.toString()))
                run.clear()
            }
            var i = 0
            while (i < s.length) {
                val m = if (s[i].code > 127) Emoji.longestMatch(s, i) else null
                if (m != null) {
                    flush()
                    out += Piece("", m.first, face.size * 1.15f)
                    i += m.second
                } else {
                    if (s[i] >= ' ') run.append(s[i])
                    i++
                }
            }
            flush()
            return out
        }

        fun width(s: String) = pieces(s.trimEnd()).sumOf { it.w.toDouble() }.toFloat()

        /** Breaks at spaces, or inside a word that is too long. */
        fun wrap(text: String, max: Float): List<String> = text.split('\n').flatMap { para ->
            val out = ArrayList<String>()
            var cur = ""
            for (t in Regex("\\s*\\S+\\s*").findAll(para).map { it.value }) {
                if (width(cur + t) <= max) {
                    cur += t
                    continue
                }
                if (cur.isNotBlank()) out += cur.trimEnd()
                cur = t
                while (width(cur) > max) {
                    val n = fits(cur, max)
                    out += cur.take(n)
                    cur = cur.drop(n)
                }
            }
            out + cur.trimEnd()
        }

        private fun fits(s: String, max: Float): Int {
            val it = BreakIterator.getCharacterInstance().apply { setText(s) }
            it.first()
            var good = it.next()
            while (true) {
                val n = it.next()
                if (n == BreakIterator.DONE || width(s.take(n)) > max) return good
                good = n
            }
        }
    }

    fun lines(spec: TextSpec) = Setter(FACES[spec.face], typeface(spec.face)).wrap(spec.text, CANVAS - 2 * MARGIN)

    /** Returns the picture and its size in canvas units. */
    fun render(spec: TextSpec, px: Float = RASTER): Triple<Bitmap, Float, Float> {
        val face = FACES[spec.face]
        val ink = INKS[spec.ink]
        val set = Setter(face, typeface(spec.face))
        val m = set.p.fontMetrics
        val (asc, desc) = -m.ascent to m.descent
        val step = asc + desc + face.spacing
        val text = set.wrap(spec.text, CANVAS - 2 * MARGIN)
        val widths = text.map(set::width)
        val inner = max(1f, widths.max())
        val box = spec.effect == Effect.BOX

        fun shape(s: String, x: Float, y: Float): Pair<Path, List<Triple<Int, Float, Float>>> {
            val path = Path()
            val emoji = ArrayList<Triple<Int, Float, Float>>()
            var cx = x
            for (q in set.pieces(s)) {
                if (q.emoji >= 0) {
                    emoji += Triple(q.emoji, cx + face.size * 0.05f, y - face.size * 0.86f)
                } else {
                    val one = Path()
                    set.p.getTextPath(q.text, 0, q.text.length, cx, y, one)
                    path.addPath(one)
                }
                cx += q.w
            }
            return path to emoji
        }

        // Some fonts draw outside their line, so measure the real bounds.
        fun reach(s: String) = RectF().also { shape(s, 0f, 0f).first.computeBounds(it, true) }
        val over = max(0f, -reach(text.first()).top - asc)
        val under = max(0f, reach(text.last()).bottom - desc)
        val pad = if (box) 12f else face.stroke + 6
        val below = if (box && text.size > 1) face.boxBottom else 0f
        val w = inner + pad * 2
        val h = asc + desc + step * (text.size - 1) + pad * 2 + below + over + under

        val drawn = text.mapIndexed { n, s ->
            val x = pad + when (spec.side) {
                Side.CENTER -> (inner - widths[n]) / 2
                Side.LEFT -> 0f
                Side.RIGHT -> inner - widths[n]
            }
            val top = pad + over + step * n
            val (path, emoji) = shape(s, x, top + asc)
            Line(
                path, emoji, x, widths[n], if (n == 0) top - over else top,
                top + asc + desc + if (n == text.lastIndex) under else 0f,
            )
        }

        val bmp = Bitmap.createBitmap(
            ceil(w * px).toInt().coerceIn(1, 4096), ceil(h * px).toInt().coerceIn(1, 4096), Bitmap.Config.ARGB_8888,
        )
        val c = Canvas(bmp)
        c.scale(px, px)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeJoin = Paint.Join.MITER
            strokeMiter = 4f
        }

        fun color(colors: List<Int>, x0: Float, x1: Float) {
            p.shader = null
            p.color = colors[0]
            if (colors.size > 1 && x1 - x0 > 0.5f) {
                p.shader = LinearGradient(x0, 0f, x1, 0f, colors.toIntArray(), null, Shader.TileMode.CLAMP)
            }
        }

        fun all(colors: List<Int>, stroke: Float, dy: Float) {
            p.style = if (stroke > 0) Paint.Style.STROKE else Paint.Style.FILL
            p.strokeWidth = stroke
            c.save()
            c.translate(0f, dy)
            for (l in drawn) {
                color(colors, l.x, l.x + l.w)
                c.drawPath(l.path, p)
            }
            c.restore()
        }

        var lift = 0f
        when (spec.effect) {
            Effect.PLAIN -> all(ink.fill, 0f, 0f)
            Effect.OUTLINE -> {
                all(listOf(ink.outline), face.stroke, 0f)
                all(ink.fill, 0f, 0f)
            }
            Effect.POP -> {
                all(listOf(ink.outline), face.stroke, 2f)
                all(listOf(ink.outline), face.stroke, 0f)
                lift = -2f
                all(ink.fill, 0f, lift)
            }
            Effect.DOUBLE -> {
                all(ink.fill, face.stroke + 2, 0f)
                all(listOf(ink.inner), face.stroke, 0f)
                all(ink.fill, 0f, 0f)
            }
            Effect.BOX -> {
                val on = listOf(ink.onBox)
                p.style = Paint.Style.FILL
                color(if (ink.swapBox) on else ink.fill, pad - BOX, pad + inner + BOX)
                var above: FloatArray? = null // left, right, bottom, width of the words
                for ((n, l) in drawn.withIndex()) {
                    if (l.w <= 0) {
                        above = null
                        continue
                    }
                    val (left, right) = l.x - BOX to l.x + l.w + BOX
                    var top = l.top
                    var bottom = drawn.getOrNull(n + 1)?.top ?: l.bottom
                    val a = above
                    if (a == null) {
                        c.drawRoundRect(left, top, right, bottom, BOX, BOX, p)
                    } else {
                        var joint = a[2]
                        if (l.w > a[3]) {
                            top -= face.boxTop
                            joint = min(joint, top)
                        } else {
                            top = joint
                        }
                        bottom += face.boxBottom
                        c.drawPath(joined(a[0], a[1], joint, left, right, top, bottom, l.w - a[3], spec.side), p)
                    }
                    above = floatArrayOf(left, right, bottom, l.w)
                }
                all(if (ink.swapBox) ink.fill else on, 0f, 0f)
            }
        }
        val side = face.size * 1.05f
        for (l in drawn) for ((i, x, y) in l.emoji) {
            val e = Emoji.picture(i, max(8, (side * px).toInt()))
            c.drawBitmap(e, null, RectF(x, y + lift, x + side, y + lift + side * e.height / e.width), SMOOTH)
        }
        return Triple(bmp, bmp.width / px, bmp.height / px)
    }

    private fun joined(
        al: Float, ar: Float, ab: Float, left: Float, right: Float, top: Float, bottom: Float, wider: Float, side: Side,
    ): Path {
        val r = BOX
        var curve = min(r * 2, abs(wider / 2))
        if (side == Side.CENTER) curve /= 2
        val k = if (wider > 0) -curve else if (wider < 0) curve else 0f
        return Path().apply {
            moveTo(al, ab - r)
            if (side == Side.LEFT) {
                lineTo(al, ab + r)
            } else {
                cubicTo(al, ab - r, al, top, al + k, top)
                lineTo(left - k, top)
                cubicTo(left - k, top, left, top, left, top + r)
            }
            lineTo(left, bottom - r)
            cubicTo(left, bottom - r, left, bottom, left + r, bottom)
            lineTo(right - r, bottom)
            cubicTo(right - r, bottom, right, bottom, right, bottom - r)
            lineTo(right, top + r)
            if (side == Side.RIGHT) {
                lineTo(ar, ab - r)
            } else {
                cubicTo(right, top + r, right, top, right + k, top)
                lineTo(ar - k, top)
                cubicTo(ar - k, top, ar, top, ar, ab - r)
            }
            lineTo(al + r, ab)
            close()
        }
    }
}
