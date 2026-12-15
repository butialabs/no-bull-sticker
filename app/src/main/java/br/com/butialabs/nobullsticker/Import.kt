package br.com.butialabs.nobullsticker

import android.content.ContentResolver
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.min

class Found(val uri: Uri, val moving: Boolean)

class Group(val name: String, val author: String, val moving: Boolean, val loose: Boolean, val items: List<Found>)

class Piece(val pic: ByteArray, val sound: Pair<String, ByteArray>? = null)

/** Every file already fits WhatsApp's rules. */
class Ready(val name: String, val author: String, val moving: Boolean, val stickers: List<Piece>, val cover: Piece? = null)

/** [left] counts the pictures over the limit. */
class Unpacked(val packs: List<Ready>, val left: Int)

object Import {
    const val MOST_FILES = 2000
    private const val FILE_MAX = 5_000_000
    /** They are all held in memory. */
    const val MOST_PICS = 120
    const val DISK = "com.android.externalstorage.documents"

    fun whatsAppFolder(c: Context, business: Boolean = !StickerProvider.has(c, "com.whatsapp") && StickerProvider.has(c, "com.whatsapp.w4b")): Uri {
        val path = if (business) "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Stickers"
        else "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers"
        return DocumentsContract.buildDocumentUri(DISK, "primary:$path")
    }

    private class Entry(val id: String, val name: String, val folder: Boolean, val date: Long)

