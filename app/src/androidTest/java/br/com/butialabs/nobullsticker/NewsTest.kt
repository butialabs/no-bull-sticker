package br.com.butialabs.nobullsticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class NewsTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun sample(n: String) = InstrumentationRegistry.getInstrumentation().context.assets.open(n).use { it.readBytes() }
    private val app by lazy {
        var s: AppState? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { s = AppState(c.applicationContext as App) }
        s!!
    }

    private fun dot(x: Float = 256f, ink: Int = Color.RED, side: Int = 512) = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawCircle(x, side / 2f, side / 5f, Paint().apply { color = ink })
    }

    private fun tone(ms: Int, loud: Double = 0.1) = ShortArray(Sound.RATE / 1000 * ms) { (sin(it * 2 * PI * 440 / Sound.RATE) * 32767 * loud).toInt().toShort() }

    private fun packOf(moving: Boolean, n: Int, sound: Boolean = false): Pack {
        val p = Store.newPack("Teste ção $moving", moving)
        repeat(n) { i ->
            val b = if (moving) Webp.moving(4, 100, { dot(100f + it * 60 + i) }) else Webp.still(dot(150f + i * 40))
            Store.add(p.id, b, if (sound && i == 0) Sound.pack(c, tone(1000)) else null)
        }
        return Store[p.id]!!
    }

    @Test fun shapesCut() {
        val wide = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(Color.GREEN)
            Canvas(it).drawRect(0f, 0f, 400f, 400f, Paint().apply { color = Color.RED })
        }
        for (s in Shape.entries.drop(1)) {
            val l = Layer.picture(Frames.still(wide), crop = Crop(s, Window(0f, 0.5f)))
            val b = Render.compose(Doc(listOf(l)))
            assertEquals("$s", Color.RED, b.getPixel(256, 256))
            val edge = Cutout.bounds(b)!!
            assertTrue("$s $edge", edge.width() >= 440 && edge.height() >= 440)
            if (s != Shape.SQUARE) assertEquals("$s", 0, Color.alpha(b.getPixel(2, 2)))
            assertTrue(l.hit(180f, 180f))
        }
        val round = Render.compose(Doc(listOf(Layer.picture(Frames.still(wide), crop = Crop(Shape.CIRCLE)))))
        assertEquals(0, Color.alpha(round.getPixel(60, 60)))
        assertEquals(255, Color.alpha(round.getPixel(90, 90)))
        val baked = Crop(Shape.CIRCLE).bake(Frames.still(wide))
        assertEquals(400, baked.w)
        assertEquals(0, Color.alpha(baked.pics[0].getPixel(3, 3)))
    }

    @Test fun windowStaysInside() {
        var w = Window()
        w = w.moved(5000f, -5000f, 0.5f, 800f, 400f)
        val r = w.on(800f, 400f)
        assertEquals(200f, r.width(), 0.5f)
        assertEquals(800f, r.right, 0.5f)
        assertEquals(0f, r.top, 0.5f)
        assertEquals(Window.SMALLEST, w.moved(0f, 0f, 0.01f, 800f, 400f).part, 0.001f)
    }

    @Test fun roundVideo() {
        val f = File(c.cacheDir, "r.mp4").apply { writeBytes(sample("t4s.mp4")) }
        Video(c, Uri.fromFile(f)).use { v ->
            val p = v.part(0, 1500, Window(0.2f, 0.5f, 0.6f)) {}
            assertEquals(p.w, p.h)
            assertEquals(18, p.pics.size)
            val b = Webp.moving(2, 100, { Render.compose(Doc(listOf(Layer.picture(p, crop = Crop(Shape.CIRCLE)))), ms = it * 83L) })
            assertEquals(0, Color.alpha(Store.first(b)!!.getPixel(5, 5)))
        }
    }

    @Test fun fastVideoMatches() {
        val f = File(c.cacheDir, "m.mp4").apply { writeBytes(sample("t4s.mp4")) }
        Video(c, Uri.fromFile(f)).use { v ->
            val times = listOf(500, 1250, 3000)
            val fast = VideoReader.read(c, Uri.fromFile(f), times, 480, { it }, {})!!
            val slow = v.oneByOne(times, 480, { it }, {})
            for ((a, b) in fast.zip(slow)) {
                assertEquals(b.width to b.height, a.width to a.height)
                var off = 0L
                var n = 0
                for (y in 4 until a.height step 9) for (x in 4 until a.width step 9) {
                    for (s in listOf(16, 8, 0)) off += abs(((a.getPixel(x, y) ushr s) and 255) - ((b.getPixel(x, y) ushr s) and 255))
                    n += 3
                }
                assertTrue("average difference ${off / n}", off / n < 12)
            }
        }
    }

    private val opus = Build.VERSION.SDK_INT >= 29 && MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { i ->
        i.isEncoder && i.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_AUDIO_OPUS, true) }
    }

    @Test fun soundFiles() {
        val p = tone(12_000, 0.02)
        val (ext, b) = Sound.pack(c, p)
        assertEquals(if (opus) "opus" else "m4a", ext)
        assertEquals(if (opus) "OggS" else "ftyp", if (opus) String(b, 0, 4) else String(b, 4, 4))
        assertTrue("${b.size}", b.size < 100_000)
        for ((name, data) in listOf("s.$ext" to b, "s.m4a" to Sound.aac(Sound.tidy(p), File(c.cacheDir, "tmp")))) {
            val f = File(c.cacheDir, name).apply { writeBytes(data) }
            val x = MediaExtractor().apply { setDataSource(f.path) }
            assertEquals(1, x.trackCount)
            val m = x.getTrackFormat(0)
            assertEquals(1, m.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            x.selectTrack(0)
            var last = 0L
            while (x.sampleTime >= 0) {
                last = x.sampleTime
                x.advance()
            }
            assertTrue("$name $last", last < 10_000_000)
            x.release()
            val back = Sound.read(c, Uri.fromFile(f))
            assertTrue("$name ${Sound.ms(back)}", Sound.ms(back) in 9_700..10_000)
            assertTrue("$name", back.drop(48_000).take(4800).maxOf { abs(it.toInt()) } > 3000)
        }
        assertFalse(String(File(c.cacheDir, "s.m4a").readBytes(), Charsets.ISO_8859_1).contains("edts"))
        assertTrue(Sound.ms(Sound.read(c, Uri.fromFile(File(c.cacheDir, "s.$ext")), 2000, 4000)) in 1950..2050)
        assertEquals(0, Sound.tidy(ShortArray(48_000)).maxOf { it.toInt() })
        assertTrue(runCatching { Sound.read(c, Uri.fromFile(File(c.cacheDir, "nothing"))) }.exceptionOrNull() is Plain)
    }

    @Test fun whatsAppGetsSounds() {
        val kept = Store.author
        Store.author = "Tester"
        val p = packOf(false, 3, true)
        try {
            val root = Uri.parse("content://br.com.butialabs.nobullsticker.stickercontentprovider")
            fun sounds() = c.contentResolver.query(Uri.withAppendedPath(root, "stickers/${p.id}"), null, null, null, null)!!.use { q ->
                val at = q.getColumnIndexOrThrow("sticker_sound_file_name")
                List(q.count) { q.moveToNext(); q.getString(at) }
            }
            val (s, none) = sounds().let { it[0] to it.drop(1) }
            assertTrue(none.all { it == null })
            assertTrue(s.length <= 128 && s.endsWith(if (opus) ".opus" else ".m4a"))
            val b = c.contentResolver.openInputStream(Uri.withAppendedPath(root, "stickers_asset/${p.id}/$s"))!!.use { it.readBytes() }
            assertEquals(if (opus) "OggS" else "ftyp", if (opus) String(b, 0, 4) else String(b, 4, 4))
            assertEquals(if (opus) "audio/ogg" else "audio/mp4", c.contentResolver.getType(Uri.withAppendedPath(root, "stickers_asset/${p.id}/$s")))
            // WhatsApp has to notice the removal, and the file must go.
            val before = Store[p.id]!!
            val f = Store.soundFile(before.stickers[0])!!
            assertTrue(f.exists())
            Store.setSound(p.id, before.stickers[0].id, null)
            assertTrue(Store[p.id]!!.version > before.version)
            assertFalse(f.exists())
            assertNull(sounds()[0])
        } finally {
            Store.removePack(p.id)
            Store.author = kept
        }
    }

    @Test fun oddOpusIsRefused() {
        if (!opus) return
        for (ms in listOf(300, 1000, 1234, 9_900)) assertTrue("$ms", Sound.opusFits(Sound.pack(c, tone(ms)).second))
        val b = Sound.pack(c, tone(2000)).second
        // Puts the last page 21 ms ahead.
        val page = String(b, Charsets.ISO_8859_1).lastIndexOf("OggS")
        val time = (0..3).sumOf { (b[page + 6 + it].toInt() and 255) shl (8 * it) } + 1032
        val odd = b.copyOf().also { o -> for (k in 0..3) o[page + 6 + k] = (time shr (8 * k)).toByte() }
        assertFalse(Sound.opusFits(odd))
        assertFalse(Sound.fits(c, "opus" to odd))
        assertTrue(Sound.opusFits(Sound.opusMend(odd)!!))
        assertFalse(Sound.opusFits(b.copyOf(b.size - 5)))
        assertNull(Sound.opusMend(b.copyOf(b.size - 5)))
        assertArrayEquals("nothing to repair", b, Sound.opusMend(b))
        assertFalse(Sound.opusFits(ByteArray(200)))
    }

    @Test fun oldSoundsAreRepaired() {
        if (!opus) return
        val f = File(c.cacheDir, "raw")
        Sound.encode(tone(1000), MediaFormat.MIMETYPE_AUDIO_OPUS, 32_000, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG, f)
        val raw = f.readBytes()
        assertFalse("Android's file has no end mark", Sound.opusFits(raw))
        val p = Store.newPack("Antigo", false)
        try {
            Store.add(p.id, Webp.still(dot()), "opus" to raw)
            val s = Store[p.id]!!.stickers[0]
            val heard = c.getSharedPreferences("whatsapp", Context.MODE_PRIVATE)
            heard.edit().putInt("heard/${p.id}", Store[p.id]!!.version).commit()
            StickerProvider.prepare(c, Store[p.id]!!)
            assertEquals(p.version + 2, Store[p.id]!!.version)
            val new = Store.soundFile(s)!!.readBytes()
            assertTrue(Sound.opusFits(new))
            assertTrue(Sound.fits(c, "opus" to new))
            val pcm = Sound.read(c, Uri.fromFile(Store.soundFile(s)))
            assertTrue("${Sound.ms(pcm)}", Sound.ms(pcm) in 950..1050)
            assertTrue(pcm.drop(9600).take(4800).maxOf { abs(it.toInt()) } > 2000)
            assertFalse(Store.mendSounds(p.id))
        } finally {
            Store.removePack(p.id)
        }
    }

    @Test fun noticesWhatsAppWithoutSounds() {
        val p = packOf(false, 3, true)
        val mute = packOf(false, 3)
        try {
            val root = Uri.parse("content://${StickerProvider.authority(c)}")
            val old = arrayOf("sticker_file_name", "sticker_emoji", "sticker_accessibility_text")
            fun ask(id: String, columns: Array<String>?) = c.contentResolver.query(Uri.withAppendedPath(root, "stickers/$id"), columns, null, null, null)!!.close()
            fun now() = Store[p.id]!!

            StickerProvider.prepare(c, now())
            assertEquals("never read, so it's offered as new", p.version + 1, now().version)
            assertFalse("nobody asked yet", StickerProvider.leftSilent(c, now()))
            ask(p.id, null)
            assertFalse(StickerProvider.leftSilent(c, now()))
            ask(p.id, old)
            assertTrue(StickerProvider.leftSilent(c, now()))
            ask(p.id, old + "sticker_sound_file_name")
            ask(p.id, old)
            assertFalse(StickerProvider.leftSilent(c, now()))

            val s = Store.soundFile(now().stickers[0])!!.name
            c.contentResolver.openInputStream(Uri.withAppendedPath(root, "stickers_asset/${p.id}/$s"))!!.close()
            val read = now().version
            StickerProvider.prepare(c, now())
            assertEquals("already read", read, now().version)

            StickerProvider.prepare(c, mute)
            ask(mute.id, old)
            assertEquals(mute.version, Store[mute.id]!!.version)
            assertFalse(StickerProvider.leftSilent(c, mute))
        } finally {
            Store.removePacks(setOf(p.id, mute.id))
        }
    }

    @Test fun previewGoesRound() {
        assertTrue("first time", mustRewind(null, 3000, 8000, 0, true))
        assertFalse("landed on an early key frame", mustRewind(3000, 3000, 8000, 10, true))
        assertFalse(mustRewind(3000, 3000, 8000, 7999, true))
        assertTrue(mustRewind(3000, 3000, 8000, 8000, true))
        assertTrue("the file ended", mustRewind(3000, 3000, 8000, 7900, false))
        assertTrue("handle moved", mustRewind(3000, 3500, 8000, 4000, true))
    }

    @Test fun backupComesBack() {
        val still = packOf(false, 3, true)
        val moving = packOf(true, 2)
        val file = ByteArrayOutputStream().also { Backup.write(it) {} }.toByteArray()
        val pics = (still.stickers + moving.stickers).associate { it.id to Store.file(it.id).readBytes() }
        val sound = Store.soundFile(still.stickers[0])!!.readBytes()
        try {
            assertEquals(Store.Restored(0, 0, 0), Backup.read(c, ByteArrayInputStream(file)) {})
            Store.removePack(still.id)
            Store.removeSticker(moving.id, moving.stickers[0].id)
            Store.change(moving.id) { it.copy(name = "Outro nome") }
            assertFalse(Store.file(still.stickers[0].id).exists())
            assertEquals(Store.Restored(1, 4, 0), Backup.read(c, ByteArrayInputStream(file)) {})
            val s = Store[still.id]!!
            assertEquals(still.stickers, s.stickers)
            assertEquals(still.name, s.name)
            assertArrayEquals(sound, Store.soundFile(s.stickers[0])!!.readBytes())
            val m = Store[moving.id]!!
            assertEquals("Outro nome", m.name)
            assertEquals(2, m.stickers.size)
            for ((id, b) in pics) assertArrayEquals(b, Store.file(id).readBytes())
            assertTrue(runCatching { Backup.read(c, ByteArrayInputStream(sample("t2s.gif"))) {} }.exceptionOrNull() is Plain)
        } finally {
            Store.removePack(still.id)
            Store.removePack(moving.id)
        }
    }

    /** A hostile backup can't write outside its folder. */
    @Test fun backupCantEscape() {
        val z = ByteArrayOutputStream()
        ZipOutputStream(z).use {
            fun put(n: String, b: ByteArray) { it.putNextEntry(ZipEntry(n)); it.write(b); it.closeEntry() }
            put("packs.json", """{"author":"x","packs":[{"id":"../../evil","name":"a","moving":false,"stickers":["../evil"]},
                {"id":"11111111-1111-1111-1111-111111111111","name":"b","moving":false,"stickers":["../evil"],"sounds":{"../evil":"opus"}}]}""".toByteArray())
            put("stickers/../evil.webp", Webp.still(dot()))
        }
        val before = Store.packs.size
        // Newer Android refuses such a zip outright.
        runCatching { Backup.read(c, ByteArrayInputStream(z.toByteArray())) {} }.onFailure { assertTrue(it is Plain) }
        assertEquals(before, Store.packs.size)
        assertFalse(File(c.filesDir, "evil.webp").exists())
    }

    private fun num(v: Int) = ByteArray(4) { (v ushr (8 * it)).toByte() }

    private fun labelled(b: ByteArray, pack: String, author: String): ByteArray {
        val head = byteArrayOf(0x49, 0x49, 0x2a, 0, 8, 0, 0, 0, 1, 0, 0x41, 0x57, 7, 0)
        val json = """{"sticker-pack-id":"abc","sticker-pack-name":"$pack","sticker-pack-publisher":"$author","emojis":["😀"]}""".toByteArray()
        val tag = head + num(json.size) + num(0x16) + json
        val body = b.copyOfRange(8, b.size) + "EXIF".toByteArray() + num(tag.size) + tag + ByteArray(tag.size % 2)
        return "RIFF".toByteArray() + num(body.size) + body
    }

    @Test fun readsLabels() {
        for (b in listOf(Webp.still(dot()), Webp.moving(3, 100, { dot(100f + 80 * it) }))) {
            assertNull(Webp.label(b))
            val o = Webp.label(labelled(b, "Pão de queijo", "Zé"))!!
            assertEquals("Pão de queijo", o.getString("sticker-pack-name"))
            assertEquals("Zé", o.getString("sticker-pack-publisher"))
        }
    }

    @Test fun importedStickersFit() {
        val good = labelled(Webp.still(dot()), "a", "b")
        assertTrue(Import.fit(app, good) === good)
        val anim = Webp.moving(3, 100, { dot(100f + 80 * it) })
        assertTrue(Import.fit(app, anim) === anim)
        val small = Import.fit(app, Webp.still(dot(100f, side = 200)))
        assertEquals(512, Store.first(small)!!.width)
        val gif = Import.fit(app, sample("t2s.gif"))
        assertTrue(Webp.isMoving(gif))
        assertTrue(runCatching { Import.fit(app, "hello".toByteArray()) }.isFailure)
        val many = Import.packs("Nome", "Eu", List(35) { Piece(good) } + Piece(anim))
        assertEquals(listOf(30, 5, 1), many.map { it.stickers.size })
        assertEquals(listOf(false, false, true), many.map { it.moving })
        assertEquals(listOf("Nome", "Nome 2", "Nome 3"), many.map { it.name })
        // One over: the last pack still gets WhatsApp's minimum, in order.
        val over = List(31) { Piece(good + byteArrayOf(it.toByte())) }
        val two = Import.packs("Nome", "Eu", over)
        assertEquals(listOf(28, 3), two.map { it.stickers.size })
        assertEquals(over, two.flatMap { it.stickers })
    }

    @Test fun packFileComesBack() {
        val p = packOf(false, 4)
        try {
            val l = Import.packFile(app, c, ByteArrayInputStream(Store.packFile(p))) {}.packs
            assertEquals(1, l.size)
            assertEquals(p.name, l[0].name)
            assertEquals(4, l[0].stickers.size)
            assertArrayEquals(Store.file(p.stickers[2].id).readBytes(), l[0].stickers[2].pic)
            assertTrue(runCatching { Import.packFile(app, c, ByteArrayInputStream(sample("t2s.gif"))) {} }.exceptionOrNull() is Plain)
        } finally {
            Store.removePack(p.id)
        }
    }

    /** Lists written before sounds existed still open. */
    @Test fun oldListOpens() {
        val (a, l) = Store.parse("""{"author":"Eu","packs":[{"id":"1","name":"P","author":"Eu","moving":true,"stickers":["a","b"],"cover":"b","version":4}]}""")
        assertEquals("Eu", a)
        assertEquals(listOf(Sticker("a"), Sticker("b")), l[0].stickers)
        assertNotNull(l[0].cover)
    }
}
