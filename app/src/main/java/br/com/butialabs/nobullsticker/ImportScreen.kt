package br.com.butialabs.nobullsticker

import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class ImportPick(val app: AppState, val found: Import.Looked) {
    val on = mutableStateMapOf<Found, Boolean>()

    fun flip(f: Found) {
        if (on.remove(f) == null) on[f] = true
    }

    fun all(g: Group, yes: Boolean) = g.items.forEach { if (yes) on[it] = true else on.remove(it) }

    private val counts get() = found.groups.map { g -> g.items.count { it in on } }
    val packs get() = counts.sumOf { Import.sizes(it).size }
    val split get() = counts.any { it > Store.MOST }

    fun use() = app.bringIn(found.groups.map { g -> g to g.items.filter { it in on } }.filter { it.second.isNotEmpty() })
}

@Composable
fun ImportTab(s: AppState) {
    val c = LocalContext.current
    /** The option being opened. A big folder can take a while to answer. */
    var waiting by remember { mutableStateOf<ImageVector?>(null) }
    val folder = rememberLauncherForActivityResult(OpenDocumentTree()) {
        waiting = null
        if (it != null) s.lookForStickers(it)
    }
    val file = rememberLauncherForActivityResult(OpenDocument()) {
        waiting = null
        if (it != null) s.openPackFile(it)
    }
    val backup = rememberLauncherForActivityResult(remember { Backup.Open { s.backupPlace } }) {
        waiting = null
        if (it != null) s.restore(it)
    }

    @Composable
    fun From(icon: ImageVector, title: Int, sub: Int, go: () -> Unit) {
        val mine = waiting == icon
        Choice(icon, stringResource(title), stringResource(if (mine) R.string.import_wait else sub), waiting == null, mine) {
            waiting = icon
            go()
        }
    }
    var warning by remember { mutableStateOf(false) }
    if (warning) {
        val both = remember { StickerProvider.whatsApps(c).size > 1 }
        fun go(business: Boolean? = null) {
            warning = false
            waiting = Ic.CHAT
            folder.launch(if (business == null) Import.whatsAppFolder(c) else Import.whatsAppFolder(c, business))
        }
        AlertDialog(
            { warning = false },
            {
                if (both) Row {
                    TextButton({ go(false) }) { Text(stringResource(R.string.whatsapp_name)) }
                    TextButton({ go(true) }) { Text(stringResource(R.string.whatsapp_business_name)) }
                } else TextButton({ go() }) { Text(stringResource(R.string.import_slow_go)) }
            },
            dismissButton = { TextButton({ warning = false }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.import_slow_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.import_slow_text), fontSize = 16.sp)
                    if (both) Text(stringResource(R.string.import_which), fontSize = 16.sp)
                    Text(stringResource(R.string.import_dual), color = Ink2, fontSize = 14.sp)
                }
            },
            containerColor = Color.White,
        )
    }
    Column(Modifier.fillMaxSize().widthIn(max = 720.dp).verticalScroll(rememberScrollState()).padding(16.dp, 11.dp), Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.import_title), Modifier.padding(bottom = 4.dp).title(), fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
        val mine = waiting == Ic.CHAT
        Choice(Ic.CHAT, stringResource(R.string.import_whatsapp), stringResource(if (mine) R.string.import_wait else R.string.import_whatsapp_sub), waiting == null, mine) { warning = true }
        From(Ic.ZIP, R.string.import_file, R.string.import_file_sub) { file.launch(arrayOf("*/*")) }
        From(Ic.RESTORE, R.string.restore, R.string.restore_sub) { backup.launch(arrayOf("*/*")) }
    }
}

@Composable
fun OfferDialog(file: Unpacked, answer: (Boolean) -> Unit) {
    val l = file.packs
    val all = l.flatMap { it.stickers }
    AlertDialog(
        { answer(false) }, { TextButton({ answer(true) }) { Text(stringResource(R.string.offer_yes)) } },
        dismissButton = { TextButton({ answer(false) }) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.offer_title)) },
        text = {
            Column {
                Text(l[0].name, color = InkColor, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val n = pluralStringResource(R.plurals.n_stickers, all.size, all.size)
                Text(if (l[0].author.isEmpty()) n else "$n · ${l[0].author}", color = Ink2, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (all.size > Store.MOST) Split(l.size, Modifier.padding(top = 8.dp))
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(8.dp)) {
                    for (i in 0 until 4) {
                        val x = all.getOrNull(i)
                        if (x == null) Box(Modifier.weight(1f))
                        else BytesPic(x, Modifier.weight(1f).aspectRatio(1f).background(PaleBlue, RoundedCornerShape(12.dp)).padding(5.dp)) { x.pic }
                    }
                }
            }
        },
        containerColor = Color.White,
    )
}

