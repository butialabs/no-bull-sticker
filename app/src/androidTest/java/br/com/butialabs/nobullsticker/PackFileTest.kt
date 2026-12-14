package br.com.butialabs.nobullsticker

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class PackFileTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app by lazy { AppState(c.applicationContext as Application) }
    private val made = ArrayList<String>()

    private fun dot(x: Float): ByteArray = Webp.still(Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawCircle(x, 256f, 100f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.RED })
    })

    private fun tone(ms: Int) = ShortArray(Sound.RATE / 1000 * ms) { (sin(it * 2 * PI * 440 / Sound.RATE) * 9000).toInt().toShort() }

    @After fun clean() = made.forEach(Store::removePack)

    private fun open(b: ByteArray) = Import.packFile(app, c, ByteArrayInputStream(b)) {}.packs

    private fun zip(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z -> for ((n, b) in files) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }.toByteArray()

    @Test fun comesBackWhole() {
        val opus = Sound.pack(c, tone(800))
        val m4a = "m4a" to java.io.File.createTempFile("tone", null, c.cacheDir).let { f -> Sound.aac(Sound.tidy(tone(800)), f).also { f.delete() } }
        val id = Store.newPack("Família çã 😀", false).id.also { made += it }
        val sounds = listOf(null, opus, m4a, null)
        sounds.forEachIndexed { i, s -> Store.add(id, dot(150f + 60 * i), s) }
        Store.change(id) { it.copy(author = "Ana", cover = it.stickers[2].id) }
        val p = Store[id]!!
        val file = Store.packFile(p, true)

        val names = ZipInputStream(ByteArrayInputStream(file)).use { z -> generateSequence { z.nextEntry?.name }.toList() }
        assertEquals(listOf("title.txt", "author.txt", "tray.png", "cover.txt", "01.webp", "02.webp", "02.${opus.first}", "03.webp", "03.m4a", "04.webp"), names)

        val new = Store.addPacks(open(file)).single().also { made += it.id }
        assertNotEquals(p.id, new.id)
        assertEquals(p.name, new.name)
        assertEquals("Ana", new.author)
        assertEquals(new.stickers[2].id, new.cover)
        assertEquals(p.stickers.map { it.sound }, new.stickers.map { it.sound })
        for ((a, b) in p.stickers zip new.stickers) {
            assertArrayEquals(Store.file(a.id).readBytes(), Store.file(b.id).readBytes())
            if (a.sound != null) assertArrayEquals(Store.soundFile(a)!!.readBytes(), Store.soundFile(b)!!.readBytes())
        }
        assertTrue(open(Store.packFile(p)).single().stickers.all { it.sound == null })
    }

    /** Cancelling must not pass for a bad file. */
    @Test fun stopsWhenCalledOff() {
        val b = zip("title.txt" to "X".toByteArray(), "01.webp" to dot(200f), "02.webp" to dot(250f))
        for (stopAt in 1..6) {
            var n = 0
            val e = runCatching { Import.packFile(app, c, ByteArrayInputStream(b)) { if (++n == stopAt) throw InterruptedException() } }.exceptionOrNull()
            assertTrue("$stopAt: $e", e is InterruptedException)
        }
    }

    @Test fun countsWhatIsTooMuch() {
        val one = dot(200f)
        val b = zip(*Array(Import.MOST_PICS + 7) { "%03d.webp".format(it) to one })
        val u = Import.packFile(app, c, ByteArrayInputStream(b)) {}
        assertEquals(7, u.left)
        assertEquals(List(Import.MOST_PICS / Store.MOST) { Store.MOST }, u.packs.map { it.stickers.size })
    }

    @Test fun leavesOutBadSounds() {
        val long = java.io.File.createTempFile("tone", null, c.cacheDir).let { f -> Sound.aac(tone(14_000), f).also { f.delete() } }
        val l = open(zip(
            "title.txt" to "X".toByteArray(), "cover.txt" to "99".toByteArray(),
            "01.webp" to dot(200f), "01.opus" to ByteArray(5000) { 7 },
            "02.webp" to dot(250f), "02.m4a" to long,
            "03.webp" to dot(300f), "03.opus" to ByteArray(Sound.BIGGEST + 1),
            "folder/04.webp" to dot(320f), "05.opus" to Sound.pack(c, tone(500)).second,
        )).single()
        assertEquals(4, l.stickers.size)
        assertTrue(l.stickers.all { it.sound == null })
        assertNull(l.cover)
        assertEquals(R.string.err_pack_file, (runCatching { open(zip("a.txt" to ByteArray(3))) }.exceptionOrNull() as Plain).text)
    }

    private fun ByteArrayOutputStream.num(v: Int, n: Int) = repeat(n) { write(v ushr (8 * it)) }

    private fun chunk(tag: String, f: ByteArrayOutputStream.() -> Unit): ByteArray {
        val b = ByteArrayOutputStream().apply(f).toByteArray()
        return ByteArrayOutputStream().apply { write(tag.toByteArray()); num(b.size, 4); write(b); if (b.size % 2 == 1) write(0) }.toByteArray()
    }

    /** A 512 x 512 animation in under 200 bytes, with blank frames of [side]. */
    private fun moving(side: Int) = chunk("RIFF") {
        write("WEBP".toByteArray())
        write(chunk("VP8X") { num(0x12, 4); num(511, 3); num(511, 3) })
        write(chunk("ANIM") { num(0, 6) })
        repeat(2) {
            write(chunk("ANMF") {
                num(0, 6); num(side - 1, 3); num(side - 1, 3); num(100, 3); num(0, 1)
                write(chunk("VP8L") { num(0x2f, 1); num((side - 1) or ((side - 1) shl 14), 4); num((0..4).sumOf { 1 shl (3 + 4 * it) }, 4); num(0, 4) })
            })
        }
    }

    /** Hostile files must not be kept: a bad cover would crash the app each time it opens. */
    @Test fun refusesHostileStickers() {
        fun restore(b: ByteArray): Store.Restored {
            val (pack, id) = List(2) { UUID.randomUUID().toString() }.also { made += it[0] }
            val list = """{"packs":[{"id":"$pack","name":"X","moving":true,"stickers":["$id"]}]}"""
            return Backup.read(c, ByteArrayInputStream(zip("packs.json" to list.toByteArray(), "stickers/$id.webp" to b))) {}
        }
        val good = moving(512)
        assertTrue(good === Import.fit(app, good))
        assertEquals(1, restore(good).stickers)
        for (bad in listOf(moving(16383), good.copyOf(24))) {
            assertNull(attempt { Import.fit(app, bad) })
            assertEquals(0, restore(bad).stickers)
            val id = UUID.randomUUID().toString()
            Store.file(id).writeBytes(bad)
            assertNull(Store.picture(id))
            Store.file(id).delete()
        }
    }

    /** Apps disagree on the MIME type of unknown extensions. */
    @Test fun isOfferedForPackFiles() {
        val me = ComponentName(c, MainActivity::class.java)
        fun opens(uri: String, type: String) = c.packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), type).setPackage(c.packageName), 0)
            .any { it.activityInfo.name == me.className }
        assertTrue(opens("content://com.whatsapp.provider.media/item/12", "application/octet-stream"))
        assertTrue(opens("content://org.telegram.provider/media/Cats.nbs", "text/plain"))
        assertTrue(opens("content://x.y/a.b/My.cats.nbs", "application/zip"))
        assertTrue(!opens("content://x.y/a/photo.jpg", "image/jpeg"))
        assertTrue(!opens("content://x.y/a/other.zip", "application/zip"))
    }
}
