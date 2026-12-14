package br.com.butialabs.nobullsticker

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.max

class Twin(val pack: Pack, val sticker: Sticker) {
    val at = pack.stickers.indexOf(sticker)
}

class Alike(val all: List<Twin>) {
    /** The one to keep: with a sound, else a cover, else the first. */
    val best = best(all)

    /** Extra copies inside one pack. Copies across packs may be on purpose. */
    val spare = all.groupBy { it.pack.id }.values.flatMap { l -> l - best(l) }

    private fun best(l: List<Twin>) = l.find { it.sticker.sound != null } ?: l.find { it.pack.coverId == it.sticker.id } ?: l[0]
}

object Repeats {
    /** Pictures are compared at this size, and match when no block differs by more than this. */
    private const val SIDE = 64
    private const val CELL = 4
    private const val CELLS = SIDE / CELL
    const val MOST_APART = 14

    /** Alpha and colours of each point, and the mean of each block. */
    class Small(val dots: ByteArray, val means: ByteArray)

    class Look(val id: String, val moving: Boolean, val core: String, val ms: Int, val first: Small, rest: () -> List<Small>) {
        /** Later frames, read only when the first one matches. */
        val rest by lazy(rest)
    }

    fun small(b: Bitmap): Small {
        val full = if (b.width == STICKER && b.height == STICKER) b else Bitmap.createScaledBitmap(b, STICKER, STICKER, true)
        val px = IntArray(STICKER * STICKER).also { full.getPixels(it, 0, STICKER, 0, 0, STICKER, STICKER) }
        val step = STICKER / SIDE
        val sums = IntArray(SIDE * SIDE * 4)
        for (y in 0 until STICKER) for (x in 0 until STICKER) {
            val p = px[y * STICKER + x]
            val a = p ushr 24
            if (a == 0) continue
            val at = (y / step * SIDE + x / step) * 4
            // Ignore the colour of transparent points.
            sums[at] += a
            sums[at + 1] += (p shr 16 and 255) * a / 255
            sums[at + 2] += (p shr 8 and 255) * a / 255
            sums[at + 3] += (p and 255) * a / 255
        }
        val dots = ByteArray(sums.size) { (sums[it] / (step * step)).toByte() }
        val squares = IntArray(CELLS * CELLS * 4)
        for (i in dots.indices) squares[square(i)] += dots[i].toInt() and 255
        return Small(dots, ByteArray(squares.size) { (squares[it] / (CELL * CELL)).toByte() })
    }

    private fun square(i: Int): Int {
        val dot = i / 4
        return (dot / SIDE / CELL * CELLS + dot % SIDE / CELL) * 4 + i % 4
    }

    private fun gap(a: Byte, b: Byte) = abs((a.toInt() and 255) - (b.toInt() and 255))

    /** Difference in the block where they differ most, 0 to 255. */
    fun apart(a: Small, b: Small): Int {
        // Means never differ more than the points do, and are quick to compare.
        for (i in a.means.indices) gap(a.means[i], b.means[i]).let { if (it > MOST_APART + 1) return it }
        val sums = IntArray(a.means.size)
        for (i in a.dots.indices) sums[square(i)] += gap(a.dots[i], b.dots[i])
        return sums.max() / (CELL * CELL)
    }

    fun same(a: Look, b: Look): Boolean {
        if (a.moving != b.moving) return false
        if (a.core == b.core) return true
        if (abs(a.ms - b.ms) > max(100, a.ms / 20) || apart(a.first, b.first) > MOST_APART) return false
        return a.rest.size == b.rest.size && a.rest.zip(b.rest).all { (x, y) -> apart(x, y) <= MOST_APART }
    }

    fun look(id: String, load: () -> ByteArray): Look? = attempt {
        val b = load()
        val first = Store.first(b)?.let(::small) ?: return@attempt null
        if (!Webp.isMoving(b)) return@attempt Look(id, false, Webp.core(b), 0, first) { emptyList() }
        val ms = Webp.Reader(b).times.sum()
        Look(id, true, Webp.core(b), ms, first) { attempt { later(Webp.Reader(load())) } ?: emptyList() }
    }

    private fun later(r: Webp.Reader): List<Small> {
        val all = r.times.sum()
        val want = (1..4).map { all * it / 5 }
        val out = ArrayList<Small>()
        var end = 0
        r.play(STICKER) { i, take ->
            end += r.times[i]
            if (out.size < want.size && want[out.size] < end) {
                val s = small(take())
                while (out.size < want.size && want[out.size] < end) out += s
            }
            out.size < want.size
        }
        return out
    }

    /** Compares with the first of each group, so near matches don't chain together. */
    fun group(all: List<Look>, check: () -> Unit = {}): List<List<String>> {
        val groups = ArrayList<Pair<Look, ArrayList<String>>>()
        val exact = HashMap<Pair<String, Boolean>, ArrayList<String>>()
        for (x in all) {
            check()
            val key = x.core to x.moving
            val mine = exact[key] ?: groups.find { same(it.first, x) }?.second ?: ArrayList<String>().also { groups += x to it }
            exact[key] = mine
            mine += x.id
        }
        return groups.map { it.second }.filter { it.size > 1 }
    }

