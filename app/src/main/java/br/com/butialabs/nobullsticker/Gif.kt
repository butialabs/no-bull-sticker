package br.com.butialabs.nobullsticker

import android.graphics.Bitmap

class Gif(private val b: ByteArray) : Moving {
    private class Shot(
        val x: Int, val y: Int, val w: Int, val h: Int, val ms: Int, val clear: Int, val after: Int,
        val colors: IntArray, val woven: Boolean, val data: Int,
    )

    private val w = u16(6)
    private val h = u16(8)
    private val shots = ArrayList<Shot>()
    override val times: List<Int>

    private fun u8(i: Int) = if (i < b.size) b[i].toInt() and 255 else 0
    private fun u16(i: Int) = u8(i) or (u8(i + 1) shl 8)
    private fun palette(at: Int, n: Int) =
        IntArray(n) { (255 shl 24) or (u8(at + it * 3) shl 16) or (u8(at + it * 3 + 1) shl 8) or u8(at + it * 3 + 2) }

    private fun skip(from: Int): Int {
        var at = from
        while (at < b.size && u8(at) != 0) at += u8(at) + 1
        return at + 1
    }

    init {
        require(w in 1..8192 && h in 1..8192 && w.toLong() * h <= 16_000_000)
        var at = 13
        var shared = IntArray(0)
        if (u8(10) and 0x80 != 0) {
            val n = 2 shl (u8(10) and 7)
            shared = palette(at, n)
            at += n * 3
        }
        var ms = 100
        var clear = -1
        var after = 0
        while (at < b.size) {
            when (u8(at)) {
                0x21 -> {
                    if (u8(at + 1) == 0xF9) {
                        val f = u8(at + 3)
                        ms = u16(at + 4) * 10
                        if (ms < 11) ms = 100 // browsers treat "as fast as possible" this way
                        clear = if (f and 1 != 0) u8(at + 6) else -1
                        after = (f shr 2) and 7
                    }
                    at = skip(at + 2)
                }
                0x2C -> {
                    val f = u8(at + 9)
                    val head = at
                    at += 10
                    var colors = shared
                    if (f and 0x80 != 0) {
                        val n = 2 shl (f and 7)
                        colors = palette(at, n)
                        at += n * 3
                    }
                    shots += Shot(u16(head + 1), u16(head + 3), u16(head + 5), u16(head + 7), ms, clear, after, colors, f and 0x40 != 0, at)
                    at = skip(at + 1)
                    ms = 100
                    clear = -1
                    after = 0
                }
                else -> break
            }
        }
        require(shots.isNotEmpty())
        times = shots.map { it.ms }
    }

    override fun play(side: Int, see: (Int, () -> Bitmap) -> Boolean) {
        val page = IntArray(w * h)
        for ((i, s) in shots.withIndex()) {
            val keep = if (s.after == 3) page.copyOf() else null
            val px = unpack(s)
            for (row in 0 until s.h) {
                val y = s.y + if (s.woven) weave(row, s.h) else row
                if (y >= h) continue
                for (col in 0 until s.w) {
                    val x = s.x + col
                    val c = px[row * s.w + col].toInt() and 255
                    if (x < w && c != s.clear && c < s.colors.size) page[y * w + x] = s.colors[c]
                }
            }
            if (!see(i) { Webp.snapshot(Bitmap.createBitmap(page, w, h, Bitmap.Config.ARGB_8888), side) }) return
            when (s.after) {
                2 -> for (y in s.y until minOf(h, s.y + s.h)) {
                    if (s.x < w) page.fill(0, y * w + s.x, y * w + minOf(w, s.x + s.w))
                }
                3 -> keep?.copyInto(page)
            }
        }
    }

    /** Row of the nth stored line of an interlaced frame. */
    private fun weave(n: Int, h: Int): Int {
        val a = (h + 7) / 8
        val c = a + (h + 3) / 8
        val d = c + (h + 1) / 4
        return when {
            n < a -> n * 8
            n < c -> (n - a) * 8 + 4
            n < d -> (n - c) * 4 + 2
            else -> (n - d) * 2 + 1
        }
    }

    private fun unpack(s: Shot): ByteArray {
        val out = ByteArray(s.w * s.h)
        val first = u8(s.data).coerceIn(1, 11)
        val reset = 1 shl first
        val before = IntArray(4096)
        val last = ByteArray(4096) { it.toByte() }
        val stack = ByteArray(4097)
        var size = first + 1
        var next = reset + 2
        var old = -1
        var start = 0
        var bits = 0
        var have = 0
        var n = 0
        var at = s.data + 1
        var left = u8(at++)
        while (n < out.size) {
            while (have < size) {
                if (left == 0) return out
                bits = bits or (u8(at++) shl have)
                have += 8
                if (--left == 0) left = u8(at++)
            }
            val code = bits and ((1 shl size) - 1)
            bits = bits ushr size
            have -= size
            if (code == reset) {
                size = first + 1
                next = reset + 2
                old = -1
                continue
            }
            if (code == reset + 1 || code > next || (old < 0 && code > reset)) return out
            var c = code
            var top = 0
            if (code == next) {
                stack[top++] = start.toByte()
                c = old
            }
            while (c > reset && top < 4096) {
                stack[top++] = last[c]
                c = before[c]
            }
            start = c and 255
            stack[top++] = start.toByte()
            while (top > 0 && n < out.size) out[n++] = stack[--top]
            if (old >= 0 && next < 4096) {
                before[next] = old
                last[next] = start.toByte()
                next++
                if (next == 1 shl size && size < 12) size++
            }
            old = code
        }
        return out
    }
}
