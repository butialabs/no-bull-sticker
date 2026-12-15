package br.com.butialabs.nobullsticker

import android.app.Application
import android.content.ClipData
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        TextArt.init(this)
        Emoji.init(this)
        Cutout.init(this)
    }
}

sealed interface Screen {
    data object Home : Screen
    data class OnePack(val id: String) : Screen
    data class Edit(val editor: Editor) : Screen
    data class Sounds(val pick: SoundPick) : Screen
    data class Incoming(val pick: ImportPick) : Screen
    data class Repeated(val pick: RepeatPick) : Screen
}

class Busy(@param:StringRes val what: Int) {
    /** 0 to 1, or negative when unknown. */
    var part by mutableFloatStateOf(-1f)
}

class AppState(app: Application) : AndroidViewModel(app) {
    private val c: Context get() = getApplication()
    var packs by mutableStateOf(Store.packs)
        private set
    var tab by mutableIntStateOf(0)
    val screens = mutableStateListOf<Screen>(Screen.Home)
    val packPicks = Picks()
    val stickerPicks = Picks()
    var busy by mutableStateOf<Busy?>(null)
        private set
    var note by mutableStateOf<String?>(null)
    private val notes = app.getSharedPreferences("app", Context.MODE_PRIVATE)
    var lastBackup by mutableLongStateOf(notes.getLong("backup", 0))
        private set
    val backupPlace get() = notes.getString("backupPlace", null)?.let(Uri::parse)
    private var job: Job? = null

    init {
        Store.onChange = { l -> viewModelScope.launch { packs = l } }
    }

    fun say(@StringRes text: Int, vararg args: Any) {
        note = c.spoken().getString(text, *args)
    }

    fun back() {
        stickerPicks.stop()
        if (screens.size > 1) screens.removeAt(screens.lastIndex)
    }

    fun work(@StringRes what: Int? = null, f: suspend CoroutineScope.(Busy) -> Unit) {
        if (busy != null) return
        val b = Busy(what ?: R.string.opening)
        if (what != null) busy = b
        job = viewModelScope.launch {
            try {
                f(b)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Plain) {
                say(e.text)
            } catch (e: OutOfMemoryError) {
                say(R.string.err_any)
            } catch (e: Exception) {
                android.util.Log.e("NoBull", "work", e)
                say(R.string.err_any)
            } finally {
                if (busy === b) busy = null
            }
        }
    }

    fun stopWork() {
        job?.cancel()
        busy = null
    }

    fun edit(pack: String? = null, start: (Editor) -> Unit = {}) {
        val e = Editor(this, pack)
        screens += Screen.Edit(e)
        start(e)
    }

    fun saved(into: List<Pack>) {
        stickerPicks.stop()
        packPicks.stop()
        screens.removeAll { it !is Screen.Home }
        val one = into.singleOrNull()
        if (one != null) {
            screens += Screen.OnePack(one.id)
            say(R.string.saved_in, one.name)
        } else {
            tab = 0
            count(R.plurals.saved_many, into.size)
        }
    }

    private fun count(@PluralsRes text: Int, n: Int) {
        note = many(text, n)
    }

    private fun many(@PluralsRes text: Int, n: Int) = c.spoken().resources.getQuantityString(text, n, n)

    private fun out(n: Int) = if (n > 0) many(R.plurals.no_room, n) else null

    fun move(ids: Set<String>, to: String) = work { count(R.plurals.moved, Store.move(ids, to)) }

    fun moveToNew(ids: Set<String>, name: String, moving: Boolean) = work {
        val p = Store.newPack(c.nameOr(name), moving)
        try {
            count(R.plurals.moved, Store.move(ids, p.id))
        } catch (e: Exception) {
            Store.removePack(p.id)
            throw e
        }
    }

    fun deletePacks(ids: Set<String>) = work { count(R.plurals.packs_deleted, Store.removePacks(ids)) }

    fun deleteStickers(pack: String, ids: Set<String>) = work { count(R.plurals.stickers_deleted, Store.removeStickers(pack, ids)) }

    fun findRepeats(pack: String? = null) = work(R.string.repeats_looking) { b ->
        val found = Repeats.find(Store.packs.filter { pack == null || it.id == pack }) { b.part = it }
        if (found.isEmpty()) say(R.string.repeats_none) else screens += Screen.Repeated(RepeatPick(this@AppState, found, pack))
    }

    fun deleteRepeats(p: RepeatPick) = work {
        val n = Store.removeStickers(p.on.keys.toSet(), p.heirs())
        screens.removeAll { it is Screen.Repeated }
        count(R.plurals.stickers_deleted, n)
    }

    fun merge(into: String, from: List<String>) = work {
        val left = Store.merge(into, from)
        if (left == 0) say(R.string.merged) else count(R.plurals.merged_left, left)
    }

