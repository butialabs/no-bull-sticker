package br.com.butialabs.nobullsticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cos
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class PacksAndBorderTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val made = ArrayList<String>()

    private fun dot(x: Float = 256f, ink: Int = Color.RED) = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawCircle(x, 256f, 100f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink })
    }

    private val still by lazy { Webp.still(dot()) }

    private fun pack(n: Int, moving: Boolean = false): Pack {
        val p = Store.newPack("Pack $n", moving)
        made += p.id
        repeat(n) { Store.add(p.id, still, if (it == 0) "opus" to byteArrayOf(1, 2, 3) else null) }
        return Store[p.id]!!
    }

    @After fun clean() = made.forEach(Store::removePack)

    private fun failsWith(text: Int, f: () -> Unit) = assertEquals(text, (runCatching(f).exceptionOrNull() as Plain).text)

    @Test fun movesSome() {
        val (a, b, to) = Triple(pack(3), pack(2), pack(1))
        val ids = setOf(a.stickers[0].id, a.stickers[2].id, b.stickers[1].id, to.stickers[0].id)
        assertEquals(3, Store.move(ids, to.id))
        val now = Store[to.id]!!
        assertEquals(to.stickers[0], now.stickers[0])
        assertEquals(ids, now.stickers.map { it.id }.toSet())
        assertEquals(4, now.stickers.size)
        assertEquals(listOf(a.stickers[1]), Store[a.id]!!.stickers)
        assertEquals(listOf(b.stickers[0]), Store[b.id]!!.stickers)
        assertEquals("opus", now.stickers.first { it.id == a.stickers[0].id }.sound)
        for (s in now.stickers) assertArrayEquals(still, Store.file(s.id).readBytes())
        assertTrue(Store.soundFile(a.stickers[0])!!.exists())
        for (p in listOf(a, b, to)) assertEquals(p.version + 1, Store[p.id]!!.version)
    }

    @Test fun movesAllOrNothing() {
        val (a, full) = pack(3) to pack(28)
        val moving = pack(0, true)
        val before = Store.packs
        failsWith(R.string.err_full) { Store.move(a.stickers.map { it.id }.toSet(), full.id) }
        failsWith(R.string.err_kind) { Store.move(setOf(a.stickers[0].id), moving.id) }
        failsWith(R.string.err_kind) { Store.merge(moving.id, listOf(a.id)) }
        assertEquals(before, Store.packs)
    }

    @Test fun merges() {
        val (a, b) = pack(3) to pack(2)
        val empty = pack(0)
        Store.change(a.id) { it.copy(cover = a.stickers[1].id) }
        assertEquals(0, Store.merge(a.id, listOf(a.id, b.id, empty.id)))
        val now = Store[a.id]!!
        assertEquals(a.stickers + b.stickers, now.stickers)
        assertEquals(a.name, now.name)
        assertEquals(a.stickers[1].id, now.coverId)
        assertNull(Store[b.id])
        assertNull(Store[empty.id])
        for (s in now.stickers) assertTrue(Store.file(s.id).exists())
    }

    @Test fun mergeKeepsWhatDoesntFit() {
        val (a, b) = pack(20) to pack(15)
        assertEquals(5, Store.merge(a.id, listOf(b.id)))
        assertEquals(Store.MOST, Store[a.id]!!.stickers.size)
        assertEquals(b.stickers.takeLast(5), Store[b.id]!!.stickers)
    }

    @Test fun savesToSeveral() {
        val (a, b, full) = Triple(pack(1), pack(0), pack(30))
        Store.addTo(listOf(a.id, b.id), still, "opus" to byteArrayOf(9))
        val (x, y) = Store[a.id]!!.stickers.last() to Store[b.id]!!.stickers.single()
        assertNotEquals(x.id, y.id)
        Store.removeSticker(a.id, x.id)
        assertFalse(Store.file(x.id).exists())
        assertArrayEquals(still, Store.file(y.id).readBytes())
        assertTrue(Store.soundFile(y)!!.exists())
        failsWith(R.string.err_full) { Store.addTo(listOf(b.id, full.id), still) }
        assertEquals(1, Store[b.id]!!.stickers.size)
    }

    @Test fun keepsTheOrder() {
        val (a, b, d) = Triple(pack(1), pack(1), pack(1))
        val mine = listOf(a.id, b.id, d.id)
        fun now() = Store.packs.map { it.id }.filter { it in made }
        assertEquals(mine.reversed(), now())
        Store.order(listOf(b.id, d.id, a.id))
        assertEquals(listOf(b.id, d.id, a.id), now())
        // Saved, without making WhatsApp reload.
        assertEquals(listOf(b.id, d.id, a.id), Store.parse(c.filesDir.resolve("packs.json").readText()).second.map { it.id }.filter { it in made })
        assertEquals(listOf(b, d, a), Store.packs.filter { it.id in made })
        // A pack made during the drag isn't lost, and a deleted one doesn't return.
        val new = pack(1)
        Store.removePack(d.id)
        Store.order(listOf(a.id, d.id, b.id))
        assertEquals(listOf(new.id, a.id, b.id), now())
    }

    @Test fun saysWhatABackupHasNoRoomFor() {
        val p = pack(5)
        val file = java.io.ByteArrayOutputStream().also { Backup.write(it) {} }.toByteArray()
        Store.removeStickers(p.id, p.stickers.take(4).map { it.id }.toSet())
        repeat(28) { Store.add(p.id, still) }
        val r = Backup.read(c, java.io.ByteArrayInputStream(file)) {}
        assertEquals(Store.Restored(0, 1, 3), r)
        assertEquals(Store.MOST, Store[p.id]!!.stickers.size)
        assertEquals(1, p.stickers.take(4).count { Store.file(it.id).exists() })
    }

    @Test fun deletesFromSeveralPacks() {
        val (a, b) = pack(3) to pack(2)
        val other = pack(2)
        Store.change(a.id) { it.copy(cover = a.stickers[0].id) }
        assertEquals(3, Store.removeStickers(setOf(a.stickers[0].id, b.stickers[0].id, b.stickers[1].id), mapOf(a.stickers[0].id to a.stickers[2].id)))
        assertEquals(a.stickers.drop(1), Store[a.id]!!.stickers)
        assertEquals(a.stickers[2].id, Store[a.id]!!.coverId)
        assertEquals(emptyList<Sticker>(), Store[b.id]!!.stickers)
        assertEquals(other, Store[other.id])
        for (s in listOf(a.stickers[0]) + b.stickers) {
            assertFalse(Store.file(s.id).exists())
            assertFalse(Store.soundFile(s)?.exists() == true)
        }
    }

    private fun white(p: Int) = Color.alpha(p) > 240 && Color.red(p) > 240 && Color.green(p) > 240 && Color.blue(p) > 240

    @Test fun borderGoesRound() {
        val l = Layer.picture(Frames.still(dot()))
        val plain = Render.compose(Doc(listOf(l)))
        val b = Render.compose(Doc(listOf(l), border = Edge()))
        val k = Edge().shrink
        val edge = (100 * k).toInt()
        assertEquals(Color.RED, b.getPixel(256, 256))
        for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
            assertTrue("$dx $dy", white(b.getPixel(256 + dx * (edge + 5), 256 + dy * (edge + 5))))
        }
        val shade = b.getPixel(256, 256 + edge + 15)
        assertTrue(Integer.toHexString(shade), Color.alpha(shade) in 10..120 && Color.red(shade) < 60)
        assertEquals(0, b.getPixel(256, 256 + edge + 40))
        assertEquals(0, plain.getPixel(256, 256 + 105))
        assertEquals(Color.RED, plain.getPixel(256, 256 + 97))
    }

    @Test fun borderIsntCutOff() {
        val full = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val b = Render.compose(Doc(listOf(Layer.picture(Frames.still(full))), border = Edge()))
        for (i in listOf(0, 511)) for (j in 0..511) {
            assertTrue(Color.alpha(b.getPixel(i, j)) < 40)
            assertTrue(Color.alpha(b.getPixel(j, i)) < 40)
        }
        assertTrue(white(b.getPixel(14, 256)) && white(b.getPixel(256, 14)) && white(b.getPixel(497, 256)) && white(b.getPixel(256, 497)))
    }

    @Test fun backgroundHasNoBorder() {
        val d = Doc(border = Edge()).add(Layer.fill(listOf(Color.GREEN))).add(Layer.picture(Frames.still(dot())))
        for (x in listOf(d, d.remove(0), d.noBackground(), d.toFront(d.layers.last().id))) assertEquals(Edge(), x.border)
        val b = Render.compose(d)
        assertEquals(Color.GREEN, b.getPixel(0, 0))
        assertEquals(Color.GREEN, b.getPixel(511, 511))
        val haze = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply { eraseColor(0x20ff0000) }
        assertEquals(0, Border.under(haze, Edge()).getPixel(256, 256))
    }

    /** The border as 1.4.0 drew it. */
    private fun oldBorder(pic: Bitmap): Bitmap {
        val side = pic.width
        val k = side / CANVAS
        fun grown(b: Bitmap, r: Float, from: Double) = b.copy(Bitmap.Config.ARGB_8888, true).also {
            val c = Canvas(it)
            for (i in 0 until 12) {
                val a = from + i * 2 * Math.PI / 12
                c.drawBitmap(b, (r * cos(a)).toFloat(), (r * sin(a)).toFloat(), SMOOTH)
            }
        }
        val solid = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val white = ColorMatrixColorFilter(floatArrayOf(0f, 0f, 0f, 0f, 255f, 0f, 0f, 0f, 0f, 255f, 0f, 0f, 0f, 0f, 255f, 0f, 0f, 0f, 3f, -255f))
        Canvas(solid).drawBitmap(pic, 0f, 0f, Paint().apply { colorFilter = white })
        val rim = grown(grown(solid, 4 * k, 0.0), 4 * k, Math.PI / 12)
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val at = IntArray(2)
        val shade = rim.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(4 * k, BlurMaskFilter.Blur.NORMAL) }, at)
        Canvas(out).apply {
            drawBitmap(shade, at[0].toFloat(), at[1] + 2 * k, Paint().apply { color = 0x59000000 })
            drawBitmap(rim, 0f, 0f, null)
        }
        return out
    }

    @Test fun usualBorderIsTheOldOne() {
        assertEquals(14f, Edge().room, 0f)
        val pic = Emoji.picture(Emoji.longestMatch("🐶", 0)!!.first, 384)
        assertTrue(oldBorder(pic).sameAs(Border.under(pic, Edge())))
    }

    @Test fun borderTakesSizeAndColours() {
        val l = Layer.picture(Frames.still(dot()))
        val e = Edge(20f, Color.GREEN, 12f, Color.BLUE)
        val b = Render.compose(Doc(listOf(l), e))
        val out = 256 + (100 * e.shrink).toInt()
        assertEquals(Color.RED, b.getPixel(256, 256))
        assertEquals(Color.GREEN, b.getPixel(out + 5, 256))
        assertEquals(Color.GREEN, b.getPixel(out + 22, 256))
        val shade = b.getPixel(256, out + 40)
        assertTrue(Integer.toHexString(shade), Color.alpha(shade) > 40 && Color.blue(shade) > 200 && Color.red(shade) < 20)
        val none = Edge(0f, Color.GREEN, 0f, Color.BLUE)
        assertEquals(1f, none.shrink, 0f)
        assertTrue(Render.compose(Doc(listOf(l), none)).sameAs(Render.compose(Doc(listOf(l)))))
    }

    /** A wide rim has no holes round a thin line, and the biggest border still fits. */
    @Test fun widestBorder() {
        val e = Edge(Edge.SIZE_MAX, Color.WHITE, Edge.SHADOW_MAX, Color.BLACK)
        val thin = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also { Canvas(it).drawRect(255f, 100f, 258f, 412f, Paint().apply { color = Color.RED }) }
        val rim = Border.under(thin, e)
        for (y in 100..412) for (x in 256 - 33..256 + 33) assertTrue("$x $y", Color.alpha(rim.getPixel(x, y)) > 250)
        val full = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val moving = Frames(listOf(full, full), listOf(83, 83))
        for (f in listOf(Frames.still(full), moving)) {
            val b = Render.compose(Doc(listOf(Layer.picture(f)), e))
            for (i in listOf(0, 511)) for (j in 0..511) assertTrue("$i $j", Color.alpha(b.getPixel(i, j)) < 40 && Color.alpha(b.getPixel(j, i)) < 40)
        }
    }

    @Test fun removesSeveral() {
        val (x, y, z) = Triple(pack(4), pack(2), pack(1))
        val gone = setOf(x.stickers[0].id, x.stickers[2].id)
        assertEquals(2, Store.removeStickers(x.id, gone + y.stickers[0].id))
        assertEquals(listOf(x.stickers[1], x.stickers[3]), Store[x.id]!!.stickers)
        assertEquals(x.version + 1, Store[x.id]!!.version)
        assertEquals(2, Store[y.id]!!.stickers.size)
        for (s in x.stickers) assertEquals(s.id !in gone, Store.file(s.id).exists())
        assertFalse(Store.soundFile(x.stickers[0])!!.exists())
        assertEquals(0, Store.removeStickers(x.id, gone))
        assertEquals(2, Store.removePacks(setOf(x.id, z.id, "nobody")))
        assertNull(Store[x.id])
        assertNull(Store[z.id])
        assertEquals(y, Store[y.id])
        for (s in x.stickers + z.stickers) assertFalse(Store.file(s.id).exists())
        for (s in y.stickers) assertTrue(Store.file(s.id).exists())
    }

    @Test fun movingWithBorder() {
        val f = Frames(List(24) { dot(130f + it * 10) }, List(24) { 83 })
        val d = Doc(listOf(Layer.picture(f)), border = Edge())
        val t = System.nanoTime()
        repeat(10) { Render.compose(d, ms = it * 83L) }
        Log.i("NoBull", "ten bordered pictures: ${(System.nanoTime() - t) / 1_000_000} ms")
        val (n, step) = Render.timeline(d)
        val w = Webp.moving(n, step, { Render.compose(d, ms = it * step.toLong()) })
        Log.i("NoBull", "bordered animation: $n pictures, ${w.size} bytes, ${(System.nanoTime() - t) / 1_000_000} ms")
        assertTrue("${w.size}", Webp.isMoving(w) && w.size <= 500 * 1024)
    }
}
