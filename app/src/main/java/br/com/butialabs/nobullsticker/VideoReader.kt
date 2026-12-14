package br.com.butialabs.nobullsticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Decodes frames in one pass. MediaMetadataRetriever seeks from the last keyframe each time, which can take minutes. */
object VideoReader {
    /** How early a frame may be and still count for a wanted time. */
    private const val NEAR_US = 17_000L

    /** Frames at [times] (ms, ascending), longest side up to [side]. Null when this phone can't decode the video to YUV. */
    fun read(app: Context, uri: Uri, times: List<Int>, side: Int, shape: (Bitmap) -> Bitmap, progress: (Float) -> Unit): List<Bitmap>? {
        val x = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            x.setDataSource(app, uri, null)
            val n = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true } ?: return null
            x.selectTrack(n)
            val f = x.getTrackFormat(n)
            if (hdr(f)) return null
            val turn = if (f.containsKey(MediaFormat.KEY_ROTATION)) f.getInteger(MediaFormat.KEY_ROTATION) else 0
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            x.seekTo(times[0] * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME) ?: return null)
            codec.configure(f, null, null, 0)
            codec.start()
            val out = ArrayList<Bitmap>()
            val info = MediaCodec.BufferInfo()
            val paint = Painter()
            var fed = false
            var idle = 0
            while (out.size < times.size) {
                if (Thread.interrupted()) throw InterruptedException()
                if (!fed) {
                    val i = codec.dequeueInputBuffer(5000)
                    if (i >= 0) {
                        val size = x.readSampleData(codec.input(i), 0)
                        codec.queueInputBuffer(i, 0, max(0, size), max(0L, x.sampleTime), if (size < 0) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        fed = size < 0
                        x.advance()
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && hdr(codec.outputFormat)) return null
                if (o < 0) {
                    // Stuck for seconds: let the slow way do it.
                    if (++idle > 600) return null
                    continue
                }
                idle = 0
                if (info.size > 0 && info.presentationTimeUs + NEAR_US >= times[out.size] * 1000L) {
                    val img = codec.getOutputImage(o) ?: return null
                    if (img.format != ImageFormat.YUV_420_888) return null
                    val b = shape(turned(paint.draw(img, codec.outputFormat, side), turn))
                    while (out.size < times.size && info.presentationTimeUs + NEAR_US >= times[out.size] * 1000L) out += b
                    progress(out.size / times.size.toFloat())
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            // The last frame lasts until the end.
            while (out.isNotEmpty() && out.size < times.size) out += out.last()
            return out.ifEmpty { null }
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("NoBull", "video reader", e)
            return null
        } finally {
            runCatching { codec?.stop() }
            codec?.release()
            x.release()
        }
    }

    private fun hdr(f: MediaFormat) = f.containsKey(MediaFormat.KEY_COLOR_TRANSFER) &&
        f.getInteger(MediaFormat.KEY_COLOR_TRANSFER).let { it == MediaFormat.COLOR_TRANSFER_ST2084 || it == MediaFormat.COLOR_TRANSFER_HLG }

    private fun turned(b: Bitmap, by: Int) = if (by % 360 == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(by.toFloat()) }, true)

    private class Painter {
        private val planes = arrayOfNulls<ByteArray>(3)

        fun draw(img: Image, f: MediaFormat, side: Int): Bitmap {
            val r = img.cropRect
            val k = min(1f, side.toFloat() / max(r.width(), r.height()))
            val (w, h) = max(2, (r.width() * k).roundToInt()) to max(2, (r.height() * k).roundToInt())
            val p = img.planes
            val (y, u, v) = List(3) { i ->
                val b = p[i].buffer
                val a = planes[i]?.takeIf { it.size >= b.remaining() } ?: ByteArray(b.remaining()).also { planes[i] = it }
                b.duplicate().get(a, 0, b.remaining())
                a
            }
            val (yr, yp) = p[0].rowStride to p[0].pixelStride
            val (cr, cp) = p[1].rowStride to p[1].pixelStride
            val (vr, vp) = p[2].rowStride to p[2].pixelStride

            val full = f.containsKey(MediaFormat.KEY_COLOR_RANGE) && f.getInteger(MediaFormat.KEY_COLOR_RANGE) == MediaFormat.COLOR_RANGE_FULL
            val hd = if (f.containsKey(MediaFormat.KEY_COLOR_STANDARD)) f.getInteger(MediaFormat.KEY_COLOR_STANDARD) == MediaFormat.COLOR_STANDARD_BT709
            else min(r.width(), r.height()) >= 720
            // Fixed-point BT.709 and BT.601 coefficients.
            val (low, ky) = if (full) 0 to 1024 else 16 to 1192
            val c = when {
                hd && full -> intArrayOf(1613, 192, 479, 1900)
                hd -> intArrayOf(1836, 218, 546, 2163)
                full -> intArrayOf(1436, 352, 731, 1815)
                else -> intArrayOf(1634, 401, 833, 2066)
            }
            // Average several pixels so thin lines don't break up.
            val many = ceil(1 / k / 1.5f).toInt().coerceIn(1, 4)
            val xs = IntArray(w * many) { r.left + ((it + 0.5f) * r.width() / (w * many)).toInt() }
            val ys = IntArray(h * many) { r.top + ((it + 0.5f) * r.height() / (h * many)).toInt() }
            val px = IntArray(w * h)
            val share = many * many
            for (j in 0 until h) {
                val mid = ys[j * many + many / 2] / 2
                for (i in 0 until w) {
                    var sum = 0
                    for (b in 0 until many) {
                        val row = ys[j * many + b] * yr
                        for (a in 0 until many) sum += y[row + xs[i * many + a] * yp].toInt() and 255
                    }
                    val l = (sum / share - low) * ky
                    val cx = xs[i * many + many / 2] / 2
                    val cb = (u[mid * cr + cx * cp].toInt() and 255) - 128
                    val cv = (v[mid * vr + cx * vp].toInt() and 255) - 128
                    val red = (l + c[0] * cv) shr 10
                    val green = (l - c[1] * cb - c[2] * cv) shr 10
                    val blue = (l + c[3] * cb) shr 10
                    px[j * w + i] = (255 shl 24) or (red.coerceIn(0, 255) shl 16) or (green.coerceIn(0, 255) shl 8) or blue.coerceIn(0, 255)
                }
            }
            return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        }
    }
}