    suspend fun find(packs: List<Pack>, progress: (Float) -> Unit): List<Alike> = withContext(Dispatchers.Default) {
        val all = packs.flatMap { p -> p.stickers.map { Twin(p, it) } }
        val by = all.associateBy { it.sticker.id }
        val done = AtomicInteger()
        val next = AtomicInteger()
        val looks = arrayOfNulls<Look>(all.size)
        coroutineScope {
            List(Runtime.getRuntime().availableProcessors().coerceIn(2, 6)) {
                async {
                    while (true) {
                        ensureActive()
                        val i = next.getAndIncrement()
                        if (i >= all.size) break
                        val id = all[i].sticker.id
                        looks[i] = look(id) { Store.file(id).readBytes() }
                        progress(done.incrementAndGet() / all.size.toFloat())
                    }
                }
            }.awaitAll()
        }
        group(looks.filterNotNull()) { ensureActive() }.map { l -> Alike(l.map(by::getValue)) }
    }
}

/** [pack] is null when all packs were searched. */
class RepeatPick(val app: AppState, val found: List<Alike>, val pack: String?) {
    val on = mutableStateMapOf<String, Boolean>().apply { for (g in found) for (x in g.spare) put(x.sticker.id, true) }

    fun flip(x: Twin) {
        if (on.remove(x.sticker.id) == null) on[x.sticker.id] = true
    }

    fun copies(g: Alike) = g.all.all { (it.sticker.id in on) == (it !== g.best) }

    fun copies(g: Alike, yes: Boolean) = g.all.forEach { if (yes && it !== g.best) on[it.sticker.id] = true else on.remove(it.sticker.id) }

    fun none(g: Alike) = g.all.all { it.sticker.id in on }

    /** Maps each deleted sticker to its copy that stays in the same pack. */
    fun heirs(): Map<String, String> = found.flatMap { g ->
        val stay = g.all.filter { it.sticker.id !in on }.associateBy { it.pack.id }
        g.all.filter { it.sticker.id in on }.mapNotNull { x -> stay[x.pack.id]?.let { x.sticker.id to it.sticker.id } }
    }.toMap()
}

@Composable
fun RepeatsScreen(p: RepeatPick) {
    BackHandler { p.app.back() }
    var asking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ic.BACK, stringResource(R.string.back)) { p.app.back() }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(stringResource(R.string.repeats), Modifier.title(), fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
                p.pack?.let { id -> Store[id] }?.let { Text(it.name, color = Ink2, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        val grid = rememberLazyGridState()
        ScrollBar(rememberRoll(grid), Modifier.weight(1f).fillMaxWidth()) {
            LazyVerticalGrid(
                GridCells.Adaptive(92.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)), Modifier.fillMaxSize(), grid, contentPadding = PaddingValues(16.dp, 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Text(stringResource(if (p.pack == null) R.string.repeats_hint_all else R.string.repeats_hint), color = Ink2, fontSize = 14.sp, lineHeight = 19.sp)
                        if (p.found.size > 1) {
                            val on = p.found.all(p::copies)
                            TextButton({ p.found.forEach { p.copies(it, !on) } }, Modifier.align(Alignment.End)) {
                                Text(stringResource(if (on) R.string.repeats_no else R.string.repeats_all), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                for (g in p.found) {
                    item(span = { GridItemSpan(maxLineSpan) }) { Head(p, g) }
                    items(g.all, key = { it.sticker.id }) { Cell(p, it) }
                }
            }
        }
        val n = p.on.size
        BigButton(
            if (n == 0) stringResource(R.string.repeats_pick) else pluralStringResource(R.plurals.delete_n, n, n),
            Modifier.fillMaxWidth().padding(16.dp, 8.dp), Ic.TRASH, n > 0 && p.app.busy == null,
        ) { asking = true }
    }
    if (asking) Ask(pluralStringResource(R.plurals.delete_stickers, p.on.size, p.on.size), pluralStringResource(R.plurals.delete_stickers_text, p.on.size), { asking = false }) {
        asking = false
        p.app.deleteRepeats(p)
    }
}

@Composable
private fun Head(p: RepeatPick, g: Alike) = Column(Modifier.padding(top = 10.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(pluralStringResource(R.plurals.n_alike, g.all.size, g.all.size), Modifier.weight(1f).title(), fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
        val on = p.copies(g)
        TextButton({ p.copies(g, !on) }) { Text(stringResource(if (on) R.string.import_none else R.string.repeats_copies), fontWeight = FontWeight.SemiBold) }
    }
    if (p.none(g)) Text(
        stringResource(R.string.repeats_gone), Modifier.padding(bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, RedInk, 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun Cell(p: RepeatPick, x: Twin) {
    val on = x.sticker.id in p.on
    val shape = RoundedCornerShape(14.dp)
    val number = stringResource(R.string.sticker_n, x.at + 1)
    Column(Modifier.clip(shape).toggleable(on, role = Role.Checkbox) { p.flip(x) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(if (on) SoftBlue else PaleBlue, shape).border(2.dp, if (on) Primary else Color.Transparent, shape)) {
            StickerPic(x.sticker.id, Modifier.fillMaxSize().padding(8.dp), name = if (p.pack == null) number else null)
            Tick(on, Modifier.align(Alignment.TopStart).padding(6.dp))
            if (x.sticker.sound != null) SoundMark(Modifier.align(Alignment.BottomEnd).padding(6.dp))
        }
        Text(
            if (p.pack == null) x.pack.name else number, Modifier.padding(2.dp, 4.dp), Ink2, 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun SoundMark(modifier: Modifier) {
    val loud = stringResource(R.string.has_sound)
    Box(modifier.size(24.dp).background(Primary, CircleShape).semantics { contentDescription = loud }, Alignment.Center) { Icon(Ic.SPEAKER, 14.dp, Color.White) }
}