    private fun list(r: ContentResolver, tree: Uri, id: String): List<Entry> {
        val out = ArrayList<Entry>()
        r.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED), null, null, null,
        )?.use { q ->
            while (q.moveToNext()) out += Entry(q.getString(0), q.getString(1) ?: "", q.getString(2) == Document.MIME_TYPE_DIR, q.getLong(3))
        }
        return out
    }

    /** Searches down from the folder until one has stickers. */
    private fun stickers(r: ContentResolver, tree: Uri): List<Entry> {
        var level = listOf(DocumentsContract.getTreeDocumentId(tree))
        repeat(7) {
            val next = ArrayList<Entry>()
            for (id in level) {
                val all = list(r, tree, id)
                val pics = all.filter { !it.folder && it.name.endsWith(".webp", true) }
                if (pics.isNotEmpty()) return pics
                next += all.filter { it.folder && !it.name.startsWith(".") }
            }
            // Search WhatsApp's folders first.
            level = next.sortedBy { e -> if (listOf("sticker", "whatsapp", "media", "android").any { it in e.name.lowercase() }) 0 else 1 }.take(40).map { it.id }
            if (level.isEmpty()) return emptyList()
        }
        return emptyList()
    }

    class Looked(val groups: List<Group>, val more: Boolean)

    /** Groups the stickers by the pack name in their metadata. */
    fun look(c: Context, tree: Uri, progress: (Float) -> Unit): Looked {
        val r = c.contentResolver
        val all = (attempt { stickers(r, tree) } ?: throw Plain(R.string.err_folder)).sortedByDescending { it.date }
        if (all.isEmpty()) throw Plain(R.string.err_no_stickers)
        class Tag(val key: String, val name: String, val author: String)
        val by = LinkedHashMap<Pair<Tag?, Boolean>, ArrayList<Found>>()
        val tags = HashMap<String, Tag>()
        val few = all.take(MOST_FILES)
        for ((i, e) in few.withIndex()) {
            if (Thread.interrupted()) throw InterruptedException()
            progress(i / few.size.toFloat())
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, e.id)
            val b = attempt { r.openInputStream(uri)?.use { it.upTo(FILE_MAX) } } ?: continue
            if (!Webp.isWebp(b)) continue
            val tag = Webp.label(b)?.let { o ->
                val name = o.optString("sticker-pack-name").trim()
                val author = o.optString("sticker-pack-publisher").trim()
                val key = o.optString("sticker-pack-id").trim() + "\n" + name + "\n" + author
                if (name.isEmpty()) null else tags.getOrPut(key) { Tag(key, name.take(Store.NAME_MAX), author.take(Store.NAME_MAX)) }
            }
            by.getOrPut(tag to Webp.isMoving(b)) { ArrayList() } += Found(uri, Webp.isMoving(b))
        }
        // WhatsApp needs three per pack, so smaller groups go with the leftovers.
        val packs = ArrayList<Group>()
        val rest = ArrayList<Found>()
        for ((key, items) in by) {
            val (tag, moving) = key
            if (tag != null && items.size >= Store.FEWEST) packs += Group(tag.name, tag.author, moving, false, items) else rest += items
        }
        val groups = packs.sortedByDescending { it.items.size } +
            rest.groupBy { it.moving }.toSortedMap().map { (m, v) -> Group("", "", m, true, v) }
        if (groups.isEmpty()) throw Plain(R.string.err_no_stickers)
        return Looked(groups, all.size > few.size)
    }

    /** Returns the file unchanged when it already fits WhatsApp's rules. */
    fun fit(app: AppState, b: ByteArray): ByteArray {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (Webp.isMoving(b)) {
            val r = Webp.Reader(b)
            if (r.side == STICKER && b.size <= Webp.MOVING_MAX && r.times.size > 1 && r.times.all { it >= 8 } && r.times.sum() <= MOVING_MAX_MS) return b
        } else {
            BitmapFactory.decodeByteArray(b, 0, b.size, o)
            if (Webp.isWebp(b) && o.outWidth == STICKER && o.outHeight == STICKER && b.size < Webp.STILL_MAX) return b
        }
        val layer = when (val p = Media.open(b)) {
            is Opened.Still -> Layer.picture(Frames.still(p.pic))
            is Opened.Anim -> Layer.picture(p.frames)
            is Opened.Video -> throw Plain(R.string.err_open)
        }
        return app.sticker(Doc(listOf(layer))) {}
    }

    /** Reads `.nbs`, `.wastickers` or any zip with pictures. */
    fun packFile(app: AppState, c: Context, input: InputStream, progress: () -> Unit): Unpacked {
        var title = ""
        var author = ""
        var cover = ""
        val pics = ArrayList<Pair<String, ByteArray>>()
        var left = 0
        /** By file name without extension, like the pictures. */
        val sounds = HashMap<String, Pair<String, ByteArray>>()
        // A truncated file still gives what it has.
        attempt {
            ZipInputStream(input.buffered()).use { z ->
                var n = 0
                while (true) {
                    progress()
                    val e = z.nextEntry ?: break
                    if (++n > 4000) break
                    // Entry names are never used as paths.
                    val name = e.name.substringAfterLast('/').lowercase()
                    when {
                        e.isDirectory || name.startsWith(".") -> {}
                        name == "title.txt" -> title = String(z.upTo(4096)).trim()
                        name == "author.txt" -> author = String(z.upTo(4096)).trim()
                        name == "cover.txt" -> cover = String(z.upTo(4096)).trim()
                        name.endsWith(".opus") || name.endsWith(".m4a") -> if (sounds.size < MOST_PICS) {
                            // An oversized sound is dropped and its sticker kept.
                            attempt { z.upTo(Sound.BIGGEST) }?.let { sounds[name.substringBeforeLast('.')] = name.substringAfterLast('.') to it }
                        }
                        name.endsWith(".webp") || name.endsWith(".png") && !name.contains("tray") || name.endsWith(".gif") ->
                            if (pics.size < MOST_PICS) pics += name to z.upTo(FILE_MAX) else left++
                    }
                }
            }
        }
        var front: Piece? = null
        val good = pics.sortedBy { it.first }.mapNotNull { (file, b) ->
            progress()
            val pic = attempt { fit(app, b) } ?: return@mapNotNull null
            val name = file.substringBeforeLast('.')
            Piece(pic, sounds[name]?.let(Sound::mend)?.takeIf { Sound.fits(c, it) }).also { if (name == cover) front = it }
        }
        if (good.isEmpty()) throw Plain(R.string.err_pack_file)
        return Unpacked(packs(c.nameOr(title), author, good, front), left)
    }

    /** Splits [n] into packs of up to thirty, avoiding a last one below WhatsApp's minimum. */
    fun sizes(n: Int): List<Int> {
        val l = List((n + Store.MOST - 1) / Store.MOST) { i -> min(Store.MOST, n - i * Store.MOST) }.toMutableList()
        val short = Store.FEWEST - (l.lastOrNull() ?: Store.FEWEST)
        if (short > 0 && l.size > 1) {
            l[l.lastIndex] += short
            l[l.lastIndex - 1] -= short
        }
        return l
    }

    fun packs(name: String, author: String, files: List<Piece>, cover: Piece? = null, first: Int = 0): List<Ready> {
        val kinds = files.groupBy { Webp.isMoving(it.pic) }.toSortedMap()
        val parts = kinds.flatMap { (m, l) ->
            var from = 0
            sizes(l.size).map { n -> m to l.subList(from, from + n).also { from += n } }
        }
        return parts.mapIndexed { n, (m, l) ->
            val i = first + n
            Ready(if (i == 0) name.take(Store.NAME_MAX) else "${name.take(Store.NAME_MAX - 4)} ${i + 1}", author.take(Store.NAME_MAX), m, l, cover?.takeIf { it in l })
        }
    }

    fun read(c: Context, f: Found): ByteArray = (c.contentResolver.openInputStream(f.uri) ?: throw Plain(R.string.err_open)).use { it.upTo(FILE_MAX) }

    internal fun InputStream.upTo(most: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val b = ByteArray(16_384)
        while (true) {
            val n = read(b)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > most) throw Plain(R.string.err_open)
            out.write(b, 0, n)
        }
    }
}

