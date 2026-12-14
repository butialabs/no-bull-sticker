package br.com.butialabs.nobullsticker

import android.app.Activity
import android.content.ActivityNotFoundException
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Over { ADD, DETAILS, DELETE, NO_WHATSAPP, SHARE, MOVE_PICKED, DELETE_PICKED }

@Composable
fun PackScreen(s: AppState, id: String) {
    BackHandler { s.back() }
    val p = s.packs.find { it.id == id }
    if (p == null) {
        // Just created or deleted: the list is about to update.
        LaunchedEffect(Unit) { if (Store[id] == null) s.back() }
        return
    }
    val c = LocalContext.current
    val picks = s.stickerPicks
    val ids = p.stickers.map { it.id }
    val picked = picks.among(ids)
    val choosing = picks.on && ids.isNotEmpty()
    BackHandler(picks.on) { picks.stop() }
    var over by remember { mutableStateOf<Over?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    var onward by remember { mutableStateOf(false) }
    var holder by remember { mutableStateOf<String?>(null) }
    var visits by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(id) {
        visits++
        onPauseOrDispose {}
    }
    LaunchedEffect(id, visits) {
        val guess = holder
        holder = withContext(Dispatchers.IO) { StickerProvider.holder(c, id, guess) }
    }
    val chat = rememberLauncherForActivityResult(StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            holder = holder ?: StickerProvider.whatsApps(c).firstOrNull()
            s.say(if (Store[id]?.let { StickerProvider.leftSilent(c, it) } == true) R.string.whatsapp_silent else R.string.whatsapp_ok)
        } else if (r.data?.getStringExtra("validation_error") != null) {
            android.util.Log.w("NoBull", r.data?.getStringExtra("validation_error") ?: "")
            s.say(R.string.whatsapp_no)
        }
    }
    fun send() {
        val now = Store[id] ?: return
        if (now.author.isBlank()) {
            onward = true
            over = Over.DETAILS
        } else if (!StickerProvider.hasWhatsApp(c)) {
            over = Over.NO_WHATSAPP
        } else {
            try {
                StickerProvider.prepare(c, now)
                chat.launch(StickerProvider.addIntent(c, now))
            } catch (e: ActivityNotFoundException) {
                over = Over.NO_WHATSAPP
            }
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (choosing) PickBar(
            if (picked.isEmpty()) stringResource(R.string.import_pick) else pluralStringResource(R.plurals.stickers_picked, picked.size, picked.size),
            picked.size == ids.size, { picks.set(ids, it) }, picks::stop, Modifier.padding(horizontal = 4.dp),
        ) else Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ic.BACK, stringResource(R.string.back)) { s.back() }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, Modifier.weight(1f, false).title(), fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (p.moving) Badge()
                }
                if (p.author.isNotBlank()) Text(p.author, color = Ink2, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(Ic.PENCIL, stringResource(R.string.pack_details)) { over = Over.DETAILS }
            IconButton(Ic.SHARE, stringResource(R.string.share_pack), on = p.stickers.isNotEmpty()) { over = Over.SHARE }
            IconButton(Ic.TRASH, stringResource(R.string.delete)) { over = Over.DELETE }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.BottomCenter) {
            var low by remember { mutableIntStateOf(0) }
            val under = if (choosing && picked.isNotEmpty()) with(LocalDensity.current) { low.toDp() } else 12.dp
            val grid = rememberLazyGridState()
            ScrollBar(rememberRoll(grid), Modifier.fillMaxSize()) { LazyVerticalGrid(
                GridCells.Adaptive(104.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.4f)), Modifier.fillMaxSize(), grid, contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, under),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (ids.isNotEmpty()) item("head", span = { GridItemSpan(maxLineSpan) }) {
                    val count = @Composable { Text(pluralStringResource(R.plurals.n_stickers, ids.size, ids.size), color = Ink2, fontSize = 14.sp) }
                    if (choosing) Box(Modifier.heightIn(min = 48.dp).padding(start = 4.dp), Alignment.CenterStart) { count() }
                    else ListHead(Modifier.heightIn(min = 48.dp).padding(start = 4.dp), ids.size > 1, { s.findRepeats(id) }, { picks.start() }, title = count)
                }
                if (p.room > 0) item("add") {
                    Column(
                        Modifier.aspectRatio(1f).alpha(if (choosing) 0.4f else 1f).clip(RoundedCornerShape(16.dp)).background(SoftBlue)
                            .clickable(!choosing, role = Role.Button) { over = Over.ADD }.padding(4.dp),
                        Arrangement.Center, Alignment.CenterHorizontally,
                    ) {
                        Icon(Ic.PLUS, 30.dp, PrimaryDark)
                        Text(stringResource(R.string.add_stickers), color = PrimaryDark, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, textAlign = TextAlign.Center)
                    }
                }
                itemsIndexed(p.stickers, key = { _, x -> x.id }) { i, x ->
                    val on = x.id in picked
                    val shape = RoundedCornerShape(16.dp)
                    Box(
                        Modifier.aspectRatio(1f).clip(shape).background(if (on) SoftBlue else PaleBlue).border(2.dp, if (on) Primary else Color.Transparent, shape)
                            .pickable(picks, x.id, on) { open = x.id },
                    ) {
                        StickerPic(x.id, Modifier.fillMaxSize().padding(8.dp), 320, stringResource(R.string.sticker_n, i + 1))
                        if (picks.on) Tick(on, Modifier.align(Alignment.TopStart).padding(6.dp))
                        if (x.sound != null) SoundMark(Modifier.align(Alignment.BottomEnd).padding(6.dp))
                    }
                }
            } }
            if (choosing && picked.isNotEmpty()) FloatingActions(
                listOf(
                    Act(Ic.MOVE, stringResource(R.string.move_go)) { over = Over.MOVE_PICKED },
                    Act(Ic.TRASH, stringResource(R.string.delete), ink = NightRed) { over = Over.DELETE_PICKED },
                ),
                Modifier.onSizeChanged { low = it.height },
            )
        }
        if (!choosing) Column(Modifier.fillMaxWidth().padding(16.dp, 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val few = p.stickers.size < Store.FEWEST
            if (few) Text(stringResource(R.string.whatsapp_few), Modifier.padding(bottom = 8.dp), Ink2, 13.sp, textAlign = TextAlign.Center)
            val has = holder
            if (has != null) {
                BigButton(stringResource(R.string.whatsapp_open), Modifier.fillMaxWidth(), Ic.CHAT) {
                    val go = c.packageManager.getLaunchIntentForPackage(has)
                    if (go == null) over = Over.NO_WHATSAPP
                    else try {
                        c.startActivity(go)
                    } catch (e: ActivityNotFoundException) {
                        over = Over.NO_WHATSAPP
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            BigButton(
                stringResource(R.string.to_whatsapp), Modifier.fillMaxWidth(), if (has == null) Ic.CHAT else Ic.PLUS, !few,
                if (has == null) Primary else SoftBlue, if (has == null) Color.White else PrimaryDark,
            ) { send() }
        }
    }

    val shut = { over = null }
    when (over) {
        Over.ADD -> AddSheet(s, p, shut)
        Over.SHARE -> ShareSheet(shut) { full ->
            shut()
            s.sharePack(c, p, full)
        }
        Over.DETAILS -> DetailsDialog(p, {
            onward = false
            shut()
        }) {
            shut()
            if (onward && Store[id]?.author?.isNotBlank() == true) send()
            onward = false
        }
        Over.MOVE_PICKED -> PackPicker(s, picked.toSet(), p.moving, shut) {
            shut()
            picks.stop()
        }
        Over.DELETE_PICKED -> Ask(
            pluralStringResource(R.plurals.delete_stickers, picked.size, picked.size), pluralStringResource(R.plurals.delete_stickers_text, picked.size), shut,
        ) {
            shut()
            s.deleteStickers(id, picked.toSet())
            picks.stop()
        }
        Over.DELETE -> Ask(stringResource(R.string.delete_pack), stringResource(R.string.delete_pack_text), shut) {
            shut()
            s.back()
            Store.removePack(id)
        }
        Over.NO_WHATSAPP -> AlertDialog(
            shut, { TextButton({ over = Over.SHARE }) { Text(stringResource(R.string.share_pack)) } },
            dismissButton = { TextButton(shut) { Text(stringResource(R.string.close)) } }, text = { Text(stringResource(R.string.whatsapp_none), fontSize = 16.sp) },
        )
        null -> {}
    }
    p.stickers.find { it.id == open }?.let { StickerSheet(s, p, it, ::send) { open = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(shut: () -> Unit, go: (full: Boolean) -> Unit) = ModalBottomSheet(shut, containerColor = Color.White) {
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.share_pack), Modifier.title(), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Choice(Ic.STICKER, stringResource(R.string.share_nbs), stringResource(R.string.share_nbs_sub)) { go(true) }
        Choice(Ic.ZIP, stringResource(R.string.share_other), stringResource(R.string.share_other_sub)) { go(false) }
    }
}

@Composable
private fun DetailsDialog(p: Pack, shut: () -> Unit, done: () -> Unit) {
    val c = LocalContext.current
    var name by remember { mutableStateOf(p.name) }
    var author by remember { mutableStateOf(p.author.ifBlank { Store.author }) }
    AlertDialog(
        shut,
        {
            TextButton({
                if (Store.author.isBlank()) Store.author = author.trim()
                val called = c.nameOr(name)
                Store.change(p.id) { it.copy(name = called, author = author.trim()) }
                done()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(shut) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.pack_details)) },
        text = {
            Column {
                Field(name, stringResource(R.string.pack_name), help = stringResource(R.string.pack_name_help)) { name = it.take(Store.NAME_MAX) }
                Spacer(Modifier.height(12.dp))
                Field(author, stringResource(R.string.pack_creator), help = stringResource(R.string.creator_sub)) { author = it.take(Store.NAME_MAX) }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSheet(s: AppState, p: Pack, shut: () -> Unit) {
    var one by remember { mutableStateOf(false) }
    var cut by remember { mutableStateOf(true) }
    val many = rememberLauncherForActivityResult(PickMultipleVisualMedia(Store.MOST)) {
        shut()
        if (it.isNotEmpty()) s.addMany(p.id, it, cut)
    }
    if (one) {
        MakeSheet(s, p.id, shut)
        return
    }
    ModalBottomSheet(shut, containerColor = Color.White) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            Choice(Ic.PENCIL, stringResource(R.string.add_new), stringResource(R.string.add_new_sub)) { one = true }
            Choice(Ic.IMAGES, stringResource(if (p.moving) R.string.add_many_moving else R.string.add_many), stringResource(R.string.add_many_sub, p.room)) {
                many.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            }
            SwitchRow(stringResource(R.string.add_cut), cut) { cut = it }
        }
    }
}

/** Played by ImageDecoder, which needs Android 9. */
@Composable
private fun Playing(id: String, modifier: Modifier) {
    if (Build.VERSION.SDK_INT < 28) return StickerPic(id, modifier, 512)
    val pic by produceState<Drawable?>(null, id) {
        value = withContext(Dispatchers.IO) { attempt { ImageDecoder.decodeDrawable(ImageDecoder.createSource(Store.file(id))) } }
    }
    AndroidView({ ImageView(it) }, modifier) {
        it.setImageDrawable(pic)
        (pic as? AnimatedImageDrawable)?.start()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StickerSheet(s: AppState, p: Pack, x: Sticker, send: () -> Unit, shut: () -> Unit) {
    val c = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var silent by remember { mutableStateOf(false) }
    val at = p.stickers.indexOf(x)
    DisposableEffect(x.id) { onDispose { Player.stop() } }
    fun shift(by: Int) = Store.change(p.id) { q ->
        q.copy(stickers = q.stickers.toMutableList().apply { add((at + by).coerceIn(0, size - 1), removeAt(at)) })
    }
    ModalBottomSheet(shut, sheetState = rememberModalBottomSheetState(true), containerColor = Color.White) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(260.dp).background(PaleBlue, RoundedCornerShape(20.dp)).padding(14.dp)) {
                val name = stringResource(R.string.sticker_n, at + 1)
                if (p.moving) Playing(x.id, Modifier.fillMaxSize().semantics { contentDescription = name }) else StickerPic(x.id, Modifier.fillMaxSize(), 512, name)
                if (x.sound != null) IconButton(
                    Ic.SPEAKER, stringResource(R.string.sound_play), Modifier.align(Alignment.BottomEnd).background(Primary, CircleShape), color = Color.White,
                ) { s.play(x) }
            }
            Spacer(Modifier.height(16.dp))
            BigButton(stringResource(R.string.share), Modifier.fillMaxWidth(), Ic.SHARE) { if (x.sound != null) silent = true else s.share(c, x, p.moving) }
            if (s.canUseGallery) {
                Spacer(Modifier.height(4.dp))
                BigButton(
                    stringResource(R.string.to_gallery), Modifier.fillMaxWidth(), Ic.DOWNLOAD, fill = Color.White, ink = InkColor, border = BorderStroke(1.dp, LineColor),
                ) {
                    s.toGallery(x, p.moving)
                    shut()
                }
            }
            Spacer(Modifier.height(4.dp))
            BigButton(
                stringResource(if (x.sound == null) R.string.sound_add else R.string.sound_change), Modifier.fillMaxWidth(), Ic.SPEAKER,
                fill = Color.White, ink = InkColor, border = BorderStroke(1.dp, LineColor),
            ) {
                shut()
                s.editSound(p.id, x)
            }
            Spacer(Modifier.height(8.dp))
            val cover = p.coverId == x.id
            val rows = listOf(
                listOf(
                    Small(Ic.PENCIL, R.string.edit_copy, p.room > 0) { shut(); s.editCopy(p.id, x) },
                    Small(Ic.STAR, if (cover) R.string.is_cover else R.string.set_cover, !cover) { Store.change(p.id) { it.copy(cover = x.id) } },
                    Small(Ic.MOVE, R.string.move, true) { moving = true },
                ),
                listOf(
                    Small(Ic.UP, R.string.earlier, at > 0) { shift(-1) },
                    Small(Ic.DOWN, R.string.later, at < p.stickers.lastIndex) { shift(1) },
                    Small(Ic.TRASH, R.string.delete, true) { asking = true },
                ),
            )
            for (r in rows) Row(Modifier.fillMaxWidth()) {
                for (b in r) {
                    val name = stringResource(b.text)
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(b.on, role = Role.Button, onClick = b.go).padding(4.dp, 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val ink = if (!b.on) Ink2.copy(alpha = 0.45f) else if (b.icon == Ic.TRASH) RedInk else InkColor
                        Icon(b.icon, 24.dp, ink)
                        Text(name, color = ink, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, maxLines = 3)
                    }
                }
            }
        }
    }
    if (asking) Ask(stringResource(R.string.delete_sticker), stringResource(R.string.delete_sticker_text), { asking = false }) {
        shut()
        Store.removeSticker(p.id, x.id)
    }
    if (silent) AlertDialog(
        { silent = false },
        {
            TextButton({
                shut()
                send()
            }, enabled = p.stickers.size >= Store.FEWEST) { Text(stringResource(R.string.to_whatsapp)) }
        },
        dismissButton = {
            TextButton({
                silent = false
                s.share(c, x, p.moving)
            }) { Text(stringResource(R.string.share_silent)) }
        },
        text = { Text(stringResource(R.string.share_silent_text), fontSize = 16.sp) },
    )
    if (moving) PackPicker(s, setOf(x.id), p.moving, { moving = false }, shut)
}

private class Small(val icon: ImageVector, val text: Int, val on: Boolean, val go: () -> Unit)
