package br.com.butialabs.nobullsticker

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.Image
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun StickerPic(id: String, modifier: Modifier, side: Int = 192, name: String? = null) {
    val pic by produceState<ImageBitmap?>(null, id, side) {
        value = withContext(Dispatchers.IO) { Store.picture(id, side)?.asImageBitmap() }
    }
    // Named before the picture loads, for screen readers.
    Box(modifier.named(name)) { pic?.let { Image(it, null, Modifier.fillMaxSize()) } }
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.title(), fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = InkColor)

@Composable
private fun Part(text: String) = Text(text, Modifier.title(), fontWeight = FontWeight.Bold, fontSize = 16.sp)

@Composable
fun HomeScreen(s: AppState, lock: AppLock) {
    BackHandler(s.tab != 0) { s.tab = 0 }
    var making by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = Color.White,
        bottomBar = {
            NavigationBar(containerColor = PaleBlue) {
                for ((i, t) in listOf(Ic.STICKER to R.string.tab_packs, Ic.DOWNLOAD to R.string.import_title, Ic.GEAR to R.string.tab_settings).withIndex()) {
                    NavigationBarItem(
                        s.tab == i, {
                            s.packPicks.stop()
                            s.tab = i
                        },
                        { Icon(t.first) },
                        label = { Text(stringResource(t.second), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), Alignment.TopCenter) {
            when (s.tab) {
                0 -> Packs(s, { making = true }, { naming = true })
                1 -> ImportTab(s)
                else -> SettingsTab(s, lock)
            }
        }
    }
    if (making) MakeSheet(s, null) { making = false }
    val c = LocalContext.current
    if (naming) NewPackDialog({ naming = false }) { n, moving ->
        naming = false
        s.screens += Screen.OnePack(Store.newPack(c.nameOr(n), moving).id)
    }
}

@Composable
private fun Packs(s: AppState, make: () -> Unit, name: () -> Unit) {
    val picks = s.packPicks
    val picked = picks.among(s.packs.map { it.id })
    val choosing = picks.on && s.packs.isNotEmpty()
    val many = s.packs.sumOf { it.stickers.size } > 1
    BackHandler(picks.on) { picks.stop() }
    var merging by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().widthIn(max = 720.dp)) {
        if (choosing) {
            PickBar(
                if (picked.isEmpty()) stringResource(R.string.pick_packs) else pluralStringResource(R.plurals.packs_picked, picked.size, picked.size),
                picked.size == s.packs.size, { yes -> picks.set(s.packs.map { it.id }, yes) }, picks::stop, Modifier.padding(horizontal = 4.dp),
            )
        } else if (s.packs.isNotEmpty()) {
            ListHead(Modifier.heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp), many, { s.findRepeats() }, { picks.start() }, false) { Heading(stringResource(R.string.tab_packs)) }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.BottomCenter) {
            if (s.packs.isEmpty()) Nothing(Modifier.align(Alignment.Center))
            var low by remember { mutableIntStateOf(0) }
            val under = if (choosing && picked.isNotEmpty()) with(LocalDensity.current) { low.toDp() } else 12.dp
            val list = rememberLazyListState()
            // Scroll up, or a new pack on top would stay hidden.
            val ids = s.packs.map { it.id }
            var seen by rememberSaveable { mutableStateOf(ids) }
            LaunchedEffect(ids) {
                if (ids.isNotEmpty() && ids[0] !in seen) list.scrollToItem(0)
                seen = ids
            }
            val sort = rememberReorder(list, ids, Store::order)
            val shown = sort.order?.let { s.packs.inOrder(it) } ?: s.packs
            if (s.packs.isNotEmpty()) ScrollBar(rememberRoll(list), Modifier.fillMaxSize()) { LazyColumn(
                Modifier.fillMaxSize(), list, contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, under), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(shown, key = { _, p -> p.id }) { i, p ->
                    val off = sort.id == p.id
                    Box(if (off) Modifier.zIndex(1f).graphicsLayer { translationY = sort.away(p.id) } else Modifier.animateItem()) {
                        PackCard(p, picks, p.id in picked, if (shown.size > 1) sort else null, i == 0, i == shown.lastIndex) { s.screens += Screen.OnePack(p.id) }
                    }
                }
            } }
            if (choosing && picked.isNotEmpty()) {
                val chosen = s.packs.filter { it.id in picked }
                val mixed = chosen.any { it.moving != chosen[0].moving }
                FloatingActions(
                    listOfNotNull(
                        Act(Ic.MERGE, stringResource(R.string.merge_go), !mixed) { merging = true }.takeIf { chosen.size > 1 },
                        Act(Ic.TRASH, stringResource(R.string.delete), ink = NightRed) { deleting = true },
                    ),
                    Modifier.onSizeChanged { low = it.height }, if (mixed) stringResource(R.string.merge_kinds) else null,
                )
            }
        }
        if (!choosing) SideBySide(Modifier.padding(16.dp, 8.dp)) {
            BigButton(stringResource(R.string.new_pack), fill = SoftBlue, ink = PrimaryDark, pad = 12.dp, go = name)
            BigButton(stringResource(R.string.make), icon = Ic.PLUS, pad = 12.dp, go = make)
        }
    }
    if (merging) MergeSheet(s, s.packs.filter { it.id in picked }, { merging = false }) { picks.stop() }
    if (deleting) Ask(
        pluralStringResource(R.plurals.delete_packs, picked.size, picked.size), pluralStringResource(R.plurals.delete_packs_text, picked.size), { deleting = false },
    ) {
        deleting = false
        s.deletePacks(picked.toSet())
        picks.stop()
    }
}

