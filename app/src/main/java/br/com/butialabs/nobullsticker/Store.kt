package br.com.butialabs.nobullsticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min

/** Files are `<id>.webp` and, with a sound, `<id>.<sound>`. */
data class Sticker(val id: String, val sound: String? = null)

data class Pack(
    val id: String,
    val name: String,
    val author: String,
    val moving: Boolean,
    val stickers: List<Sticker> = emptyList(),
    /** Null means the first sticker. */
    val cover: String? = null,
    /** Goes up with every change, so WhatsApp loads the pack again. */
    val version: Int = 1,
) {
    val room get() = Store.MOST - stickers.size
    val coverId get() = stickers.find { it.id == cover }?.id ?: stickers.firstOrNull()?.id
}

/** Packs missing from [ids] come first. */
fun List<Pack>.inOrder(ids: List<String>): List<Pack> {
    val at = ids.withIndex().associate { it.value to it.index }
    return sortedBy { at[it.id] ?: -1 }
}

object Store {
    const val FEWEST = 3
    const val MOST = 30
    const val NAME_MAX = 128
    private val SOUNDS = setOf("opus", "m4a")
    private val ID = Regex("[0-9a-fA-F-]{36}")
    private const val TRAY_SIDE = 96
    private const val TRAY_MAX = 51_200

    private lateinit var dir: File
    private var loaded: List<Pack>? = null
    private var maker = ""
    var onChange: (List<Pack>) -> Unit = {}

    fun init(app: Context) {
        dir = app.filesDir
        File(dir, "stickers").mkdirs()
    }

    val packs: List<Pack>
        @Synchronized get() = loaded ?: read().also { loaded = it }

    var author: String
        @Synchronized get() {
            packs
            return maker
        }
        @Synchronized set(v) {
            maker = v.take(NAME_MAX)
            write(packs)
        }

    fun file(id: String) = File(dir, "stickers/$id.webp")
    fun soundFile(s: Sticker) = s.sound?.let { File(dir, "stickers/${s.id}.$it") }
    private val list get() = File(dir, "packs.json")

    private fun read(): List<Pack> {
        if (!list.exists()) return emptyList()
        return try {
            val (a, l) = parse(list.readText())
            maker = a
            l
        } catch (e: Exception) {
            // Never write over a list that couldn't be read.
            list.copyTo(File(dir, "packs-unreadable-${System.currentTimeMillis()}.json"), true)
            emptyList()
        }
    }

