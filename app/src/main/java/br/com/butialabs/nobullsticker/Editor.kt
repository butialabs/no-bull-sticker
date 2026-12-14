package br.com.butialabs.nobullsticker

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Panel { TEXT, EMOJI, STICKERS, BORDER, BACK }

data class Typing(val id: Long?, val spec: TextSpec, val before: Doc)

class Editor(val app: AppState, val pack: String?) {
    var doc by mutableStateOf(Doc())
    val undo = mutableStateListOf<Doc>()
    val redo = mutableStateListOf<Doc>()
    var sel by mutableStateOf<Long?>(null)
    var panel by mutableStateOf<Panel?>(null)
        private set
    var typing by mutableStateOf<Typing?>(null)
        private set
    private var style = TextSpec()
    var adjust by mutableStateOf<Adjust?>(null)
    var trim by mutableStateOf<Trim?>(null)
    var shaping by mutableStateOf<ShapePick?>(null)
    var sound by mutableStateOf<ShortArray?>(null)
    /** The layer just cut, which flashes blue, and a counter to flash it again. */
    var flashId by mutableStateOf<Long?>(null)
    var flashes by mutableLongStateOf(0)
    /** Kept so the border comes back as it was when switched on again. */
    private var edge = Edge()
    private var edged = false
    var saving by mutableStateOf(false)
    var leaving by mutableStateOf(false)

    val dirty get() = doc.layers.isNotEmpty() || undo.isNotEmpty() || sound != null
    private val ctx get() = app.getApplication<App>()

    fun push(before: Doc) {
        if (before == doc) return
        undo += before
        if (undo.size > 100) undo.removeAt(0)
        redo.clear()
    }

    fun change(f: (Doc) -> Doc) {
        val b = doc
        doc = f(b)
        push(b)
        if (doc[sel] == null) sel = null
    }

    fun step(forward: Boolean) {
        endText()
        val (from, to) = if (forward) redo to undo else undo to redo
        val d = from.removeLastOrNull() ?: return
        to += doc
        doc = d
        if (doc[sel] == null) sel = null
    }

    fun add(l: Layer) {
        // Don't hide a new decoration behind the last one.
        val k = if (l.kind == Kind.DECORATION) doc.layers.count { it.kind == Kind.DECORATION } % 5 * 16f else 0f
        val n = l.copy(x = l.x + k, y = l.y + k)
        change { it.add(n) }
        if (n.kind != Kind.BACKGROUND) sel = n.id
    }

    fun show(p: Panel?) {
        val same = panel == p
        endText()
        panel = if (same) null else p
        if (panel == Panel.TEXT) beginText(null)
        // Opening the panel for the first time turns the border on.
        if (panel == Panel.BORDER && !edged) border(true)
    }

    fun border(on: Boolean) {
        edged = true
        doc.border?.let { edge = it }
        if (on != (doc.border != null)) change { it.copy(border = if (on) edge else null) }
    }

    fun open(uri: Uri) = app.work(R.string.opening) {
        endText()
        when (val o = withContext(Dispatchers.Default) { Media.open(ctx, uri) }) {
            is Opened.Still -> adjust = Adjust(this@Editor, null, o.pic, null)
            is Opened.Anim -> {
                add(Layer.picture(o.frames))
                if (o.cutShort) app.say(R.string.gif_cut)
            }
            is Opened.Video -> trim = withContext(Dispatchers.IO) { Trim(this@Editor, Video(ctx, o.uri)) }
        }
    }

    fun openBackground(uri: Uri) = app.work(R.string.opening) {
        val b = withContext(Dispatchers.Default) {
            when (val o = Media.open(ctx, uri)) {
                is Opened.Still -> o.pic
                is Opened.Anim -> o.frames.pics[0]
                is Opened.Video -> throw Plain(R.string.err_picture)
            }
        }
        change { it.add(Layer.backdrop(b)) }
    }

    fun applyCut(a: Adjust) = app.work(R.string.opening) {
        val b = withContext(Dispatchers.Default) { Cutout.cut(a.original, a.mask) } ?: return@work
        val f = Frames.still(b)
        val cut = Cut(a.original, a.mask)
        val old = doc[a.layer]
        if (old == null) {
            add(Layer.picture(f, cut))
        } else {
            // Keep the chosen shape while the picture has the same size.
            val was = old.content as? Content.Picture
            val n = Layer.picture(f, cut, was?.crop?.let { if (was.frames.w == f.w && was.frames.h == f.h) it else Crop(it.shape) })
            change { d -> d.change(old.id) { it.copy(content = n.content, w = n.w, h = n.h) } }
        }
        adjust = null
        flash(sel)
    }