@Composable
private fun PackCard(p: Pack, picks: Picks, on: Boolean, sort: Reorder?, first: Boolean, last: Boolean, open: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val count = pluralStringResource(R.plurals.n_stickers, p.stickers.size, p.stickers.size)
    val lift by animateDpAsState(if (sort?.held == true && sort.id == p.id) 10.dp else 0.dp)
    Column(
        Modifier.fillMaxWidth().shadow(lift, shape).clip(shape).background(if (on) SoftBlue else PaleBlue).border(2.dp, if (on) Primary else Color.Transparent, shape)
            .then(if (sort == null || picks.on) Modifier else Modifier.shiftable(sort, p.id, first, last)).pickable(picks, p.id, on, open).padding(16.dp, if (sort == null || picks.on) 16.dp else 4.dp, 16.dp, 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (sort != null && !picks.on) Grip(sort, p.id, stringResource(R.string.order_of, p.name), first, last, Modifier.layout { m, space ->
                // The icon lines up with the pictures below; the rest is touch area.
                val g = m.measure(space)
                layout(g.width - 22.dp.roundToPx(), g.height) { g.placeRelative(-14.dp.roundToPx(), 0) }
            })
            if (picks.on) Tick(on, Modifier.padding(end = 10.dp))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, Modifier.weight(1f, false), fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p.moving) Badge()
            }
            if (!bigText) Text(count, Modifier.padding(start = 8.dp), Ink2, 13.sp)
            if (!picks.on) Icon(Ic.RIGHT, 18.dp, Ink2, Modifier.padding(start = 4.dp))
        }
        if (bigText) Text(count, color = Ink2, fontSize = 13.sp, lineHeight = 17.sp)
        Spacer(Modifier.height(if (sort == null || picks.on) 10.dp else 4.dp))
        if (p.stickers.isEmpty()) Text(stringResource(R.string.empty_pack), color = Ink2, fontSize = 14.sp)
        else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            for (i in 0 until 5) {
                val m = Modifier.weight(1f)
                p.stickers.getOrNull(i)?.let { StickerPic(it.id, m.height(60.dp)) } ?: Spacer(m)
            }
        }
    }
}

@Composable
private fun Nothing(modifier: Modifier) = Column(
    modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    val pics by produceState(emptyList<ImageBitmap>()) { value = withContext(Dispatchers.Default) { samples() } }
    Box(Modifier.size(280.dp, 210.dp), Alignment.Center) {
        val places = listOf(floatArrayOf(-82f, 26f, 130f, -14f), floatArrayOf(84f, -30f, 136f, 10f), floatArrayOf(0f, 8f, 164f, -4f))
        for ((pic, at) in pics.zip(places)) Image(pic, null, Modifier.offset(at[0].dp, at[1].dp).size(at[2].dp).rotate(at[3]))
    }
    Text(
        stringResource(R.string.empty_title), Modifier.padding(top = 20.dp).title(), fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
    )
}