    fun addMany(pack: String, files: List<Uri>, cut: Boolean) = work(R.string.making) { b ->
        val p = Store[pack] ?: return@work
        var failed: Int? = null
        val list = files.take(max(0, p.room))
        withContext(Dispatchers.Default) {
            for ((i, f) in list.withIndex()) {
                b.part = i / list.size.toFloat()
                try {
                    val layer = when (val o = Media.open(c, f)) {
                        is Opened.Still -> {
                            if (p.moving) throw Plain(R.string.err_kind)
                            val mask = if (cut) Cutout.find(o.pic) else null
                            Layer.picture(Frames.still(mask?.let { Cutout.cut(o.pic, it) } ?: o.pic))
                        }
                        is Opened.Anim -> {
                            if (!p.moving) throw Plain(R.string.err_kind)
                            Layer.picture(if (cut) Cutout.all(o.frames) {} else o.frames)
                        }
                        is Opened.Video -> throw Plain(R.string.err_kind)
                    }
                    Store.add(pack, sticker(Doc(listOf(layer))) {})
                } catch (e: Plain) {
                    failed = e.text
                }
            }
        }
        val said = listOfNotNull(failed?.let { c.spoken().getString(if (files.size == 1) it else R.string.some_failed) }, out(files.size - list.size))
        if (said.isNotEmpty()) note = said.joinToString(" ")
    }

    fun sticker(doc: Doc, progress: (Float) -> Unit): ByteArray {
        if (!doc.moving) return Webp.still(Render.compose(doc))
        val (n, step) = Render.timeline(doc)
        return Webp.moving(n, step, { Render.compose(doc, ms = it * step.toLong()) }, progress)
    }

    private fun shared(name: String, data: ByteArray): Uri {
        val dir = File(c.cacheDir, "shared").apply {
            deleteRecursively()
            mkdirs()
        }
        val f = File(dir, name).apply { writeBytes(data) }
        return FileProvider.getUriForFile(c, c.packageName + ".files", f)
    }

