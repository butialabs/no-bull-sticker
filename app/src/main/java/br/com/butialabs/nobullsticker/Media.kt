package br.com.butialabs.nobullsticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.Closeable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

interface Moving {
    /** In milliseconds. */
    val times: List<Int>

    /** Calls [see] for each frame, in order, until it returns false. */
    fun play(side: Int, see: (Int, () -> Bitmap) -> Boolean)
}

sealed interface Opened {
    class Still(val pic: Bitmap) : Opened
    class Anim(val frames: Frames, val cutShort: Boolean) : Opened
    class Video(val uri: Uri) : Opened
}

object Media {
    const val PHOTO_SIDE = 1280
    const val MOVING_SIDE = 512

    fun open(app: Context, uri: Uri): Opened {
        val type = app.contentResolver.getType(uri) ?: ""
        if (type.startsWith("video/")) return Opened.Video(uri)
        val b = attempt { app.contentResolver.openInputStream(uri)?.use { it.readBytes() } } ?: throw Plain(R.string.err_open)
        return open(b)
    }

    fun open(b: ByteArray): Opened {
        val anim = moving(b)
        if (anim != null) {
            val total = anim.times.sum()
            return Opened.Anim(pace(anim), total > MOVING_MAX_MS)
        }
        return Opened.Still(still(b))
    }

    fun moving(b: ByteArray): Moving? {
        val m = when {
            b.size > 13 && String(b, 0, 3, Charsets.ISO_8859_1) == "GIF" -> attempt { Gif(b) }
            Webp.isMoving(b) -> Webp.Reader(b)
            else -> null
        }
        return m?.takeIf { it.times.size > 1 }
    }

    fun still(b: ByteArray, side: Int = PHOTO_SIDE): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth <= 0) throw Plain(R.string.err_picture)
        o.inSampleSize = 1
        while (max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= side) o.inSampleSize *= 2
        o.inJustDecodeBounds = false
        o.inPreferredConfig = Bitmap.Config.ARGB_8888
        o.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        var p = BitmapFactory.decodeByteArray(b, 0, b.size, o) ?: throw Plain(R.string.err_picture)
        val how = runCatching { ExifInterface(ByteArrayInputStream(b)) }.getOrNull()
        if (how != null && (how.rotationDegrees != 0 || how.isFlipped)) {
            val m = Matrix()
            if (how.isFlipped) m.postScale(-1f, 1f)
            m.postRotate(how.rotationDegrees.toFloat())
            p = Bitmap.createBitmap(p, 0, 0, p.width, p.height, m, true)
        }
        val out = Render.limit(p, side)
        return if (out.config == Bitmap.Config.ARGB_8888) out else out.copy(Bitmap.Config.ARGB_8888, true)
    }

    /** Resamples to [FPS], fewer for long animations, and drops what is past [MOVING_MAX_MS]. Returns frame indexes and the step. */
    fun picks(times: List<Int>): Pair<List<Int>, Int> {
        var total = 0
        val kept = ArrayList<Int>()
        for ((i, t) in times.withIndex()) {
            if (total + t > MOVING_MAX_MS && i >= 2) break
            total += t
            kept += t
        }
        total = min(total, MOVING_MAX_MS)
        val step = Render.gap(total)
        val starts = kept.runningFold(0) { a, t -> a + t }.dropLast(1)
        val list = (0 until total / step).map { n -> starts.indices.minBy { abs(starts[it] - n * step) } }
        return (if (list.size < 2) listOf(0, kept.lastIndex) else list) to step
    }

    private fun pace(m: Moving): Frames {
        val (list, step) = picks(m.times)
        val want = list.toSet()
        val got = HashMap<Int, Bitmap>()
        m.play(MOVING_SIDE) { i, take ->
            if (i in want) got[i] = take()
            i < list.last()
        }
        val pics = list.mapNotNull { got[it] }
        if (pics.isEmpty()) throw Plain(R.string.err_picture)
        return if (pics.size < 2) Frames.still(pics[0]) else Frames(pics, pics.map { step })
    }
}

/** Slow: use from a background thread. */
class Video(private val app: Context, val uri: Uri) : Closeable {
    private val r = MediaMetadataRetriever()
    val ms: Int
    private val w: Int
    private val h: Int
    val hasSound: Boolean

    init {
        try {
            r.setDataSource(app, uri)
            ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull() ?: 0
            val turned = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0) % 180 != 0
            val a = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val b = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            w = if (turned) b else a
            h = if (turned) a else b
            hasSound = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
        } catch (e: Exception) {
            r.release()
            throw Plain(R.string.err_video)
        }
        if (ms <= 0 || w <= 0) {
            r.release()
            throw Plain(R.string.err_video)
        }
        if (ms > LONGEST) {
            r.release()
            throw Plain(R.string.err_video_long)
        }
    }

    val shape get() = w.toFloat() / h

    fun at(ms: Int, side: Int): Bitmap? {
        val how = MediaMetadataRetriever.OPTION_CLOSEST
        val k = min(1f, side.toFloat() / max(w, h))
        val b = if (Build.VERSION.SDK_INT >= 27) {
            r.getScaledFrameAtTime(ms * 1000L, how, max(2, (w * k).roundToInt()), max(2, (h * k).roundToInt()))
        } else {
            r.getFrameAtTime(ms * 1000L, how)
        } ?: return null
        val c = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
        return Render.limit(c, side)
    }

    /** With a [window], returns only that square. */
    fun part(from: Int, to: Int, window: Window? = null, progress: (Float) -> Unit): Frames {
        val side = if (window == null) Media.MOVING_SIDE
        else (STICKER / (min(w, h) * window.part.coerceIn(Window.SMALLEST, 1f)) * max(w, h)).roundToInt()
        val step = Render.gap(to - from)
        val n = max(2, (to - from) / step)
        val times = List(n) { min(ms - 1, from + it * step) }
        val shape = { b: Bitmap -> if (window == null) b else square(b, window) }
        val pics = VideoReader.read(app, uri, times, side, shape, progress) ?: oneByOne(times, side, shape, progress)
        if (pics.size < 2) throw Plain(R.string.err_video)
        return Frames(pics, pics.map { step })
    }

    internal fun oneByOne(times: List<Int>, side: Int, shape: (Bitmap) -> Bitmap, progress: (Float) -> Unit): List<Bitmap> {
        val pics = ArrayList<Bitmap>()
        for ((i, t) in times.withIndex()) {
            if (Thread.interrupted()) throw InterruptedException()
            (at(t, side)?.let(shape) ?: pics.lastOrNull())?.let { pics += it }
            progress((i + 1f) / times.size)
        }
        return pics
    }

    private fun square(b: Bitmap, window: Window): Bitmap {
        val r = window.on(b.width.toFloat(), b.height.toFloat())
        val side = r.width().roundToInt().coerceIn(1, min(b.width, b.height))
        return Render.limit(
            Bitmap.createBitmap(b, r.left.roundToInt().coerceIn(0, b.width - side), r.top.roundToInt().coerceIn(0, b.height - side), side, side), STICKER,
        )
    }

    override fun close() = r.release()

    companion object {
        const val LONGEST = 60_000
        const val PART_MAX = 5000
        const val PART_MIN = 500
    }
}