    fun flash(id: Long?) {
        flashId = id
        flashes++
    }

    fun cutAgain(l: Layer) {
        endText()
        val p = l.content as? Content.Picture ?: return
        if (!p.frames.moving) {
            adjust = Adjust(this, l.id, p.cut?.original ?: p.frames.pics[0], p.cut?.mask)
            return
        }
        app.work(R.string.cut_every) { b ->
            val from = p.crop?.let { withContext(Dispatchers.Default) { it.bake(p.frames) } } ?: p.frames
            val f = withContext(Dispatchers.Default) { Cutout.all(from) { b.part = it } }
            // Keep the subject the same size on the canvas.
            val k = l.w / from.w
            change { d -> d.change(l.id) { it.copy(content = Content.Picture(f), w = f.w * k, h = f.h * k) } }
            flash(l.id)
        }
    }

    fun pickShape(l: Layer) {
        endText()
        shaping = ShapePick(this, l.id, l.content as? Content.Picture ?: return)
    }

    fun applyShape(p: ShapePick) {
        shaping = null
        val n = Layer.picture(p.content.frames, p.content.cut, p.framing.crop)
        change { d -> d.change(p.layer) { it.copy(content = n.content, w = n.w, h = n.h) } }
    }

    fun pickSound() {
        endText()
        app.screens += Screen.Sounds(SoundPick(app, sound) { sound = it })
    }

    fun beginText(id: Long?) {
        endText()
        val spec = (doc[id]?.content as? Content.Words)?.spec ?: style
        typing = Typing(id, spec, doc)
        sel = id
        panel = Panel.TEXT
    }

    fun type(spec: TextSpec) {
        val t = typing ?: return
        var id = t.id
        val old = doc[id]
        if (spec.text.isBlank()) {
            if (id != null) doc = doc.remove(id)
            id = null
        } else {
            val n = Layer.words(spec)
            val edge = when (spec.side) {
                Side.LEFT -> TextArt.MARGIN + n.w / 2
                Side.RIGHT -> CANVAS - TextArt.MARGIN - n.w / 2
                Side.CENTER -> CANVAS / 2
            }
            if (old == null) {
                val l = n.copy(x = edge)
                id = l.id
                doc = doc.add(l)
            } else {
                val grow = (n.w - old.w) * old.scale / 2
                val x = when {
                    (old.content as Content.Words).spec.side != spec.side -> when (spec.side) {
                        Side.LEFT -> TextArt.MARGIN + n.w * old.scale / 2
                        Side.RIGHT -> CANVAS - TextArt.MARGIN - n.w * old.scale / 2
                        Side.CENTER -> CANVAS / 2
                    }
                    spec.side == Side.LEFT -> old.x + grow
                    spec.side == Side.RIGHT -> old.x - grow
                    else -> old.x
                }
                doc = doc.change(id) { it.copy(content = n.content, w = n.w, h = n.h, x = x) }
            }
        }
        sel = id
        typing = t.copy(id = id, spec = spec)
    }

    fun endText() {
        val t = typing ?: return
        typing = null
        style = t.spec.copy(text = "")
        val was = (t.before[t.id]?.content as? Content.Words)?.spec
        if (doc.layers.size != t.before.layers.size || (t.id != null && was != t.spec) || doc[t.id] != t.before[t.id]) push(t.before)
        if (panel == Panel.TEXT) panel = null
    }

    fun save(into: List<Pack>, newName: String?) = app.work(R.string.saving) { b ->
        val d = doc
        val pcm = sound
        val all = withContext(Dispatchers.Default) {
            val data = app.sticker(d) { b.part = it }
            val heard = pcm?.let { Sound.pack(ctx, it) }
            val new = newName?.let { Store.newPack(ctx.nameOr(it), d.moving) }
            val all = into + listOfNotNull(new)
            try {
                Store.addTo(all.map { it.id }, data, heard)
            } catch (e: Exception) {
                new?.let { Store.removePack(it.id) }
                throw e
            }
            all
        }
        saving = false
        app.saved(all)
    }

    fun thumb(): Bitmap = Render.compose(doc, 256)
}