    private fun send(from: Context, uri: Uri, type: String, notHere: Boolean = false) {
        val i = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri(null, uri)
        val ask = Intent.createChooser(i, null)
        if (notHere) ask.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(c, MainActivity::class.java)))
        from.startActivity(ask)
    }

    fun share(from: Context, s: Sticker, moving: Boolean) = work {
        val uri = withContext(Dispatchers.IO) {
            if (moving) shared("sticker.webp", Store.file(s.id).readBytes())
            else shared("sticker.png", Store.png(Store.picture(s.id) ?: throw Plain(R.string.err_open)))
        }
        send(from, uri, if (moving) "image/webp" else "image/png")
    }

    /** [full] sends an `.nbs`; otherwise a `.wastickers`, which has no sounds. */
    fun sharePack(from: Context, p: Pack, full: Boolean) = work(R.string.opening) {
        send(from, withContext(Dispatchers.IO) { shared(Store.slug(p.name) + if (full) ".nbs" else ".wastickers", Store.packFile(p, full)) }, "application/octet-stream", true)
    }

    val canUseGallery = Build.VERSION.SDK_INT >= 29

    fun toGallery(s: Sticker, moving: Boolean) = work {
        if (Build.VERSION.SDK_INT < 29) return@work
        withContext(Dispatchers.IO) {
            val data = if (moving) Store.file(s.id).readBytes() else Store.png(Store.picture(s.id) ?: throw Plain(R.string.err_open))
            val v = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "sticker-${s.id.take(8)}" + if (moving) ".webp" else ".png")
                put(MediaStore.Images.Media.MIME_TYPE, if (moving) "image/webp" else "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/No Bull Sticker")
            }
            val r = c.contentResolver
            val uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: throw Plain(R.string.err_save)
            (r.openOutputStream(uri) ?: throw Plain(R.string.err_save)).use { it.write(data) }
        }
        say(R.string.in_gallery)
    }

    fun editCopy(pack: String, s: Sticker) = edit(pack) { e ->
        work(R.string.opening) {
            val o = withContext(Dispatchers.Default) { Media.open(c, Uri.fromFile(Store.file(s.id))) }
            when (o) {
                is Opened.Still -> e.add(Layer.picture(Frames.still(o.pic)))
                is Opened.Anim -> e.add(Layer.picture(o.frames))
                is Opened.Video -> {}
            }
            e.sound = heard(s)
        }
    }

    private suspend fun heard(s: Sticker) = Store.soundFile(s)?.let { f ->
        runInterruptible(Dispatchers.IO) { attempt { Sound.read(c, Uri.fromFile(f)) } }
    }

    fun play(s: Sticker) = work { heard(s)?.let(Player::play) }

    fun editSound(pack: String, s: Sticker) = work(R.string.opening) {
        screens += Screen.Sounds(SoundPick(this@AppState, heard(s)) { pcm ->
            work(R.string.saving) {
                withContext(Dispatchers.IO) { Store.setSound(pack, s.id, pcm?.let { Sound.pack(c, it) }) }
                say(if (pcm == null) R.string.sound_gone else R.string.sound_saved)
            }
        })
    }

    fun lookForStickers(folder: Uri) = work(R.string.import_looking) { b ->
        val found = runInterruptible(Dispatchers.IO) { Import.look(c, folder) { b.part = it } }
        screens += Screen.Incoming(ImportPick(this@AppState, found))
    }

    private fun readPackFile(file: Uri): Unpacked {
        val s = attempt { c.contentResolver.openInputStream(file) } ?: throw Plain(R.string.err_open)
        return s.use { Import.packFile(this, c, it) { if (Thread.interrupted()) throw InterruptedException() } }
    }

    fun openPackFile(file: Uri) = work(R.string.import_busy) {
        keep(runInterruptible(Dispatchers.IO) { readPackFile(file) })
    }

    var offered by mutableStateOf<Unpacked?>(null)
        private set

    fun offer(file: Uri) = work(R.string.opening) { offered = runInterruptible(Dispatchers.IO) { readPackFile(file) } }

    fun answer(yes: Boolean) {
        val l = offered ?: return
        offered = null
        if (yes) work(R.string.import_busy) { keep(l) }
    }

    private suspend fun keep(l: Unpacked) {
        val new = withContext(Dispatchers.IO) { Store.addPacks(l.packs) }
        brought(new.sumOf { it.stickers.size }, new.size, left = l.left)
        // Don't leave a screen with unsaved work.
        if (new.size == 1 && screens.all { it is Screen.Home || it is Screen.OnePack }) {
            screens.removeAll { it !is Screen.Home }
            screens += Screen.OnePack(new[0].id)
        }
    }

    fun bringIn(groups: List<Pair<Group, List<Found>>>) = work(R.string.import_busy) { b ->
        val count = groups.sumOf { it.second.size }
        var failed = 0
        val new = ArrayList<Pack>()
        fun done() {
            val ids = new.map { it.id }
            val mine = ids.toHashSet()
            Store.order(ids + Store.packs.map { it.id }.filter { it !in mine })
            screens.removeAll { it is Screen.Incoming }
            brought(new.sumOf { it.stickers.size }, new.size, failed)
        }
        try {
            runInterruptible(Dispatchers.IO) {
                var done = 0
                for ((g, found) in groups) {
                    val name = c.nameOr(g.name)
                    val files = ArrayList<Piece>()
                    var made = 0
                    fun save(l: List<Piece>) {
                        val packs = Import.packs(name, g.author, l, first = made)
                        made += packs.size
                        new += Store.addPacks(packs)
                    }
                    for (f in found) {
                        if (Thread.interrupted()) throw InterruptedException()
                        b.part = ++done / count.toFloat()
                        val piece = attempt { Piece(Import.fit(this@AppState, Import.read(c, f))) }
                        if (piece == null) failed++ else files += piece
                        if (files.size == 2 * Store.MOST) {
                            val full = files.subList(0, Store.MOST)
                            save(full.toList())
                            full.clear()
                        }
                    }
                    if (files.isNotEmpty()) save(files)
                }
            }
        } catch (e: CancellationException) {
            if (new.isNotEmpty()) done()
            throw e
        }
        done()
    }

    private fun brought(n: Int, packs: Int, failed: Int = 0, left: Int = 0) {
        tab = 0
        val text = if (packs > 1) c.spoken().resources.getQuantityString(R.plurals.imported_packs, n, n, packs) else many(R.plurals.imported, n)
        note = listOfNotNull(text, if (failed > 0) many(R.plurals.n_failed, failed) else null, out(left)).joinToString(" ")
    }

    fun backup(to: Uri) = work(R.string.backup_busy) { b ->
        runInterruptible(Dispatchers.IO) {
            runCatching {
                requireNotNull(c.contentResolver.openOutputStream(to, "w")).use { o -> Backup.write(o) { b.part = it } }
            }.onFailure {
                if (it is InterruptedException) throw it
                android.util.Log.w("NoBull", "backup", it)
                throw Plain(R.string.err_backup_save)
            }
        }
        lastBackup = System.currentTimeMillis()
        notes.edit().putLong("backup", lastBackup).putString("backupPlace", to.toString()).apply()
        say(R.string.backup_done)
    }

    fun restore(from: Uri) = work(R.string.restore_busy) { b ->
        val back = runInterruptible(Dispatchers.IO) {
            val s = attempt { c.contentResolver.openInputStream(from) } ?: throw Plain(R.string.err_open)
            s.use { Backup.read(c, it) { p -> b.part = p } }
        }
        val text = if (back.stickers == 0 && back.packs == 0) null else many(R.plurals.restored, back.stickers)
        if (text != null) tab = 0
        note = listOfNotNull(text, out(back.left)).joinToString(" ").ifEmpty { c.spoken().getString(R.string.restore_nothing) }
    }
}
