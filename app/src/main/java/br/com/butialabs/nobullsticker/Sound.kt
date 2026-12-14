package br.com.butialabs.nobullsticker

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Sounds are mono PCM at [RATE]. Limits are WhatsApp's. */
object Sound {
    const val RATE = 48_000
    /** WhatsApp allows ten seconds; this leaves room for encoder padding. */
    const val LONGEST = 9_900
    const val SHORTEST = 300
    const val BIGGEST = 1_000_000
    /** Samples in one of the encoder's 20 ms packets. */
    private const val PACKET = 960
    private const val SERIAL = 0x4e42
    /** Rounding, in samples. */
    private const val GAP_MAX = 48
    private const val READ_MAX = 300_000
    private const val LOUDNESS = -20.0

    fun ms(pcm: ShortArray) = (pcm.size * 1000L / RATE).toInt()
    fun part(pcm: ShortArray, from: Int, to: Int): ShortArray =
        pcm.copyOfRange((from.toLong() * RATE / 1000).toInt().coerceIn(0, pcm.size), (to.toLong() * RATE / 1000).toInt().coerceIn(0, pcm.size))

    private fun track(x: MediaExtractor) = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }

    fun read(c: Context, uri: Uri, from: Int = 0, to: Int = READ_MAX, progress: (Float) -> Unit = {}): ShortArray {
        val x = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            x.setDataSource(c, uri, null)
            val n = track(x) ?: throw Plain(R.string.err_no_sound)
            x.selectTrack(n)
            val f = x.getTrackFormat(n)
            x.seekTo(from * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME) ?: throw Plain(R.string.err_sound))
            codec.configure(f, null, null, 0)
            codec.start()
            val total = min(to.toLong(), if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) / 1000 else to.toLong())
            val out = Growing(((total - from).coerceIn(1000, READ_MAX.toLong()) * RATE / 1000).toInt())
            var mix = Mixer(f)
            val info = MediaCodec.BufferInfo()
            var fed = false
            while (true) {
                if (Thread.interrupted()) throw InterruptedException()
                if (!fed) {
                    val i = codec.dequeueInputBuffer(5000)
                    if (i >= 0) {
                        val size = x.readSampleData(codec.input(i), 0)
                        if (size < 0 || x.sampleTime > to * 1000L) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            codec.queueInputBuffer(i, 0, size, x.sampleTime, 0)
                            x.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) mix = Mixer(codec.outputFormat)
                if (o < 0) continue
                if (info.size > 0) {
                    val b = codec.output(o)
                    b.position(info.offset).limit(info.offset + info.size)
                    mix.take(b.order(ByteOrder.nativeOrder()), info.presentationTimeUs / 1000.0, from, to, out)
                    progress(((info.presentationTimeUs / 1000f - from) / (total - from)).coerceIn(0f, 1f))
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            return out.done().also { if (it.size < RATE / 20) throw Plain(R.string.err_no_sound) }
        } catch (e: Plain) {
            throw e
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("NoBull", "sound", e)
            throw Plain(R.string.err_sound)
        } finally {
            runCatching { codec?.stop() }
            codec?.release()
            x.release()
        }
    }

    private class Growing(size: Int) {
        private var a = ShortArray(size)
        var n = 0
        fun add(v: Float) {
            if (n == a.size) a = a.copyOf(a.size + a.size / 2 + 1024)
            a[n++] = v.coerceIn(-32768f, 32767f).toInt().toShort()
        }
        fun done() = a.copyOf(n)
    }

    private class Mixer(f: MediaFormat) {
        private val rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        private val channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        private val float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
        private val step = rate / RATE.toDouble()
        /** Next sample position, relative to the coming buffer. */
        private var at = 0.0
        private var last = 0f

        fun take(b: ByteBuffer, startMs: Double, from: Int, to: Int, out: Growing) {
            val n = b.remaining() / (if (float) 4 else 2) / channels
            val one = FloatArray(n)
            if (float) {
                val v = b.asFloatBuffer()
                for (i in 0 until n) one[i] = sum { v[i * channels + it] * 32767 }
            } else {
                val v = b.asShortBuffer()
                for (i in 0 until n) one[i] = sum { v[i * channels + it].toFloat() }
            }
            while (at <= n - 1) {
                val i = kotlin.math.floor(at).toInt()
                val t = (at - i).toFloat()
                val a = if (i < 0) last else one[i]
                val z = if (i + 1 < n) one[i + 1] else a
                val ms = startMs + at * 1000 / rate
                if (ms >= from && ms < to) out.add(a + (z - a) * t)
                at += step
            }
            at -= n
            if (n > 0) last = one[n - 1]
        }

        private inline fun sum(f: (Int) -> Float): Float {
            var s = 0f
            for (k in 0 until channels) s += f(k)
            return s / channels
        }
    }

    fun tidy(pcm: ShortArray): ShortArray {
        val p = part(pcm, 0, LONGEST)
        val slice = RATE / 20
        val loud = (p.indices step slice).map { s ->
            var e = 0.0
            val end = min(p.size, s + slice)
            for (i in s until end) e += p[i].toDouble() * p[i]
            sqrt(e / max(1, end - s)) / 32768
        }.filter { it > 0.003 }
        if (loud.isEmpty()) return p
        val rms = sqrt(loud.sumOf { it * it } / loud.size)
        val peak = p.maxOf { abs(it.toInt()) } / 32768.0
        val gain = min(10.0.pow(LOUDNESS / 20) / rms, min(0.89 / peak, 12.0))
        val edge = min(RATE / 100, p.size / 2)
        return ShortArray(p.size) {
            val fade = min(1.0, min(it, p.size - 1 - it) / edge.toDouble())
            (p[it] * gain * fade).roundToInt().coerceIn(-32768, 32767).toShort()
        }
    }

    /** Opus where the phone can encode it, AAC elsewhere. */
    fun pack(c: Context, pcm: ShortArray): Pair<String, ByteArray> {
        val p = tidy(pcm)
        val tmp = File.createTempFile("sound", null, c.cacheDir)
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                try {
                    // One packet more, because players skip the encoder's start.
                    encode(p.copyOf((p.size + PACKET - 1) / PACKET * PACKET + PACKET), MediaFormat.MIMETYPE_AUDIO_OPUS, 32_000, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG, tmp)
                    val b = opusMend(tmp.readBytes(), p.size)?.let(::check)
                    if (b != null && opusFits(b)) return "opus" to b
                    android.util.Log.w("NoBull", "opus file is wrong")
                } catch (e: Exception) {
                    android.util.Log.w("NoBull", "opus", e)
                }
            }
            return "m4a" to aac(p, tmp)
        } finally {
            tmp.delete()
        }
    }

    internal fun aac(p: ShortArray, tmp: File): ByteArray {
        encode(p, MediaFormat.MIMETYPE_AUDIO_AAC, 64_000, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4, tmp)
        return check(tmp.readBytes().also(::noEditList))
    }

    private fun check(b: ByteArray) = b.also { if (it.size < 100 || it.size > BIGGEST) throw Plain(R.string.err_sound) }

    /** Whether an imported file really is a sound within WhatsApp's limits. */
    fun fits(c: Context, sound: Pair<String, ByteArray>): Boolean {
        val (end, b) = sound
        fun says(at: Int, text: String) = b.size > at + 4 && String(b, at, 4, Charsets.ISO_8859_1) == text
        if (b.size !in 100..BIGGEST || !(if (end == "opus") says(0, "OggS") else says(4, "ftyp"))) return false
        if (end == "opus" && !opusFits(b)) return false
        val x = MediaExtractor()
        val tmp = File.createTempFile("sound", null, c.cacheDir)
        return try {
            tmp.writeBytes(b)
            x.setDataSource(tmp.path)
            val f = x.getTrackFormat(track(x) ?: return false)
            !f.containsKey(MediaFormat.KEY_DURATION) || f.getLong(MediaFormat.KEY_DURATION) <= 10_000_000
        } catch (e: Exception) {
            false
        } finally {
            x.release()
            tmp.delete()
        }
    }

    private class Page(val time: Long, val end: Boolean, val samples: Int)
    private class Opus(val head: ByteArray, val packets: List<ByteArray>, val pages: List<Page>) {
        val skip = (head[10].toInt() and 255) or ((head[11].toInt() and 255) shl 8)
    }

    /** Null when it isn't a single, whole Ogg Opus stream. */
    private fun opus(b: ByteArray): Opus? {
        fun says(at: Int, text: String) = b.size >= at + text.length && text.indices.all { b[at + it] == text[it].code.toByte() }
        fun u(i: Int) = b[i].toInt() and 255
        if (b.size < 47 || !says(0, "OggS") || !says(28, "OpusHead")) return null
        val all = ArrayList<ByteArray>()
        val pages = ArrayList<Page>()
        val open = ByteArrayOutputStream()
        var going = false
        var i = 0
        while (i < b.size) {
            if (!says(i, "OggS") || i + 27 > b.size || (14..17).any { b[i + it] != b[it] }) return null
            var time = 0L
            for (k in 7 downTo 0) time = (time shl 8) or u(i + 6 + k).toLong()
            val parts = u(i + 26)
            var at = i + 27 + parts
            if (at > b.size) return null
            val before = all.size
            var samples = 0
            for (k in 0 until parts) {
                val n = u(i + 27 + k)
                if (at + n > b.size) return null
                open.write(b, at, n)
                at += n
                going = n == 255
                if (going) continue
                val p = open.toByteArray()
                open.reset()
                // The first two packets are headers.
                if (all.size >= 2) samples += length(p).also { if (it <= 0) return null }
                all += p
            }
            if (all.size > max(before, 2)) pages += Page(time, u(i + 5) and 4 != 0, samples)
            i = at
        }
        if (going || all.size < 3 || all[0].size < 19) return null
        return Opus(all[0], all.drop(2), pages)
    }

    /** WhatsApp allows ten seconds and, on iPhones, no gaps. The other checks are from RFC 7845. */
    internal fun opusFits(b: ByteArray): Boolean {
        val o = opus(b) ?: return false
        val first = o.pages[0]
        if (!o.pages.last().end || (!first.end && first.time < first.samples)) return false
        var last = 0L
        for (p in o.pages) {
            if (p.time < last || p.time - last > p.samples + GAP_MAX) return false
            last = p.time
        }
        return last > o.skip && (last - o.skip) * 1000 / RATE <= 10_000
    }

    /** Android writes the time each packet starts, not ends, and no end mark. This puts the same packets in a correct file. */
    internal fun opusMend(b: ByteArray, samples: Int? = null): ByteArray? {
        val o = opus(b) ?: return null
        val total = o.packets.sumOf { length(it).toLong() }
        val last = o.pages.last()
        val end = when {
            samples != null -> min(total, o.skip + samples.toLong())
            // The last packet may be cut short on purpose.
            last.end && last.time > o.skip && last.time <= total && total - last.time < length(o.packets.last()) -> last.time
            else -> total
        }
        val out = ByteArrayOutputStream()
        var number = 0
        fun page(packets: List<ByteArray>, time: Long, kind: Int) {
            val sizes = packets.flatMap { p -> List(p.size / 255) { 255 } + p.size % 255 }
            val h = ByteBuffer.allocate(27 + sizes.size + packets.sumOf { it.size }).order(ByteOrder.LITTLE_ENDIAN)
            h.put("OggS".toByteArray()).put(0).put(kind.toByte()).putLong(time).putInt(SERIAL).putInt(number++).putInt(0).put(sizes.size.toByte())
            sizes.forEach { h.put(it.toByte()) }
            packets.forEach { h.put(it) }
            h.putInt(22, crc(h.array()))
            out.write(h.array())
        }
        page(listOf(o.head), 0, 2)
        val maker = "No Bull Sticker".toByteArray()
        page(listOf(ByteBuffer.allocate(16 + maker.size).order(ByteOrder.LITTLE_ENDIAN).put("OpusTags".toByteArray()).putInt(maker.size).put(maker).putInt(0).array()), 0, 0)
        val now = ArrayList<ByteArray>()
        var parts = 0
        var time = 0L
        for (p in o.packets) {
            if (time >= end) break
            val n = p.size / 255 + 1
            if (n > 255) return null
            if (now.size == 50 || parts + n > 255) {
                page(now, time, 0)
                now.clear()
                parts = 0
            }
            now += p
            parts += n
            time += length(p)
        }
        page(now, min(time, end), 4)
        return out.toByteArray()
    }

    /** Returns the sound itself if there's nothing to repair. */
    fun mend(sound: Pair<String, ByteArray>): Pair<String, ByteArray> {
        val (end, b) = sound
        if (end != "opus" || opusFits(b)) return sound
        return opusMend(b)?.takeIf(::opusFits)?.let { end to it } ?: sound
    }

    private fun crc(b: ByteArray): Int {
        var r = 0
        for (x in b) {
            r = r xor (x.toInt() shl 24)
            repeat(8) { r = if (r < 0) (r shl 1) xor 0x04c11db7 else r shl 1 }
        }
        return r
    }

    /** Samples in an Opus packet, or 0 if it's broken. See RFC 6716, section 3.1. */
    private fun length(p: ByteArray): Int {
        if (p.isEmpty()) return 0
        val first = p[0].toInt() and 255
        val kind = first shr 3
        val frame = when {
            kind < 12 -> intArrayOf(480, 960, 1920, 2880)[kind and 3]
            kind < 16 -> if (kind and 1 == 0) 480 else 960
            else -> 120 shl (kind and 3)
        }
        return frame * when (first and 3) {
            0 -> 1
            3 -> if (p.size > 1) p[1].toInt() and 63 else 0
            else -> 2
        }
    }

    /** WhatsApp refuses files with an edit list, so this marks it as free space. */
    private fun noEditList(b: ByteArray) {
        fun num(i: Int) = ((b[i].toInt() and 255) shl 24) or ((b[i + 1].toInt() and 255) shl 16) or ((b[i + 2].toInt() and 255) shl 8) or (b[i + 3].toInt() and 255)
        fun walk(from: Int, to: Int) {
            var i = from
            while (i + 8 <= to) {
                val n = num(i)
                if (n < 8 || i + n > to) return
                when (String(b, i + 4, 4, Charsets.ISO_8859_1)) {
                    "moov", "trak" -> walk(i + 8, i + n)
                    "edts" -> "free".toByteArray().copyInto(b, i + 4)
                }
                i += n
            }
        }
        walk(0, b.size)
    }

    internal fun encode(p: ShortArray, mime: String, bits: Int, container: Int, to: File) {
        val f = MediaFormat.createAudioFormat(mime, RATE, 1).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bits)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        }
        val codec = MediaCodec.createEncoderByType(mime)
        val mux = MediaMuxer(to.path, container)
        var track = -1
        try {
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var at = 0
            var fed = false
            while (true) {
                if (!fed) {
                    val i = codec.dequeueInputBuffer(5000)
                    if (i >= 0) {
                        val b = codec.input(i).order(ByteOrder.nativeOrder())
                        val n = min(p.size - at, b.capacity() / 2)
                        b.asShortBuffer().put(p, at, n)
                        fed = at + n >= p.size
                        codec.queueInputBuffer(i, 0, n * 2, at * 1_000_000L / RATE, if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        at += n
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mux.addTrack(codec.outputFormat)
                    mux.start()
                }
                if (o < 0) continue
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) mux.writeSampleData(track, codec.output(o), info)
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            mux.stop()
        } finally {
            runCatching { codec.stop() }
            codec.release()
            runCatching { mux.release() }
        }
    }

    fun wave(pcm: ShortArray, bars: Int): FloatArray {
        val top = max(1, pcm.maxOfOrNull { abs(it.toInt()) } ?: 1).toFloat()
        val size = max(1, pcm.size / bars)
        return FloatArray(bars) { i ->
            var m = 0
            var k = i * size
            while (k < min(pcm.size, (i + 1) * size)) {
                m = max(m, abs(pcm[k].toInt()))
                k += 16
            }
            m / top
        }
    }
}

