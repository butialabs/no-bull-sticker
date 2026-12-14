package br.com.butialabs.nobullsticker

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Build
import java.io.ByteArrayOutputStream
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/** An error whose message is shown to the user. */
class Plain(val text: Int) : Exception()

object Webp {
    const val STILL_MAX = 102_400
    const val MOVING_MAX = 512_000
    private val TRIES = listOf(75, 55, 35, 18)

    @Suppress("DEPRECATION")
    private fun lossy(b: Bitmap, q: Int): ByteArray = ByteArrayOutputStream().also {
        b.compress(if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP, q, it)
    }.toByteArray()

    fun still(b: Bitmap): ByteArray {
        for (q in 100 downTo 0 step 10) lossy(b, q).let { if (it.size < STILL_MAX) return it }
        throw Plain(R.string.err_still_size)
    }

    private class Part(val x: Int, val y: Int, val pic: Bitmap, var ms: Int)

    /** Lowers quality, then drops frames, until it fits. [next] gives frames on demand to save memory. */
    fun moving(count: Int, ms: Int, next: (Int) -> Bitmap, progress: (Float) -> Unit = {}): ByteArray {
        if (count < 2) throw Plain(R.string.err_two_frames)
        if (count * ms > MOVING_MAX_MS) throw Plain(R.string.err_too_long)
        val pool = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors().coerceIn(2, 6))
        try {
            var every = 1
            while (true) {
                val parts = changes((0 until count step every).map { it to min(every, count - it) * ms }, next) {
                    progress(it * 0.5f)
                }
                for ((i, q) in TRIES.withIndex()) {
                    val files = pool.invokeAll(parts.map { Callable { lossy(it.pic, q) } }).map { it.get() }
                    progress(0.5f + 0.5f * (i + 1) / TRIES.size)
                    val out = join(STICKER, parts, files)
                    if (out.size <= MOVING_MAX) return out
                }
                if (count / every <= 8) throw Plain(R.string.err_moving_size)
                every *= 2
            }
        } finally {
            pool.shutdown()
        }
    }

    /** Crops each frame to what changed since the last one. */
    private fun changes(list: List<Pair<Int, Int>>, next: (Int) -> Bitmap, progress: (Float) -> Unit): List<Part> {
        val out = ArrayList<Part>()
        var old: IntArray? = null
        for ((n, e) in list.withIndex()) {
            val (i, ms) = e
            val b = next(i)
            val (w, h) = b.width to b.height
            val now = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
            val before = old
            old = now
            progress((n + 1f) / list.size)
            if (before == null) {
                out += Part(0, 0, b, ms)
                continue
            }
            var (x0, y0) = w to h
            var (x1, y1) = -1 to -1
            for (y in 0 until h) {
                val row = y * w
                var x = 0
                while (x < w && before[row + x] == now[row + x]) x++
                if (x == w) continue
                var r = w - 1
                while (before[row + r] == now[row + r]) r--
                x0 = min(x0, x)
                x1 = max(x1, r)
                y0 = min(y0, y)
                y1 = y
            }
            if (x1 < 0) {
                // Nothing changed: extend the last frame, but always keep two.
                if (out.size > 1 || n < list.lastIndex) {
                    out.last().ms += ms
                    continue
                }
                x0 = 0; y0 = 0; x1 = 1; y1 = 1
            }
            // The format stores offsets halved.
            x0 -= x0 % 2
            y0 -= y0 % 2
            out += Part(x0, y0, Bitmap.createBitmap(b, x0, y0, x1 - x0 + 1, y1 - y0 + 1), ms)
        }
        if (out.size < 2) {
            // A still passed as an animation: split its time in two.
            val one = out[0]
            val half = one.ms / 2
            one.ms -= half
            out += Part(0, 0, one.pic, half)
        }
        return out
    }

    private fun ByteArrayOutputStream.num(v: Int, bytes: Int) = repeat(bytes) { write(v ushr (8 * it)) }
    private fun ByteArrayOutputStream.chunk(tag: String, body: ByteArray) {
        write(tag.toByteArray())
        num(body.size, 4)
        write(body)
        if (body.size % 2 == 1) write(0)
    }

    private fun num(b: ByteArray, at: Int, bytes: Int) = (0 until bytes).sumOf { (b[at + it].toInt() and 255) shl (8 * it) }

    private fun chunks(b: ByteArray, from: Int, to: Int, f: (String, Int, Int) -> Unit) {
        var at = from
        while (at + 8 <= to) {
            val n = num(b, at + 4, 4)
            if (n < 0 || at + 8 + n > to) return
            f(String(b, at, 4, Charsets.ISO_8859_1), at + 8, n)
            at += 8 + n + n % 2
        }
    }

    /** Loops for ever, without blending. */
    private fun join(side: Int, parts: List<Part>, files: List<ByteArray>): ByteArray {
        val body = ByteArrayOutputStream()
        body.write("WEBP".toByteArray())
        body.chunk("VP8X", ByteArrayOutputStream().apply {
            num(0x12, 4) // moving, with see-through parts
            num(side - 1, 3)
            num(side - 1, 3)
        }.toByteArray())
        body.chunk("ANIM", ByteArray(6))
        for ((p, f) in parts.zip(files)) {
            body.chunk("ANMF", ByteArrayOutputStream().apply {
                num(p.x / 2, 3)
                num(p.y / 2, 3)
                num(p.pic.width - 1, 3)
                num(p.pic.height - 1, 3)
                num(p.ms, 3)
                num(2, 1)
                chunks(f, 12, f.size) { tag, at, n ->
                    if (tag == "ALPH" || tag == "VP8 " || tag == "VP8L") chunk(tag, f.copyOfRange(at, at + n))
                }
            }.toByteArray())
        }
        return ByteArrayOutputStream().apply { chunk("RIFF", body.toByteArray()) }.toByteArray()
    }

    fun isMoving(b: ByteArray) =
        b.size >= 30 && String(b, 8, 8, Charsets.ISO_8859_1) == "WEBPVP8X" && b[20].toInt() and 2 != 0

    /** Whether an untrusted file is a WebP of exactly sticker size, checked without decoding it. */
    fun isSticker(b: ByteArray): Boolean {
        if (!isWebp(b)) return false
        if (isMoving(b)) return attempt { Reader(b).side } == STICKER
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        return o.outWidth == STICKER && o.outHeight == STICKER
    }

    fun isWebp(b: ByteArray) = b.size > 20 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP"

    /** The JSON that WhatsApp and sticker makers store in EXIF: pack id, name and publisher. */
    fun label(b: ByteArray): org.json.JSONObject? {
        var out: org.json.JSONObject? = null
        chunks(b, 12, b.size) { tag, at, n ->
            if (tag == "EXIF" && out == null) {
                val t = String(b, at, n, Charsets.UTF_8)
                val from = t.indexOf('{')
                val to = t.lastIndexOf('}')
                if (from >= 0 && to > from) out = runCatching { org.json.JSONObject(t.substring(from, to + 1)) }.getOrNull()
            }
        }
        return out
    }

    /** Hash of the image data alone, so metadata doesn't matter. */
    fun core(b: ByteArray): String {
        val d = java.security.MessageDigest.getInstance("SHA-256")
        chunks(b, 12, b.size) { tag, at, n ->
            if (tag == "ANMF" || tag == "ALPH" || tag == "VP8 " || tag == "VP8L") {
                d.update(tag.toByteArray())
                d.update(b, at, n)
            }
        }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    private class Shot(val x: Int, val y: Int, val w: Int, val h: Int, val ms: Int, val flags: Int, val at: Int, val size: Int)

    class Reader(private val b: ByteArray) : Moving {
        private val w = num(b, 24, 3) + 1
        private val h = num(b, 27, 3) + 1
        val side = if (w == h) w else 0
        private val shots = ArrayList<Shot>().also { list ->
            chunks(b, 12, b.size) { tag, at, n ->
                if (tag == "ANMF" && n > 16) list += Shot(
                    num(b, at, 3) * 2, num(b, at + 3, 3) * 2, num(b, at + 6, 3) + 1, num(b, at + 9, 3) + 1,
                    num(b, at + 12, 3), b[at + 15].toInt(), at + 16, n - 16,
                )
            }
            // A tiny file can claim frames that take gigabytes to decode.
            if (list.any { it.x + it.w > w || it.y + it.h > h }) throw Plain(R.string.err_picture)
        }
        override val times = shots.map { it.ms }

        override fun play(side: Int, see: (Int, () -> Bitmap) -> Boolean) {
            if (w.toLong() * h > 16_000_000) return
            val page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(page)
            val clear = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
            val over = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
            for ((i, s) in shots.withIndex()) {
                val one = ByteArrayOutputStream().apply {
                    chunk("RIFF", ByteArrayOutputStream().apply {
                        write("WEBP".toByteArray())
                        chunk("VP8X", ByteArrayOutputStream().apply { num(0x10, 4); num(s.w - 1, 3); num(s.h - 1, 3) }.toByteArray())
                        write(b, s.at, s.size)
                    }.toByteArray())
                }.toByteArray()
                val pic = BitmapFactory.decodeByteArray(one, 0, one.size)
                if (pic != null) c.drawBitmap(pic, s.x.toFloat(), s.y.toFloat(), if (s.flags and 2 != 0) over else null)
                if (!see(i) { snapshot(page, side) }) return
                if (s.flags and 1 != 0) c.drawRect(s.x.toFloat(), s.y.toFloat(), s.x + s.w.toFloat(), s.y + s.h.toFloat(), clear)
            }
        }
    }

    fun snapshot(page: Bitmap, side: Int): Bitmap {
        val s = Render.limit(page, side)
        return if (s === page) page.copy(Bitmap.Config.ARGB_8888, false) else s
    }
}
