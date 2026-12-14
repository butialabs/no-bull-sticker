package br.com.butialabs.nobullsticker

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class RepeatsTest {
    private val made = ArrayList<String>()

    @After fun clean() = Store.removePacks(made.toSet()).let {}

    private fun meme(words: String, emoji: Int = 5, ink: Int = 0, size: Float = 1.5f) = Render.compose(
        Doc(border = Edge()).add(Layer.picture(Frames.still(Emoji.picture(emoji, 512))).copy(y = 150f, scale = 0.78f))
            .add(Layer.words(TextSpec(words, 0, ink, Effect.OUTLINE)).copy(y = 296f, scale = size)),
    )

    @Suppress("DEPRECATION")
    private fun file(b: Bitmap, q: Int) = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.WEBP, q, it) }.toByteArray()

    private fun marked(b: ByteArray, words: String): ByteArray {
        val exif = ("Exif" + words).toByteArray().let { if (it.size % 2 == 0) it else it + 0 }
        fun num(n: Int) = ByteArray(4) { (n ushr 8 * it).toByte() }
        val out = b + "EXIF".toByteArray() + num(exif.size) + exif
        num(out.size - 8).copyInto(out, 4)
        return out
    }

    private fun look(b: ByteArray) = Repeats.look("x") { b }!!
    private fun same(a: ByteArray, b: ByteArray) = Repeats.same(look(a), look(b))

    @Test fun findsTheSamePicture() {
        val b = meme("bom dia")
        val good = file(b, 100)
        val tagged = marked(good, "{\"sticker-pack-name\":\"outro\"}")
        assertEquals(Webp.core(good), Webp.core(tagged))
        assertTrue(same(good, tagged))
        for (q in listOf(90, 60, 30, 10)) {
            Log.i("NoBull", "quality $q: ${Repeats.apart(look(good).first, look(file(b, q)).first)}")
            assertTrue("quality $q", same(good, file(b, q)))
        }
        val again = Store.first(file(b, 50))!!
        assertTrue(same(good, file(again, 50)))
    }

    @Test fun tellsLookalikesApart() {
        val one = file(meme("bom dia"), 90)
        val others = mapOf(
            "other words" to meme("boa dia"), "other word" to meme("bom dio"), "other colour" to meme("bom dia", ink = 7), "other face" to meme("bom dia", 6),
            "small words" to meme("bom dia", size = 1.3f),
            "mirrored" to meme("bom dia").let { Bitmap.createBitmap(it, 0, 0, 512, 512, Matrix().apply { setScale(-1f, 1f, 256f, 256f) }, true) },
        )
        for ((name, b) in others) {
            Log.i("NoBull", "$name: ${Repeats.apart(look(one).first, look(file(b, 90)).first)}")
            assertFalse(name, same(one, file(b, 90)))
        }
        val small = file(meme("sim", size = 0.8f), 90)
        assertFalse(same(small, file(meme("nao", size = 0.8f), 90)))
    }

    private fun dot(x: Float, ink: Int = Color.RED) = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawCircle(x, 256f, 90f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink })
    }

    @Test fun comparesMovingOnes() {
        fun clip(n: Int = 10, ms: Int = 100, x: (Int) -> Float) = Webp.moving(n, ms, { dot(x(it)) })
        val a = clip { 100f + 30 * it }
        assertTrue(same(a, clip { 100f + 30 * it }))
        assertFalse(same(a, clip { 100f + 10 * it }))
        assertFalse(same(a, clip(ms = 200) { 100f + 30 * it }))
        assertFalse(same(a, file(dot(100f), 90)))
        val b = Webp.moving(10, 100, { i -> dot(100f + 30 * i, 0xFFFC0202.toInt()) })
        assertFalse(Webp.core(a) == Webp.core(b))
        assertTrue(same(a, b))
    }

    private fun pack(name: String, vararg files: ByteArray, sound: Int = -1): Pack {
        val p = Store.newPack(name, false)
        made += p.id
        files.forEachIndexed { i, f -> Store.add(p.id, f, if (i == sound) "opus" to byteArrayOf(1, 2) else null) }
        return Store[p.id]!!
    }

    @Test fun choosesWhichOneStays() {
        val (a, b, c) = Triple(file(meme("um"), 90), file(meme("dois", 8), 90), file(meme("tres", 12), 90))
        val x = pack("X", a, b, file(meme("um"), 60), a, sound = 2)
        Store.change(x.id) { it.copy(cover = x.stickers[0].id) }
        val y = pack("Y", b, c, c)
        Store.change(y.id) { it.copy(cover = y.stickers[2].id) }
        fun find(vararg p: Pack) = runBlocking { Repeats.find(p.map { Store[it.id]!! }) {} }
        val one = find(x).single()
        assertEquals(listOf(0, 2, 3), one.all.map { it.at })
        // A sound counts for more than being the cover.
        assertEquals(2, one.best.at)
        assertEquals(listOf(0, 3), one.spare.map { it.at })
        val all = find(x, y).associateBy { it.all[0].sticker.id }
        assertEquals(setOf(x.stickers[0].id, x.stickers[1].id, y.stickers[1].id), all.keys)
        // Copies across packs are found but not preselected.
        assertEquals(emptyList<Twin>(), all.getValue(x.stickers[1].id).spare)
        assertEquals(y.stickers[2].id, all.getValue(y.stickers[1].id).best.sticker.id)
        assertEquals(emptyList<Alike>(), find(pack("Z", a, b)))
    }

    @Test fun looksThroughHundreds() {
        val files = List(60) { file(meme("n $it", it * 7), 90) }
        repeat(17) { p -> pack("Big $p", *Array(30) { files[(p * 30 + it) % 60] }) }
        val t = System.currentTimeMillis()
        val found = runBlocking { Repeats.find(Store.packs.filter { it.id in made }) {} }
        val took = System.currentTimeMillis() - t
        Log.i("NoBull", "510 stickers: $took ms")
        assertEquals(60, found.size)
        assertEquals(510, found.sumOf { it.all.size })
        assertTrue("$took ms", took < 60_000)
    }
}