    fun parse(text: String): Pair<String, List<Pack>> {
        val o = JSONObject(text)
        return o.optString("author") to o.getJSONArray("packs").objects().map { p ->
            val sounds = p.optJSONObject("sounds")
            Pack(
                p.getString("id"), p.getString("name"), p.optString("author"), p.getBoolean("moving"),
                p.getJSONArray("stickers").strings().map { Sticker(it, sounds?.optString(it)?.takeIf { x -> x in SOUNDS }) },
                p.optString("cover").ifEmpty { null }, p.optInt("version", 1),
            )
        }
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
    private fun JSONArray.strings() = List(length()) { getString(it) }

    @Synchronized
    fun listText() = text(packs)

    private fun text(l: List<Pack>) = JSONObject().put("author", maker).put("packs", JSONArray(l.map { p ->
            JSONObject().put("id", p.id).put("name", p.name).put("author", p.author).put("moving", p.moving)
                .put("stickers", JSONArray(p.stickers.map { it.id })).put("sounds", JSONObject(p.stickers.filter { it.sound != null }.associate { it.id to it.sound }))
                .put("cover", p.cover ?: "").put("version", p.version)
        })).toString(1)

    private fun write(l: List<Pack>) {
        val fresh = File(dir, "packs.json.new")
        fresh.outputStream().use {
            it.write(text(l).toByteArray())
            it.fd.sync()
        }
        if (!fresh.renameTo(list)) throw Plain(R.string.err_save)
        loaded = l
        onChange(l)
    }

    operator fun get(id: String?) = packs.find { it.id == id }

    @Synchronized
    fun change(id: String, f: (Pack) -> Pack) = write(packs.map { if (it.id == id) f(it).copy(version = it.version + 1) else it })

    @Synchronized
    fun newPack(name: String, moving: Boolean): Pack {
        val p = Pack(UUID.randomUUID().toString(), name.trim().take(NAME_MAX), maker, moving)
        write(listOf(p) + packs)
        return p
    }

    @Synchronized
    fun add(pack: String, webp: ByteArray, sound: Pair<String, ByteArray>? = null): Sticker {
        val p = this[pack] ?: throw Plain(R.string.err_save)
        if (p.room <= 0) throw Plain(R.string.err_full)
        val s = Sticker(UUID.randomUUID().toString(), sound?.first)
        file(s.id).writeBytes(webp)
        if (sound != null) soundFile(s)?.writeBytes(sound.second)
        change(pack) { it.copy(stickers = it.stickers + s) }
        return s
    }

    /** Each pack gets its own copy of the files, so deleting one leaves the others alone. */
    @Synchronized
    fun addTo(ids: List<String>, webp: ByteArray, sound: Pair<String, ByteArray>? = null) {
        val into = ids.distinct().map { this[it] ?: throw Plain(R.string.err_save) }
        if (into.any { it.room <= 0 }) throw Plain(R.string.err_full)
        val new = into.associate { it.id to Sticker(UUID.randomUUID().toString(), sound?.first) }
        try {
            for (s in new.values) {
                file(s.id).writeBytes(webp)
                if (sound != null) soundFile(s)?.writeBytes(sound.second)
            }
            write(packs.map { p -> new[p.id]?.let { p.copy(stickers = p.stickers + it, version = p.version + 1) } ?: p })
        } catch (e: Exception) {
            new.values.forEach(::erase)
            throw e
        }
    }

    /** Moves all of them or none. Returns how many moved. */
    @Synchronized
    fun move(ids: Set<String>, to: String): Int {
        val into = this[to] ?: throw Plain(R.string.err_save)
        val from = packs.filter { p -> p.id != to && p.stickers.any { it.id in ids } }
        if (from.any { it.moving != into.moving }) throw Plain(R.string.err_kind)
        val go = from.flatMap { p -> p.stickers.filter { it.id in ids } }
        if (go.size > into.room) throw Plain(R.string.err_full)
        if (go.isNotEmpty()) write(shifted(go, to))
        return go.size
    }

    private fun shifted(go: List<Sticker>, to: String): List<Pack> {
        val ids = go.map { it.id }.toHashSet()
        return packs.map { p ->
            val now = if (p.id == to) p.stickers + go else p.stickers.filter { it.id !in ids }
            if (now.size == p.stickers.size) p else p.copy(stickers = now, version = p.version + 1)
        }
    }

    /** Empties packs into another and removes the empty ones. Returns how many stickers didn't fit and stayed. */
    @Synchronized
    fun merge(into: String, from: List<String>): Int {
        val main = this[into] ?: throw Plain(R.string.err_save)
        val others = from.distinct().filter { it != into }.mapNotNull { this[it] }
        if (others.any { it.moving != main.moving }) throw Plain(R.string.err_kind)
        val all = others.flatMap { it.stickers }
        val gone = others.map { it.id }.toHashSet()
        write(shifted(all.take(max(0, main.room)), into).filter { it.id !in gone || it.stickers.isNotEmpty() })
        return max(0, all.size - max(0, main.room))
    }

    @Synchronized
    fun setSound(pack: String, id: String, sound: Pair<String, ByteArray>?) {
        val old = this[pack]?.stickers?.find { it.id == id } ?: return
        val s = Sticker(id, sound?.first)
        if (sound != null) soundFile(s)?.writeBytes(sound.second)
        change(pack) { p -> p.copy(stickers = p.stickers.map { if (it.id == id) s else it }) }
        if (old.sound != s.sound) soundFile(old)?.delete()
    }

    /** Versions up to 1.6.1 saved Opus files with wrong times. Returns whether any changed. */
    @Synchronized
    fun mendSounds(pack: String): Boolean {
        var any = false
        for (s in this[pack]?.stickers.orEmpty()) attempt {
            val f = soundFile(s)?.takeIf { it.exists() } ?: return@attempt
            val old = f.readBytes()
            val new = Sound.mend(checkNotNull(s.sound) to old).second
            if (new === old) return@attempt
            val fresh = File(dir, "sound.new")
            fresh.writeBytes(new)
            if (fresh.renameTo(f)) any = true
        }
        return any
    }

    private fun erase(s: Sticker) {
        file(s.id).delete()
        soundFile(s)?.delete()
    }

    @Synchronized
    fun removeStickers(pack: String, ids: Set<String>): Int {
        val (gone, left) = this[pack]?.stickers?.partition { it.id in ids } ?: return 0
        if (gone.isEmpty()) return 0
        change(pack) { it.copy(stickers = left) }
        gone.forEach(::erase)
        return gone.size
    }

    /** Removes stickers from every pack in one write. [heirs] maps a removed cover to the sticker that replaces it. */
    @Synchronized
    fun removeStickers(ids: Set<String>, heirs: Map<String, String> = emptyMap()): Int {
        val gone = packs.flatMap { it.stickers }.filter { it.id in ids }
        if (gone.isEmpty()) return 0
        write(packs.map { p ->
            val left = p.stickers.filter { it.id !in ids }
            if (left.size == p.stickers.size) p
            else p.copy(stickers = left, cover = p.coverId?.takeIf { it in ids }?.let { heirs[it] } ?: p.cover, version = p.version + 1)
        })
        gone.forEach(::erase)
        return gone.size
    }

    /** Packs missing from [ids] stay on top. */
    @Synchronized
    fun order(ids: List<String>) {
        val now = packs.inOrder(ids)
        if (now != packs) write(now)
    }

    fun removeSticker(pack: String, id: String) {
        removeStickers(pack, setOf(id))
    }

    @Synchronized
    fun addPacks(l: List<Ready>): List<Pack> {
        val new = l.map { r ->
            val s = r.stickers.map { x ->
                Sticker(UUID.randomUUID().toString(), x.sound?.first).also { k ->
                    file(k.id).writeBytes(x.pic)
                    if (x.sound != null) soundFile(k)?.writeBytes(x.sound.second)
                }
            }
            Pack(UUID.randomUUID().toString(), r.name, r.author, r.moving, s, s.getOrNull(r.stickers.indexOf(r.cover))?.id)
        }
        write(new + packs)
        return new
    }

    data class Restored(val packs: Int, val stickers: Int, val left: Int)

    /** Adds missing packs and stickers without changing existing ones. [load] returns null for files the backup lacks. */
    @Synchronized
    fun restore(author: String, from: List<Pack>, load: (Sticker) -> Pair<ByteArray, ByteArray?>?): Restored {
        val here = packs.flatMap { p -> p.stickers.map { it.id } }.toHashSet()
        var now = packs
        var newPacks = 0
        var count = 0
        var over = 0
        for (p in from) {
            if (!ID.matches(p.id)) continue
            val old = now.find { it.id == p.id }
            val back = p.stickers.filter { ID.matches(it.id) && it.id !in here }.mapNotNull { s ->
                val (pic, sound) = load(s) ?: return@mapNotNull null
                if (Webp.isMoving(pic) != p.moving) return@mapNotNull null
                val k = if (sound == null) s.copy(sound = null) else s
                file(k.id).writeBytes(pic)
                if (sound != null) soundFile(k)?.writeBytes(sound)
                here += k.id
                k
            }
            if (old == null) {
                if (back.isEmpty() && p.stickers.isNotEmpty()) continue
                now = now + p.copy(name = p.name.take(NAME_MAX), author = p.author.take(NAME_MAX), stickers = back.take(MOST), version = p.version + 1)
                newPacks++
                count += min(back.size, MOST)
                over += max(0, back.size - MOST)
            } else if (back.isNotEmpty() && old.moving == p.moving) {
                val fits = back.take(max(0, old.room))
                over += back.size - fits.size
                if (fits.isNotEmpty()) now = now.map { if (it.id == p.id) it.copy(stickers = it.stickers + fits, version = it.version + 1) else it }
                count += fits.size
            }
        }
        if (maker.isBlank()) maker = author.take(NAME_MAX)
        // Delete files that found no room.
        val kept = now.flatMap { p -> p.stickers.map { it.id } }.toHashSet()
        write(now)
        for (p in from) for (s in p.stickers) if (ID.matches(s.id) && s.id !in kept) erase(s)
        return Restored(newPacks, count, over)
    }

    @Synchronized
    fun removePacks(ids: Set<String>): Int {
        val (gone, left) = packs.partition { it.id in ids }
        if (gone.isEmpty()) return 0
        write(left)
        for (p in gone) p.stickers.forEach(::erase)
        return gone.size
    }

    fun removePack(id: String) {
        removePacks(setOf(id))
    }

    fun picture(id: String, side: Int = STICKER): Bitmap? = attempt { first(file(id).readBytes())?.let { Render.limit(it, side) } }

    /** Android 8 can't decode animated WebP, so those go through [Webp.Reader]. */
    fun first(b: ByteArray): Bitmap? {
        if (!Webp.isMoving(b)) return BitmapFactory.decodeByteArray(b, 0, b.size)
        var out: Bitmap? = null
        Webp.Reader(b).play(STICKER) { _, take ->
            out = take()
            false
        }
        return out
    }

    /** A pack's name as a file name: "Família Silva!" becomes "familia-silva". */
    fun slug(name: String): String {
        val plain = Normalizer.normalize(name, Normalizer.Form.NFD).replace(Regex("[\\u0300-\\u036f\\ufe00-\\ufe0f]"), "")
        return Normalizer.normalize(plain, Normalizer.Form.NFC).lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), "-").trim('-').take(60).trimEnd('-').ifEmpty { "stickers" }
    }

    fun png(b: Bitmap): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    fun tray(p: Pack): ByteArray {
        val pic = p.coverId?.let { picture(it) } ?: throw Plain(R.string.err_save)
        return png(Render.square(pic, TRAY_SIDE)).also { if (it.size > TRAY_MAX) throw Plain(R.string.err_save) }
    }

    /** A `.wastickers` zip. With [full], an `.nbs`, which adds sounds and the cover number. */
    fun packFile(p: Pack, full: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, b: ByteArray) {
                z.putNextEntry(ZipEntry(name))
                z.write(b)
                z.closeEntry()
            }
            put("title.txt", p.name.toByteArray())
            put("author.txt", p.author.toByteArray())
            put("tray.png", tray(p))
            fun number(i: Int) = "%02d".format(Locale.ROOT, i + 1)
            if (full) put("cover.txt", number(p.stickers.indexOfFirst { it.id == p.coverId }).toByteArray())
            p.stickers.forEachIndexed { i, s ->
                put(number(i) + ".webp", file(s.id).readBytes())
                if (full) soundFile(s)?.takeIf { it.exists() }?.let { put(number(i) + "." + s.sound, it.readBytes()) }
            }
        }
        return out.toByteArray()
    }
}
