package br.com.butialabs.nobullsticker

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/** Finds the subject with the bundled U2-Net model. Masks are ALPHA_8, opaque where the picture is kept. */
object Cutout {
    private lateinit var app: Context

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Null when nothing stands out from the background. */
    suspend fun find(b: Bitmap): Bitmap? = withContext(Dispatchers.Default) {
        val m = tidyEdge(own(b), b.width, b.height)
        if (m.any { it.toInt() and 255 > 127 }) toMask(m, b.width, b.height) else null
    }

    private const val IN = 320
    private val session: OrtSession by lazy {
        val o = OrtSession.SessionOptions().apply { setIntraOpNumThreads(min(4, Runtime.getRuntime().availableProcessors())) }
        OrtEnvironment.getEnvironment().createSession(app.assets.open("cutout.onnx").use { it.readBytes() }, o)
    }

    fun own(b: Bitmap): ByteArray {
        // Transparent areas count as background.
        val small = Bitmap.createBitmap(IN, IN, Bitmap.Config.ARGB_8888)
        b.setHasMipMap(true)
        Canvas(small).apply {
            drawColor(Color.WHITE)
            drawBitmap(b, null, Rect(0, 0, IN, IN), SMOOTH)
        }
        val px = IntArray(IN * IN).also { small.getPixels(it, 0, IN, 0, 0, IN, IN) }
        val top = max(1, px.maxOf { max(Color.red(it), max(Color.green(it), Color.blue(it))) }).toFloat()
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        val data = FloatBuffer.allocate(3 * IN * IN)
        for (c in 0..2) for (p in px) data.put((((p shr (16 - 8 * c)) and 255) / top - mean[c]) / std[c])
        data.rewind()
        val env = OrtEnvironment.getEnvironment()
        val v = FloatArray(IN * IN)
        OnnxTensor.createTensor(env, data, longArrayOf(1, 3, IN.toLong(), IN.toLong())).use { t ->
            session.run(mapOf(session.inputNames.first() to t)).use { (it[0] as OnnxTensor).floatBuffer.get(v) }
        }
        val (lo, hi) = v.min() to v.max()
        val span = max(1e-6f, hi - lo)
        val low = IntArray(v.size) { ((v[it] - lo) / span * 255).toInt().let { g -> Color.rgb(g, g, g) } }
        val big = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(big).drawBitmap(
            Bitmap.createBitmap(low, IN, IN, Bitmap.Config.ARGB_8888), null, RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), SMOOTH,
        )
        val n = b.width * b.height
        val g = IntArray(n).also { big.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        val a = IntArray(n).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        // Sharpen the edge to avoid a halo.
        return ByteArray(n) {
            val t = (((g[it] and 255) / 255f - 0.35f) / 0.4f).coerceIn(0f, 1f)
            (t * t * (3 - 2 * t) * (a[it] ushr 24)).toInt().toByte()
        }
    }

    /** Erodes by one pixel, then softens with a 3 x 3 average. */
    fun tidyEdge(m: ByteArray, w: Int, h: Int): ByteArray {
        val cut = ByteArray(m.size)
        for (y in 0 until h) for (x in 0 until w) {
            var solid = true
            for (j in max(0, y - 1)..min(h - 1, y + 1)) for (i in max(0, x - 1)..min(w - 1, x + 1)) {
                if (m[j * w + i].toInt() and 255 <= 1) solid = false
            }
            if (solid) cut[y * w + x] = m[y * w + x]
        }
        // Mirrored past the border, so cropped subjects keep their edge.
        fun at(v: Int, n: Int) = if (v < 0) min(1, n - 1) else if (v >= n) max(0, n - 2) else v
        return ByteArray(m.size) {
            val (x, y) = it % w to it / w
            var sum = 0
            for (j in y - 1..y + 1) for (i in x - 1..x + 1) sum += cut[at(j, h) * w + at(i, w)].toInt() and 255
            ((sum * 2 + 9) / 18).toByte()
        }
    }

    fun toMask(m: ByteArray, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val row = b.rowBytes
        b.copyPixelsFromBuffer(ByteBuffer.wrap(if (row == w) m else ByteArray(row * h).also { out ->
            for (y in 0 until h) m.copyInto(out, y * row, y * w, y * w + w)
        }))
        return b
    }

    fun emptyMask(b: Bitmap): Bitmap = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ALPHA_8)

    fun apply(b: Bitmap, mask: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            // Order matters: SRC_IN only touches the pixels it covers.
            drawBitmap(mask, 0f, 0f, null)
            drawBitmap(b, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
        }
        return out
    }

    fun bounds(b: Bitmap): Rect? {
        val (w, h) = b.width to b.height
        val row = IntArray(w)
        val r = Rect(w, h, -1, -1)
        for (y in 0 until h) {
            b.getPixels(row, 0, w, 0, y, w, 1)
            val a = row.indexOfFirst { it ushr 24 > 8 }
            if (a < 0) continue
            r.left = min(r.left, a)
            r.right = max(r.right, row.indexOfLast { it ushr 24 > 8 } + 1)
            r.top = min(r.top, y)
            r.bottom = y + 1
        }
        return r.takeIf { it.right > it.left }
    }

    fun crop(b: Bitmap, r: Rect): Bitmap = Bitmap.createBitmap(b, r.left, r.top, r.width(), r.height())

    fun cut(b: Bitmap, mask: Bitmap): Bitmap? = apply(b, mask).let { p -> bounds(p)?.let { crop(p, it) } }

    suspend fun all(f: Frames, progress: (Float) -> Unit): Frames {
        val cut = LinkedHashMap<Bitmap, Bitmap>()
        val todo = f.pics.distinct()
        for ((i, p) in todo.withIndex()) {
            cut[p] = find(p)?.let { apply(p, it) } ?: Bitmap.createBitmap(p.width, p.height, Bitmap.Config.ARGB_8888)
            progress((i + 1f) / todo.size)
        }
        val r = cut.values.mapNotNull { bounds(it) }.reduceOrNull { a, b -> Rect(a).apply { union(b) } }
            ?: throw Plain(R.string.cut_nothing)
        val small = cut.mapValues { crop(it.value, r) }
        return Frames(f.pics.map { small.getValue(it) }, f.times)
    }
}