object Player {
    private var now: AudioTrack? = null

    /** Returns the length in milliseconds. */
    @Synchronized
    fun play(pcm: ShortArray): Int {
        stop()
        if (pcm.isEmpty()) return 0
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(Sound.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
        t.write(pcm, 0, pcm.size)
        t.play()
        now = t
        return Sound.ms(pcm)
    }

    @Synchronized
    fun stop() {
        now?.runCatching { stop() }
        now?.release()
        now = null
    }
}

class Recorder {
    @Volatile var going = true

    @SuppressLint("MissingPermission") // asked for by the screen that starts it
    fun run(level: (Float, Int) -> Unit): ShortArray {
        val least = AudioRecord.getMinBufferSize(Sound.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = AudioRecord(MediaRecorder.AudioSource.MIC, Sound.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(least, 9600) * 2)
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            throw Plain(R.string.err_mic)
        }
        val all = ShortArray((Sound.LONGEST.toLong() * Sound.RATE / 1000).toInt())
        var n = 0
        try {
            r.startRecording()
            while (going && n < all.size) {
                val got = r.read(all, n, min(2400, all.size - n))
                if (got <= 0) break
                var m = 0
                for (i in n until n + got) m = max(m, abs(all[i].toInt()))
                n += got
                level(m / 32768f, (n * 1000L / Sound.RATE).toInt())
            }
        } finally {
            runCatching { r.stop() }
            r.release()
        }
        return all.copyOf(n)
    }
}