object Backup {
    class Save(private val last: () -> Uri?) : CreateDocument("application/zip") {
        override fun createIntent(context: Context, input: String) = super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, last() ?: HOME)
    }

    class Open(private val last: () -> Uri?) : OpenDocument() {
        override fun createIntent(context: Context, input: Array<String>) = super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, last() ?: HOME)
    }

    private val HOME: Uri = DocumentsContract.buildDocumentUri(Import.DISK, "primary:Documents")
    private const val LIST = "packs.json"
    private const val FOLDER = "stickers/"
    private val NAME = Regex("stickers/([0-9a-fA-F-]{36})\\.(webp|opus|m4a)")

    fun write(to: java.io.OutputStream, progress: (Float) -> Unit) {
        val files = Store.packs.flatMap { it.stickers }.flatMap { listOfNotNull(Store.file(it.id), Store.soundFile(it)) }
        ZipOutputStream(to.buffered()).use { z ->
            // Stickers are already compressed.
            z.setLevel(1)
            z.putNextEntry(ZipEntry(LIST))
            z.write(Store.listText().toByteArray())
            z.closeEntry()
            for ((i, f) in files.withIndex()) {
                if (Thread.interrupted()) throw InterruptedException()
                z.putNextEntry(ZipEntry(FOLDER + f.name))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
                progress((i + 1f) / files.size)
            }
        }
    }

    /** Adds what's missing and takes nothing away. */
    fun read(c: Context, input: InputStream, progress: (Float) -> Unit): Store.Restored {
        val tmp = File.createTempFile("backup", null, c.cacheDir)
        try {
            tmp.outputStream().use { input.copyTo(it) }
            val zip = attempt { ZipFile(tmp) } ?: throw Plain(R.string.err_backup)
            zip.use { z ->
                val list = z.getEntry(LIST)?.let { e -> attempt { z.getInputStream(e).use { Store.parse(String(it.readBytes())) } } }
                    ?: throw Plain(R.string.err_backup)
                val inside = z.entries().asSequence().mapNotNull { NAME.matchEntire(it.name)?.let { m -> m.groupValues[1] + "." + m.groupValues[2] to it } }.toMap()
                fun bytes(name: String) = inside[name]?.let { e -> attempt { with(Import) { z.getInputStream(e).use { it.upTo(2_000_000) } } } }
                val count = list.second.sumOf { it.stickers.size }.coerceAtLeast(1)
                var n = 0
                return Store.restore(list.first, list.second) { s ->
                    if (Thread.interrupted()) throw InterruptedException()
                    progress(++n / count.toFloat())
                    val pic = bytes(s.id + ".webp")?.takeIf(Webp::isSticker) ?: return@restore null
                    pic to s.sound?.let { bytes("${s.id}.$it") }
                }
            }
        } finally {
            tmp.delete()
        }
    }
}
