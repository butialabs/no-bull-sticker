package br.com.butialabs.nobullsticker

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Sizes are in canvas units; colours are opaque. */
data class Edge(
    val size: Float = 8f,
    val color: Int = 0xFFFFFFFF.toInt(),
    val shadow: Float = 4f,
    val shadowColor: Int = 0xFF000000.toInt(),
) {
    /** Margin that keeps the border of a full-size photo on the canvas. */
    val room get() = size + shadow * 1.5f
    val shrink get() = 1 - 2 * room / CANVAS
    /** Bright colours need more density than black to show. */
    val shade: Int
        get() {
            val light = max(Color.red(shadowColor), max(Color.green(shadowColor), Color.blue(shadowColor)))
            return (shadowColor and 0xFFFFFF) or ((0x59 + (0xCC - 0x59) * light / 255) shl 24)
        }

    companion object {
        const val SIZE_MAX = 24f
        const val SHADOW_MAX = 20f
    }
}

/** An outline around everything but the background, with a soft shadow. */
object Border {
    private const val STAMPS = 12
    /** A bigger step would leave holes around thin shapes. */
    private const val STEP = 8f

    /** Solid white, without the faint cut-out leftovers that would grow a border of their own. */
    private val SOLID = ColorMatrixColorFilter(
        floatArrayOf(0f, 0f, 0f, 0f, 255f, 0f, 0f, 0f, 0f, 255f, 0f, 0f, 0f, 0f, 255f, 0f, 0f, 0f, 3f, -255f),
    )

    fun under(pic: Bitmap, edge: Edge): Bitmap {
        val side = pic.width
        val k = side / CANVAS
        var rim = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(rim).drawBitmap(pic, 0f, 0f, Paint().apply { colorFilter = SOLID })

        // Two passes of half the width reach every point of one big circle.
        val first = min(edge.size, STEP) / 2
        if (first > 0) rim = grown(grown(rim, first * k, 0.0), first * k, PI / STAMPS)
        var left = edge.size - STEP
        var turn = 0.0
        while (left > 0) {
            rim = grown(rim, min(left, STEP) * k, turn)
            left -= STEP
            turn = PI / STAMPS - turn
        }

        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            if (edge.shadow > 0) {
                val at = IntArray(2)
                val shade = rim.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(edge.shadow * k, BlurMaskFilter.Blur.NORMAL) }, at)
                drawBitmap(shade, at[0].toFloat(), at[1] + edge.shadow / 2 * k, Paint().apply { color = edge.shade })
            }
            if (edge.size > 0) drawBitmap(rim, 0f, 0f, paint(edge.color))
        }
        return out
    }

    private fun paint(color: Int) = if (color == Color.WHITE) null else Paint().apply { colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN) }

    /** Grows the shape by [r] on all sides. */
    private fun grown(b: Bitmap, r: Float, from: Double): Bitmap {
        val out = b.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        for (i in 0 until STAMPS) {
            val a = from + i * 2 * PI / STAMPS
            c.drawBitmap(b, (r * cos(a)).toFloat(), (r * sin(a)).toFloat(), SMOOTH)
        }
        return out
    }
}
