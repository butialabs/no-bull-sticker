package br.com.butialabs.nobullsticker

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class EngineTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun sample(n: String) = InstrumentationRegistry.getInstrumentation().context.assets.open(n).use { it.readBytes() }

    private fun disc(side: Int, x: Float, y: Float, r: Float, ink: Int, back: Int = 0): Bitmap =
        Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(back)
            Canvas(it).drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink })
        }

    private fun anim(b: ByteArray) = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(b)))

    private fun near(a: Int, b: Int, by: Int = 24) =
        listOf(24, 16, 8, 0).all { abs(((a ushr it) and 255) - ((b ushr it) and 255)) <= by }

    @Test fun cantGoOnline() {
        assertEquals(PackageManager.PERMISSION_DENIED, c.checkSelfPermission("android.permission.INTERNET"))
    }

    @Test fun stillFits() {
        val noise = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val r = Random(1)
        noise.setPixels(IntArray(512 * 512) { r.nextInt() or (255 shl 24) }, 0, 512, 0, 0, 512, 512)
        // Noise is the worst case: it must fit or fail with a message.
        val b = runCatching { Webp.still(noise) }.getOrElse { assertTrue(it is Plain); return }
        assertTrue(b.size < Webp.STILL_MAX)
    }

    @Test fun movingReadsBack() {
        val pics = List(20) { disc(512, 80f + it * 18, 256f, 70f, Color.RED) }
        val b = Webp.moving(20, 83, { pics[it] })
        assertTrue(b.size < Webp.MOVING_MAX)
        assertTrue(Webp.isMoving(b))
        val r = Webp.Reader(b)
        assertEquals(20 * 83, r.times.sum())
        assertTrue(r.times.all { it >= 8 })
        // The platform decoder must agree.
        val d = anim(b)
        assertTrue(d is AnimatedImageDrawable)
        assertEquals(512, d.intrinsicWidth)
        assertEquals(512, d.intrinsicHeight)
        var seen = 0
        r.play(512) { i, take ->
            val p = take()
            assertTrue("middle $i", near(p.getPixel(80 + i * 18, 256), Color.RED, 40))
            if (i > 9) assertTrue("trail $i", Color.alpha(p.getPixel(40, 256)) < 30)
            seen++
            true
        }
        assertEquals(20, seen)
    }

    @Test fun heavyMovingShrinks() {
        val r = Random(5)
        val pics = List(12) {
            Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also { b ->
                val cv = Canvas(b)
                repeat(900) { cv.drawCircle(r.nextFloat() * 512, r.nextFloat() * 512, 14f, Paint().apply { color = r.nextInt() or (255 shl 24) }) }
            }
        }
        val b = Webp.moving(12, 83, { pics[it] })
        assertTrue("${b.size}", b.size < Webp.MOVING_MAX)
        assertTrue(anim(b) is AnimatedImageDrawable)
    }

    @Test fun gifs() {
        val b = sample("t2s.gif")
        val g = Gif(b)
        assertEquals(20, g.times.size)
        assertEquals(2000, g.times.sum())
        // Same pixels as the platform decoder.
        val own = BitmapFactory.decodeByteArray(b, 0, b.size)
        g.play(512) { _, take ->
            val p = take()
            assertEquals(320, p.width)
            for (y in 5 until 200 step 13) for (x in 5 until 320 step 17) assertTrue("$x $y", near(p.getPixel(x, y), own.getPixel(x, y), 2))
            false
        }
    }

    @Test fun paceOfLongOnes() {
        val (list, step) = Media.picks(List(70) { 200 })
        assertTrue(list.size * step <= 10_000)
        assertTrue(list.last() < 50)
        val (short, s2) = Media.picks(List(20) { 100 })
        assertEquals(83, s2)
        assertEquals(24, short.size)
    }

    @Test fun video() {
        val f = File(c.cacheDir, "t.mp4").apply { writeBytes(sample("t4s.mp4")) }
        Video(c, Uri.fromFile(f)).use { v ->
            assertTrue("${v.ms}", abs(v.ms - 4000) < 60)
            val p = v.part(500, 2500) {}
            assertEquals(24, p.pics.size)
            assertEquals(480, p.w)
            assertFalse(p.pics[0].sameAs(p.pics[20]))
        }
    }

    @Test fun wordsAllDraw() {
        for (f in FACES.indices) for (e in Effect.entries) {
            val (b, w, h) = TextArt.render(TextSpec("Olá, ação! 😂\nSegunda", f, 5, e), 2f)
            assertTrue(w > 10 && h > 10 && b.width > 10)
            assertNotNull("face $f $e", Cutout.bounds(b))
        }
    }

    @Test fun emojiAllDraw() {
        assertTrue(Emoji.all.size > 1000)
        val bad = Emoji.all.indices.filter { Cutout.bounds(Emoji.picture(it, 48)) == null }
        assertTrue("$bad", bad.isEmpty())
        assertEquals(36, Emoji.decorations.size)
        assertTrue(Emoji.decorations.all { Cutout.bounds(Emoji.draw(it.svg, 96)) != null })
    }

    @Test fun cutsOutSubject() {
        val b = disc(600, 300f, 280f, 150f, Color.rgb(210, 70, 30), Color.rgb(150, 200, 235))
        val m = Cutout.own(b)
        fun at(x: Int, y: Int) = m[y * 600 + x].toInt() and 255
        assertTrue("middle ${at(300, 280)}", at(300, 280) > 200)
        assertTrue("corner ${at(20, 20)}", at(20, 20) < 40)
        val mask = runBlocking { Cutout.find(b) }!!
        val cut = Cutout.cut(b, mask)!!
        assertTrue("${cut.width}", cut.width in 260..340)
        assertNull(Cutout.cut(b, Cutout.emptyMask(b)))
    }

    /** The rules WhatsApp publishes for sticker packs, asked the way it asks. */
    @Test fun whatsAppRules() {
        val kept = Store.author
        Store.author = "Tester"
        val ids = listOf(false, true).map { moving ->
            val p = Store.newPack("Pack $moving", moving)
            repeat(3) { n ->
                Store.add(
                    p.id,
                    if (moving) Webp.moving(10, 83, { disc(512, 100f + it * 20, 100f * (n + 1), 60f, Color.BLUE) })
                    else Webp.still(disc(512, 256f, 256f, 60f * (n + 1), Color.BLUE)),
                )
            }
            p.id
        }
        try {
            val pi = c.packageManager.getProviderInfo(ComponentName(c, StickerProvider::class.java), 0)
            assertTrue(pi.exported)
            assertEquals("com.whatsapp.sticker.READ", pi.readPermission)
            assertEquals("br.com.butialabs.nobullsticker.stickercontentprovider", pi.authority)
            val root = Uri.parse("content://${pi.authority}")
            for ((k, id) in ids.withIndex()) {
                assertTrue(Regex("[\\w-.,'\\s]+").matches(id))
                c.contentResolver.query(Uri.withAppendedPath(root, "metadata/$id"), null, null, null, null)!!.use { q ->
                    assertTrue(q.moveToFirst())
                    fun s(n: String) = q.getString(q.getColumnIndexOrThrow(n))
                    assertEquals(id, s("sticker_pack_identifier"))
                    assertEquals("Tester", s("sticker_pack_publisher"))
                    assertEquals(k, q.getInt(q.getColumnIndexOrThrow("animated_sticker_pack")))
                    val tray = c.contentResolver.openInputStream(Uri.withAppendedPath(root, "stickers_asset/$id/${s("sticker_pack_icon")}"))!!.use { it.readBytes() }
                    assertTrue(tray.size <= 50 * 1024)
                    val t = BitmapFactory.decodeByteArray(tray, 0, tray.size)
                    assertTrue(t.width in 24..512 && t.width == t.height)
                }
                c.contentResolver.query(Uri.withAppendedPath(root, "stickers/$id"), null, null, null, null)!!.use { q ->
                    assertTrue(q.count in 3..30)
                    while (q.moveToNext()) {
                        val b = c.contentResolver.openInputStream(Uri.withAppendedPath(root, "stickers_asset/$id/${q.getString(0)}"))!!.use { it.readBytes() }
                        assertTrue(b.size <= (if (k == 1) 500 else 100) * 1024)
                        val d = anim(b)
                        assertEquals(512, d.intrinsicWidth)
                        assertEquals(512, d.intrinsicHeight)
                        assertEquals(k == 1, d is AnimatedImageDrawable)
                    }
                }
            }
            c.contentResolver.query(Uri.withAppendedPath(root, "metadata"), null, null, null, null)!!.use { assertTrue(it.count >= 2) }
            assertTrue(runCatching { c.contentResolver.openInputStream(Uri.parse("$root/stickers_asset/${ids[0]}/..%2F..%2Fpacks.json")) }.isFailure)
            assertTrue(Store.packFile(Store[ids[0]]!!).size > 1000)
        } finally {
            ids.forEach { Store.removePack(it) }
            Store.author = kept
        }
    }
}
