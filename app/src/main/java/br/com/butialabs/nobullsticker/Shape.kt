package br.com.butialabs.nobullsticker

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.annotation.StringRes
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class Shape(@param:StringRes val text: Int) {
    NONE(R.string.shape_none),
    CIRCLE(R.string.shape_circle),
    ROUNDED(R.string.shape_rounded),
    SQUARE(R.string.shape_square),
    HEART(R.string.shape_heart),
    STAR(R.string.shape_star),
    HEXAGON(R.string.shape_hexagon),
    FLOWER(R.string.shape_flower);

    /** In a unit square. */
    private val unit: Path by lazy {
        Path().apply {
            fun ring(n: Int, at: (Int) -> Pair<Float, Float>) {
                for (i in 0 until n) at(i).let { (x, y) -> if (i == 0) moveTo(x, y) else lineTo(x, y) }
                close()
            }
            when (this@Shape) {
                NONE, SQUARE -> addRect(0f, 0f, 1f, 1f, Path.Direction.CW)
                CIRCLE -> addCircle(0.5f, 0.5f, 0.5f, Path.Direction.CW)
                ROUNDED -> addRoundRect(RectF(0f, 0f, 1f, 1f), 0.18f, 0.18f, Path.Direction.CW)
                HEART -> {
                    moveTo(0.5f, 0.95f)
                    cubicTo(0.18f, 0.72f, 0f, 0.52f, 0f, 0.31f)
                    cubicTo(0f, 0.15f, 0.12f, 0.05f, 0.26f, 0.05f)
                    cubicTo(0.36f, 0.05f, 0.45f, 0.1f, 0.5f, 0.2f)
                    cubicTo(0.55f, 0.1f, 0.64f, 0.05f, 0.74f, 0.05f)
                    cubicTo(0.88f, 0.05f, 1f, 0.15f, 1f, 0.31f)
                    cubicTo(1f, 0.52f, 0.82f, 0.72f, 0.5f, 0.95f)
                    close()
                }
                // Moved down, as a five-pointed star is taller above its centre.
                STAR -> ring(10) { i ->
                    val r = if (i % 2 == 0) 0.52f else 0.27f
                    val a = -PI / 2 + i * PI / 5
                    (0.5f + r * cos(a).toFloat()) to (0.545f + r * sin(a).toFloat())
                }
                HEXAGON -> ring(6) { i ->
                    val a = -PI / 2 + i * PI / 3
                    (0.5f + 0.5f * cos(a).toFloat()) to (0.5f + 0.5f * sin(a).toFloat())
                }
                FLOWER -> ring(240) { i ->
                    val a = i * 2 * PI / 240
                    val r = 0.455f + 0.045f * cos(a * 10).toFloat()
                    (0.5f + r * cos(a).toFloat()) to (0.5f + r * sin(a).toFloat())
                }
            }
        }
    }

    fun path(r: RectF) = Path().also {
        unit.transform(Matrix().apply { setRectToRect(RectF(0f, 0f, 1f, 1f), r, Matrix.ScaleToFit.FILL) }, it)
    }
}

/** A square of a picture: its centre, and its side as a share of the shorter side. */
data class Window(val x: Float = 0.5f, val y: Float = 0.5f, val part: Float = 1f) {
    fun on(w: Float, h: Float): RectF {
        val side = min(w, h) * part.coerceIn(SMALLEST, 1f)
        val cx = (x * w).coerceIn(side / 2, w - side / 2)
        val cy = (y * h).coerceIn(side / 2, h - side / 2)
        return RectF(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2)
    }

    fun moved(dx: Float, dy: Float, zoom: Float, w: Float, h: Float): Window {
        val r = on(w, h)
        val n = Window((r.centerX() + dx) / w, (r.centerY() + dy) / h, (part * zoom).coerceIn(SMALLEST, 1f))
        val q = n.on(w, h)
        return n.copy(x = q.centerX() / w, y = q.centerY() / h)
    }

    companion object {
        const val SMALLEST = 0.3f
    }
}

data class Crop(val shape: Shape, val window: Window = Window()) {
    fun draw(c: Canvas, b: Bitmap, to: RectF, paint: Paint) {
        val m = Matrix().apply { setRectToRect(window.on(b.width.toFloat(), b.height.toFloat()), to, Matrix.ScaleToFit.FILL) }
        val p = Paint(paint).apply {
            shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(m) }
        }
        c.drawPath(shape.path(to), p)
    }

    fun bake(f: Frames): Frames {
        val done = HashMap<Bitmap, Bitmap>()
        return Frames(
            f.pics.map { b ->
                done.getOrPut(b) {
                    val side = max(1, window.on(b.width.toFloat(), b.height.toFloat()).width().roundToInt())
                    Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also {
                        draw(Canvas(it), b, RectF(0f, 0f, side.toFloat(), side.toFloat()), SMOOTH)
                    }
                }
            },
            f.times,
        )
    }
}