private fun samples(): List<ImageBitmap> {
    fun deco(i: Int) = Layer.decoration(Emoji.draw(Emoji.decorations[i].svg, 512))
    val face = Emoji.longestMatch("😎", 0)?.first ?: 0
    return listOf(deco(6), deco(9), Layer.decoration(Emoji.picture(face, 512)))
        .map { Render.compose(Doc(listOf(it.sized(1.8f)), Edge()), 384).asImageBitmap() }
}

@Composable
fun Badge() = Text(
    stringResource(R.string.moving), Modifier.padding(start = 8.dp).background(Primary, RoundedCornerShape(7.dp)).padding(7.dp, 2.dp),
    Color.White, 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
)

@Composable
fun Choice(icon: ImageVector, title: String, sub: String, on: Boolean = true, working: Boolean = false, go: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().alpha(if (on || working) 1f else 0.4f).clip(RoundedCornerShape(16.dp)).background(PaleBlue).clickable(on, role = Role.Button, onClick = go).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).background(SoftBlue, RoundedCornerShape(12.dp)), Alignment.Center) {
            if (working) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp) else Icon(icon, 24.dp, PrimaryDark)
        }
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(sub, color = Ink2, fontSize = 13.sp, lineHeight = 17.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MakeSheet(s: AppState, pack: String?, shut: () -> Unit) {
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        shut()
        if (uri != null) s.edit(pack) { it.open(uri) }
    }
    ModalBottomSheet(shut, sheetState = rememberModalBottomSheetState(true), containerColor = Color.White) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.make), Modifier.title(), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Choice(Ic.IMAGE, stringResource(R.string.start_photo), stringResource(R.string.start_photo_sub)) { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
            Choice(Ic.FILM, stringResource(R.string.start_moving), stringResource(R.string.start_moving_sub)) { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) }
            Choice(Ic.TEXT, stringResource(R.string.start_words), stringResource(R.string.start_words_sub)) {
                shut()
                s.edit(pack) { it.show(Panel.TEXT) }
            }
            Choice(Ic.STAR, stringResource(R.string.start_blank), stringResource(R.string.start_blank_sub)) {
                shut()
                s.edit(pack)
            }
        }
    }
}

@Composable
private fun NewPackDialog(shut: () -> Unit, make: (String, Boolean) -> Unit) {
    var name by remember { mutableStateOf("") }
    var moving by remember { mutableStateOf(false) }
    AlertDialog(
        shut, { TextButton({ make(name, moving) }) { Text(stringResource(R.string.create)) } },
        dismissButton = { TextButton(shut) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.new_pack)) },
        text = {
            Column {
                Field(name, stringResource(R.string.pack_name), help = stringResource(R.string.pack_name_help)) { name = it.take(Store.NAME_MAX) }
                Spacer(Modifier.height(8.dp))
                for ((m, t) in listOf(false to R.string.kind_still, true to R.string.kind_moving)) {
                    Row(
                        Modifier.fillMaxWidth().selectable(moving == m, role = Role.RadioButton) { moving = m }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(moving == m, null, Modifier.padding(end = 12.dp))
                        Text(stringResource(t), fontSize = 15.sp)
                    }
                }
            }
        },
    )
}

@Composable
private fun BackupPart(s: AppState) {
    val save = rememberLauncherForActivityResult(remember { Backup.Save { s.backupPlace } }) { it?.let(s::backup) }
    val open = rememberLauncherForActivityResult(remember { Backup.Open { s.backupPlace } }) { it?.let(s::restore) }
    Part(stringResource(R.string.backup))
    Text(stringResource(R.string.backup_sub), Modifier.padding(top = 2.dp), Ink2, 14.sp, lineHeight = 19.sp)
    val last = if (s.lastBackup == 0L) stringResource(R.string.backup_never)
    else stringResource(R.string.backup_last, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.lastBackup)))
    Text(last, Modifier.padding(top = 4.dp, bottom = 10.dp), InkColor, 14.sp, fontWeight = FontWeight.SemiBold)
    BigButton(stringResource(R.string.backup_go), Modifier.fillMaxWidth(), Ic.KEEP, s.packs.isNotEmpty()) {
        save.launch("No-Bull-Sticker-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date()) + ".zip")
    }
    Spacer(Modifier.height(4.dp))
    BigButton(stringResource(R.string.restore), Modifier.fillMaxWidth(), Ic.RESTORE, fill = SoftBlue, ink = PrimaryDark) { open.launch(arrayOf("*/*")) }
}