@Composable
private fun Split(packs: Int, modifier: Modifier = Modifier) = Text(
    pluralStringResource(R.plurals.import_split, packs, Store.MOST, packs), modifier.semantics { liveRegion = LiveRegionMode.Polite }, InkColor, 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
)

/** Cache, so scrolling back doesn't read the files again. */
private val recent = LruCache<Uri, ImageBitmap>(150)

@Composable
private fun FoundPic(f: Found, name: String, modifier: Modifier) {
    val c = LocalContext.current
    val pic by produceState(recent[f.uri], f) {
        if (value != null) return@produceState
        // Skip those that only fly by.
        delay(150)
        value = withContext(Dispatchers.IO) { firstPic { Import.read(c, f) } }?.also { recent.put(f.uri, it) }
    }
    Box(modifier.named(name)) { pic?.let { Image(it, null, Modifier.fillMaxSize()) } }
}

private fun firstPic(load: () -> ByteArray) = attempt { Store.first(load())?.let { Render.limit(it, 256) }?.asImageBitmap() }

@Composable
private fun BytesPic(key: Any, modifier: Modifier, load: () -> ByteArray) {
    val pic by produceState<ImageBitmap?>(null, key) {
        value = withContext(Dispatchers.IO) { firstPic(load) }
    }
    Box(modifier) { pic?.let { Image(it, null, Modifier.fillMaxSize()) } }
}

@Composable
fun ImportScreen(p: ImportPick) {
    BackHandler { p.app.back() }
    Column(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ic.BACK, stringResource(R.string.back)) { p.app.back() }
            Text(stringResource(R.string.import_pick), Modifier.weight(1f).padding(start = 4.dp).title(), fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val grid = rememberLazyGridState()
        ScrollBar(rememberRoll(grid), Modifier.weight(1f).fillMaxWidth()) { LazyVerticalGrid(
            GridCells.Adaptive(76.dp), Modifier.fillMaxSize(), grid, contentPadding = PaddingValues(16.dp, 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(if (p.found.more) R.string.import_more else R.string.import_hint, Import.MOST_FILES), color = Ink2, fontSize = 14.sp) }
            for (g in p.found.groups) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    val all = g.items.all { it in p.on }
                    Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (g.loose) stringResource(R.string.import_loose) else g.name, Modifier.weight(1f, false).title(),
                                    fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                if (g.moving) Badge()
                            }
                            val n = pluralStringResource(R.plurals.n_stickers, g.items.size, g.items.size)
                            Text(if (g.author.isEmpty()) n else "$n · ${g.author}", color = Ink2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton({ p.all(g, !all) }) { Text(stringResource(if (all) R.string.import_none else R.string.import_all), fontWeight = FontWeight.SemiBold) }
                    }
                }
                itemsIndexed(g.items) { i, f ->
                    val on = f in p.on
                    Box(
                        Modifier.aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(if (on) SoftBlue else PaleBlue)
                            .border(2.dp, if (on) Primary else Color.Transparent, RoundedCornerShape(14.dp))
                            .toggleable(on, role = Role.Checkbox) { p.flip(f) },
                    ) {
                        FoundPic(f, stringResource(R.string.sticker_n, i + 1), Modifier.fillMaxSize())
                        Tick(on, Modifier.align(Alignment.TopEnd).padding(4.dp))
                    }
                }
            }
        } }
        val n = p.on.size
        if (p.split) Split(p.packs, Modifier.fillMaxWidth().padding(16.dp, 8.dp, 16.dp, 0.dp))
        var asking by remember { mutableStateOf(false) }
        BigButton(
            if (n == 0) stringResource(R.string.import_title) else pluralStringResource(R.plurals.import_n, n, n),
            Modifier.fillMaxWidth().padding(16.dp, 8.dp), Ic.DOWNLOAD, n > 0 && p.app.busy == null,
        ) { asking = true }
        if (asking) AlertDialog(
            { asking = false },
            {
                TextButton({
                    asking = false
                    p.use()
                }) { Text(stringResource(R.string.import_title)) }
            },
            dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(pluralStringResource(R.plurals.import_n, n, n)) },
            text = {
                Column {
                    Text(pluralStringResource(R.plurals.import_confirm, n, n), fontSize = 16.sp)
                    if (p.split) Split(p.packs, Modifier.padding(top = 8.dp))
                }
            },
            containerColor = Color.White,
        )
    }
}