/** A new language also goes in locales_config.xml, localeFilters (build.gradle.kts) and its own strings.xml. */
private val LANGUAGES = listOf("en" to "English", "pt-BR" to "Português (Brasil)")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguagePart() {
    val now = AppCompatDelegate.getApplicationLocales()[0]
    val picked = LANGUAGES.find { it.first == now?.toLanguageTag() } ?: LANGUAGES.find { Locale.forLanguageTag(it.first).language == now?.language }
    val all = listOf("" to stringResource(R.string.language_phone)) + LANGUAGES
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(
            picked?.second ?: all[0].second, {}, Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable), readOnly = true, singleLine = true,
            label = { Text(stringResource(R.string.language)) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) }, shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = PaleBlue, unfocusedContainerColor = PaleBlue, focusedBorderColor = Primary, unfocusedBorderColor = LineColor, unfocusedLabelColor = Ink2,
            ),
        )
        ExposedDropdownMenu(open, { open = false }, containerColor = Color.White) {
            for ((tag, name) in all) {
                val on = tag == picked?.first.orEmpty()
                DropdownMenuItem(
                    { Text(name, fontSize = 16.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal) },
                    {
                        open = false
                        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
                    },
                    Modifier.semantics { selected = on }, trailingIcon = if (on) { { Icon(Ic.CHECK, 20.dp, Primary) } } else null,
                )
            }
        }
    }
}

@Composable
private fun LockPart(lock: AppLock) {
    // Check again after a visit to the phone's settings.
    var possible by remember { mutableStateOf(lock.possible) }
    LifecycleResumeEffect(lock) {
        possible = lock.possible
        onPauseOrDispose {}
    }
    val can = possible || lock.on
    Row(
        Modifier.fillMaxWidth().toggleable(lock.on, can, Role.Switch) { if (it) lock.turnOn() else lock.turnOff() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.lock_title), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(stringResource(if (can) R.string.lock_sub else R.string.lock_none), Modifier.padding(top = 2.dp), Ink2, 14.sp, lineHeight = 19.sp)
        }
        AppSwitch(lock.on, can)
    }
}

private const val PRIVACY = "https://github.com/butialabs/no-bull-sticker/blob/main/PRIVACY.md"

@Composable
private fun SettingsTab(s: AppState, lock: AppLock) {
    val c = LocalContext.current
    val web = LocalUriHandler.current
    var name by remember { mutableStateOf(Store.author) }
    var licence by remember { mutableStateOf<String?>(null) }
    val credits = remember { c.assets.open("credits.md").bufferedReader().readText().substringAfter("\n").replace("**", "").trim() }
    Column(Modifier.fillMaxSize().widthIn(max = 720.dp).imePadding().verticalScroll(rememberScrollState()).padding(16.dp, 12.dp)) {
        Heading(stringResource(R.string.tab_settings))
        Spacer(Modifier.height(20.dp))
        Field(name, stringResource(R.string.your_name), help = stringResource(R.string.your_name_sub)) {
            name = it.take(Store.NAME_MAX)
            Store.author = name
        }
        Spacer(Modifier.height(24.dp))
        LanguagePart()
        Spacer(Modifier.height(24.dp))
        LockPart(lock)
        Spacer(Modifier.height(24.dp))
        BackupPart(s)
        Spacer(Modifier.height(24.dp))
        Part(stringResource(R.string.promise_title))
        Text(stringResource(R.string.promise), Modifier.padding(top = 2.dp), Ink2, 14.sp, lineHeight = 19.sp)
        TextButton({
            runCatching { web.openUri(PRIVACY) }.onFailure { s.say(R.string.err_any) }
        }) { Text(stringResource(R.string.privacy_policy)) }
        Spacer(Modifier.height(16.dp))
        Part(stringResource(R.string.credits))
        Text(credits, Modifier.padding(top = 2.dp), Ink2, 13.sp, lineHeight = 18.sp)
        TextButton({
            licence = c.assets.list("licenses").orEmpty().joinToString("\n\n\n") { f -> c.assets.open("licenses/$f").bufferedReader().readText() }
        }) { Text(stringResource(R.string.licenses)) }
    }
    licence?.let { t ->
        AlertDialog(
            { licence = null }, { TextButton({ licence = null }) { Text(stringResource(R.string.close)) } },
            text = { LazyColumn { items(t.split("\n\n")) { Text(it + "\n", fontSize = 12.sp, lineHeight = 16.sp) } } },
        )
    }
}
