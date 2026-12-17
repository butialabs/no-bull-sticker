package br.com.butialabs.nobullsticker

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val BACKDROPS = listOf(
    listOf(0xff52fc, 0x567aff), listOf(0xff8b55, 0xff2476), listOf(0x92ff9a, 0x28caea), listOf(0xffffff), listOf(0x000000),
    listOf(0xff5252), listOf(0xffe100), listOf(0x1de494), listOf(0x00ccff), listOf(0xff5ad4), listOf(0x8743ff),
).map { l -> l.map { it or (0xff shl 24) } }

@Composable
fun EditorScreen(e: Editor) {
    e.adjust?.let {
        AdjustScreen(it)
        return
    }
    e.trim?.let {
        TrimScreen(it)
        return
    }
    e.shaping?.let {
        ShapeScreen(it)
        return
    }
    fun leave() {
        if (e.dirty) e.leaving = true else e.app.back()
    }
    BackHandler {
        when {
            e.typing != null -> e.endText()
            e.panel != null -> e.show(null)
            else -> leave()
        }
    }
    val photo = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(e::open) }
    val behind = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(e::openBackground) }
    val pickPhoto = { e.endText(); photo.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    val pickMoving = { e.endText(); photo.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) }
    val pickBehind = { behind.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }

    Column(Modifier.fillMaxSize().background(Night).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ic.X, stringResource(R.string.close), color = Color.White) { leave() }
            IconButton(Ic.UNDO, stringResource(R.string.undo), on = e.undo.isNotEmpty() || e.typing != null, color = Color.White) { e.step(false) }
            IconButton(Ic.REDO, stringResource(R.string.redo), on = e.redo.isNotEmpty(), color = Color.White) { e.step(true) }
            Spacer(Modifier.weight(1f))
            if (e.sound != null) Icon(Ic.SPEAKER, 18.dp, Pale, Modifier.padding(end = 8.dp))
            if (e.doc.moving) {
                Icon(Ic.FILM, 18.dp, Pale)
                Text(stringResource(R.string.seconds, e.doc.duration / 1000f), Modifier.padding(horizontal = 8.dp), Pale, 13.sp)
            }
            BigButton(stringResource(R.string.save), Modifier.padding(end = 8.dp), on = e.doc.layers.isNotEmpty()) {
                e.endText()
                e.saving = true
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth > maxHeight * 1.15f && e.typing == null
            val tall = maxHeight
            val layer = if (e.panel == null) e.doc[e.sel] else null
            val sliders = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        CanvasView(e, Modifier.weight(1f).fillMaxWidth().padding(8.dp))
                        layer?.let { LayerSliders(e, it, sliders) }
                    }
                    Column(Modifier.width(360.dp).fillMaxHeight().background(Night2)) {
                        Column(Modifier.weight(1f)) { Panels(e, pickBehind) }
                        Tools(e, pickPhoto, pickMoving)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    CanvasView(e, Modifier.weight(1f).fillMaxWidth().padding(8.dp))
                    layer?.let { LayerSliders(e, it, sliders) }
                    val part = when (e.panel) {
                        null -> if (layer != null) 204.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.2f) else 0.dp
                        Panel.TEXT -> min(268f, tall.value * 0.56f).dp
                        else -> min(300f, tall.value * 0.45f).dp
                    }
                    if (part > 0.dp) Column(Modifier.fillMaxWidth().height(part).background(Night2, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))) { Panels(e, pickBehind) }
                    if (e.typing == null) Tools(e, pickPhoto, pickMoving)
                }
            }
        }
    }
    if (e.leaving) {
        AlertDialog(
            { e.leaving = false }, { TextButton({ e.leaving = false; e.app.back() }) { Text(stringResource(R.string.discard), color = RedInk) } },
            dismissButton = { TextButton({ e.leaving = false }) { Text(stringResource(R.string.keep_editing)) } },
            title = { Text(stringResource(R.string.discard_title)) }, text = { Text(stringResource(R.string.discard_text)) },
        )
    }
    if (e.saving) SaveSheet(e)
}

@Composable
private fun Tools(e: Editor, photo: () -> Unit, moving: () -> Unit) {
    ToolBar(8, Modifier.background(if (e.panel != null || e.sel != null) Night2 else Night).padding(vertical = 4.dp)) { m ->
        Tool(Ic.IMAGE, stringResource(R.string.tool_photo), m, go = photo)
        Tool(Ic.TEXT, stringResource(R.string.tool_text), m, e.panel == Panel.TEXT) { e.show(Panel.TEXT) }
        Tool(Ic.SMILEY, stringResource(R.string.tool_emoji), m, e.panel == Panel.EMOJI) { e.show(Panel.EMOJI) }
        Tool(Ic.STAR, stringResource(R.string.tool_stickers), m, e.panel == Panel.STICKERS) { e.show(Panel.STICKERS) }
        Tool(Ic.BORDER, stringResource(R.string.border), m, e.panel == Panel.BORDER) { e.show(Panel.BORDER) }
        Tool(Ic.VIDEO, stringResource(R.string.tool_moving), m, go = moving)
        Tool(Ic.SPEAKER, stringResource(R.string.tool_sound), m) { e.pickSound() }
        Tool(Ic.BUCKET, stringResource(R.string.tool_back), m, e.panel == Panel.BACK) { e.show(Panel.BACK) }
    }
}

@Composable
private fun ColumnScope.Panels(e: Editor, behind: () -> Unit) {
    when (e.panel) {
        Panel.TEXT -> TextPanel(e)
        Panel.EMOJI -> EmojiPanel(e)
        Panel.STICKERS -> DecoPanel(e)
        Panel.BORDER -> BorderPanel(e)
        Panel.BACK -> BackPanel(e, behind)
        null -> e.doc[e.sel]?.let { LayerPanel(e, it) }
    }
}

@Composable
private fun Chip(on: Boolean, name: String, modifier: Modifier = Modifier, go: () -> Unit, body: @Composable () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(if (on) Color.White else Night3)
            .clickable(role = Role.RadioButton, onClick = go).semantics { contentDescription = name; selected = on }.padding(horizontal = 14.dp),
        Alignment.Center,
    ) { body() }
}

@Composable
private fun Swatch(colors: List<Int>, on: Boolean, name: String, modifier: Modifier, corner: Boolean = false, go: () -> Unit) {
    val c = colors.map(::Color)
    val brush = when {
        c.size < 2 -> Brush.linearGradient(listOf(c[0], c[0]))
        corner -> Brush.linearGradient(c)
        else -> Brush.horizontalGradient(c)
    }
    val shape = if (corner) RoundedCornerShape(10.dp) else CircleShape
    Box(
        modifier.border(2.dp, if (on) Color.White else Color.Transparent, shape).padding(4.dp).clip(shape).background(brush)
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)), shape)
            .clickable(role = Role.RadioButton, onClick = go).semantics { contentDescription = name; selected = on },
    )
}

@Composable
private fun TextPanel(e: Editor) {
    val t = e.typing ?: return
    val focus = remember { FocusRequester() }
    val keys = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keys?.show()
    }
    val s = t.spec
    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(s.text, stringResource(R.string.type_here), Modifier.weight(1f).focusRequester(focus), single = false, dark = true) { e.type(s.copy(text = it.take(300))) }
            IconButton(Ic.CHECK, stringResource(R.string.done), Modifier.padding(start = 8.dp).background(Primary, CircleShape), color = Color.White) { e.endText() }
        }
        Spacer(Modifier.height(10.dp))
        val row = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)
        Row(row, Arrangement.spacedBy(6.dp)) {
            FACES.forEachIndexed { i, f ->
                val on = s.face == i
                val font = remember(i) { FontFamily(Font(f.font)) }
                Chip(on, stringResource(f.name), go = { e.type(s.copy(face = i)) }) {
                    Text(stringResource(f.name), color = if (on) Night else Color.White, fontFamily = font, fontSize = if (f.font == R.font.pressstart2p_regular) 11.sp else 18.sp, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val inks = stringArrayResource(R.array.inks)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(2.dp)) {
            INKS.forEachIndexed { i, k -> Swatch(k.fill, s.ink == i, inks[i], Modifier.size(48.dp)) { e.type(s.copy(ink = i)) } }
        }
        Spacer(Modifier.height(8.dp))
        val effects = stringArrayResource(R.array.effects)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
            Effect.entries.forEachIndexed { i, f ->
                val on = s.effect == f
                val pic = remember(i) { TextArt.render(TextSpec("A", 7.coerceAtMost(0), 0, f), 3f).first.asImageBitmap() }
                Box(
                    Modifier.size(48.dp).picked(on, RoundedCornerShape(10.dp), Color(0xFF6A6A6A))
                        .clickable(role = Role.RadioButton) { e.type(s.copy(effect = f)) }.semantics { contentDescription = effects[i]; selected = on },
                    Alignment.Center,
                ) { Image(pic, null, Modifier.padding(3.dp)) }
            }
            Spacer(Modifier.width(8.dp))
            for ((side, ic, name) in listOf(
                Triple(Side.LEFT, Ic.LEFT_ALIGN, R.string.pos_left), Triple(Side.CENTER, Ic.CENTER_ALIGN, R.string.pos_center), Triple(Side.RIGHT, Ic.RIGHT_ALIGN, R.string.pos_right),
            )) {
                val on = s.side == side
                val label = stringResource(name)
                Box(
                    Modifier.size(48.dp).picked(on, RoundedCornerShape(10.dp), Night3)
                        .clickable(role = Role.RadioButton) { e.type(s.copy(side = side)) }.semantics { contentDescription = label; selected = on },
                    Alignment.Center,
                ) { Icon(ic, 22.dp, Color.White) }
            }
        }
    }
}

@Composable
private fun Thumb(key: Any, modifier: Modifier, draw: () -> Bitmap) {
    val pic by produceState<ImageBitmap?>(Thumbs[key], key) {
        if (value == null) value = withContext(Dispatchers.Default) { draw().asImageBitmap().also { Thumbs[key] = it } }
    }
    Box(modifier) { pic?.let { Image(it, null, Modifier.fillMaxSize()) } }
}

private object Thumbs {
    private val m = object : LinkedHashMap<Any, ImageBitmap>(200, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Any, ImageBitmap>?) = size > 400
    }

    @Synchronized operator fun get(k: Any) = m[k]
    @Synchronized operator fun set(k: Any, v: ImageBitmap) { m[k] = v }
}

@Composable
private fun EmojiPanel(e: Editor) {
    val all by produceState(emptyList<Emoji.One>()) { value = withContext(Dispatchers.Default) { Emoji.all } }
    var group by rememberSaveable { mutableStateOf(0) }
    var find by rememberSaveable { mutableStateOf("") }
    // Emoji names are in English only, so search is too.
    val english = LocalConfiguration.current.locales[0].language == "en"
    val q = find.trim().lowercase()
    val list = remember(all, group, q) {
        all.indices.filter { if (q.isEmpty()) all[it].group == Emoji.GROUPS[group] else all[it].name.replace('-', ' ').lowercase().contains(q) }
    }
    if (english) Field(find, stringResource(R.string.search_emoji), Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp), dark = true) { find = it }
    if (q.isEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp, 8.dp), Arrangement.spacedBy(6.dp)) {
            stringArrayResource(R.array.emoji_groups).forEachIndexed { i, n ->
                Chip(group == i, n, go = { group = i }) { Text(n, color = if (group == i) Night else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    } else if (list.isEmpty()) {
        Text(stringResource(R.string.no_emoji), Modifier.fillMaxWidth().padding(20.dp), Pale, textAlign = TextAlign.Center)
    }
    LazyVerticalGrid(GridCells.Adaptive(54.dp), contentPadding = PaddingValues(8.dp)) {
        items(list, key = { it }) { i ->
            Thumb(
                "e$i",
                Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) {
                    e.app.work { e.add(Layer.decoration(withContext(Dispatchers.Default) { Emoji.picture(i, 512) })) }
                }.semantics { contentDescription = all[i].chars }.padding(7.dp),
            ) { Emoji.picture(i, 96) }
        }
    }
}

@Composable
private fun DecoPanel(e: Editor) {
    val names = stringArrayResource(R.array.decorations)
    val groups = stringArrayResource(R.array.deco_groups)
    val parts = remember { Emoji.decorations.withIndex().groupBy { it.value.group }.values.toList() }
    LazyVerticalGrid(
        GridCells.Adaptive(76.dp), contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        parts.forEachIndexed { g, list ->
            item(span = { GridItemSpan(maxLineSpan) }) { Text(groups[g], Modifier.padding(top = 4.dp).title(), Pale, 13.sp, fontWeight = FontWeight.SemiBold) }
            items(list) { (i, d) ->
                Thumb(
                    "d$i",
                    Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(Color(0xFF5A5A5A)).clickable(role = Role.Button) {
                        e.app.work { e.add(Layer.decoration(withContext(Dispatchers.Default) { Emoji.draw(d.svg, 720) })) }
                    }.semantics { contentDescription = names[i] }.padding(9.dp),
                ) { Emoji.draw(d.svg, 160) }
            }
        }
    }
}

@Composable
private fun BackPanel(e: Editor, photo: () -> Unit) {
    val now = e.doc.layers.find { it.kind == Kind.BACKGROUND }?.content
    LazyVerticalGrid(
        GridCells.Adaptive(62.dp), contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            BigButton(stringResource(R.string.use_photo), Modifier.fillMaxWidth(), Ic.IMAGE, fill = Night3, go = photo)
        }
        item {
            val name = stringResource(R.string.see_through)
            Box(
                Modifier.aspectRatio(1f).border(2.dp, if (now == null) Color.White else Color.Transparent, RoundedCornerShape(10.dp)).padding(4.dp)
                    .clip(RoundedCornerShape(10.dp)).clickable(role = Role.RadioButton) { if (now != null) e.change { it.noBackground() } }
                    .semantics { contentDescription = name; selected = now == null },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = size.width / 4
                    for (y in 0..3) for (x in 0..3) {
                        drawRect(if ((x + y) % 2 == 0) Color.White else Color(0xFFCCCCCC), Offset(x * c, y * c), Size(c, c))
                    }
                }
            }
        }
        itemsIndexed(BACKDROPS) { i, c ->
            val on = (now as? Content.Fill)?.colors == c
            Swatch(c, on, stringResource(R.string.back_colour, i + 1), Modifier.aspectRatio(1f), true) { if (!on) e.change { it.add(Layer.fill(c)) } }
        }
    }
}

val EDGES = listOf(
    0xFFFFFF, 0x000000, 0x8A8A8A, 0xFF2D2D, 0xFF8A00, 0xFFD600, 0x1DB954, 0x00CFC1, 0x4FC3FF, 0x0055FD, 0x0B1F5C, 0x8743FF, 0xFF5AD4, 0x7A4A21,
).map { it or (0xff shl 24) }

/** Groups a drag's small changes into one undo step. */
private class Slide(val e: Editor) {
    private var before: Doc? = null

    fun to(f: (Edge) -> Edge) {
        if (before == null) before = e.doc
        e.doc = e.doc.copy(border = e.doc.border?.let(f))
    }

    fun done() {
        before?.let(e::push)
        before = null
    }
}

@Composable
private fun BorderPanel(e: Editor) {
    val edge = e.doc.border
    val slide = remember(e) { Slide(e) }
    // Closing the panel mid-drag still records it.
    DisposableEffect(slide) { onDispose { slide.done() } }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 12.dp)) {
        val side = Modifier.padding(horizontal = 16.dp)
        SwitchRow(stringResource(R.string.border), edge != null, side, dark = true) { e.border(it) }
        if (edge == null) return@Column
        Column(side) {
            NightSlider(stringResource(R.string.size), edge.size, 0f..Edge.SIZE_MAX, "${edge.size.roundToInt()}", slide::done, stringResource(R.string.border_size)) { v -> slide.to { it.copy(size = v) } }
        }
        Colors(edge.color, R.string.border_color, slide) { c -> { it.copy(color = c) } }
        Text(stringResource(R.string.shadow), side.padding(top = 10.dp).title(), Color.White, 15.sp, fontWeight = FontWeight.SemiBold)
        Column(side) {
            NightSlider(stringResource(R.string.size), edge.shadow, 0f..Edge.SHADOW_MAX, "${edge.shadow.roundToInt()}", slide::done, stringResource(R.string.shadow_size)) { v -> slide.to { it.copy(shadow = v) } }
        }
        Colors(edge.shadowColor, R.string.shadow_color, slide) { c -> { it.copy(shadowColor = c) } }
    }
}

@Composable
private fun Colors(now: Int, name: Int, slide: Slide, set: (Int) -> (Edge) -> Edge) {
    val names = stringArrayResource(R.array.edge_colors)
    var mixing by rememberSaveable { mutableStateOf(now !in EDGES) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(2.dp)) {
        EDGES.forEachIndexed { i, c ->
            Swatch(listOf(c), now == c && !mixing, stringResource(name, names[i]), Modifier.size(48.dp)) {
                mixing = false
                slide.to(set(c))
                slide.done()
            }
        }
        val other = stringResource(name, stringResource(R.string.other_color))
        Box(
            Modifier.size(48.dp).border(2.dp, if (mixing) Color.White else Color.Transparent, CircleShape).padding(4.dp).clip(CircleShape)
                .background(if (mixing) SolidColor(Color(now)) else Brush.sweepGradient(RAINBOW)).clickable(role = Role.RadioButton) { mixing = true }
                .semantics { contentDescription = other; selected = mixing },
            Alignment.Center,
        ) { Icon(Ic.PALETTE, 20.dp, if (mixing && Color(now).luminance() > 0.4f) Color.Black else Color.White) }
    }
    if (mixing) Mixer(now, slide, set)
}

private val RAINBOW = List(7) { Color.hsv(it * 60f % 360, 1f, 1f) }

@Composable
private fun Mixer(now: Int, slide: Slide, set: (Int) -> (Edge) -> Edge) {
    // Kept apart from the colour, as grey and black have no hue.
    var mix by remember { mutableStateOf(FloatArray(3).also { android.graphics.Color.colorToHSV(now, it) }) }
    var mine by remember { mutableIntStateOf(now) }
    if (mine != now) {
        // The colour was changed elsewhere, such as by undo.
        mine = now
        mix = FloatArray(3).also { android.graphics.Color.colorToHSV(now, it) }
    }
    fun to(i: Int, v: Float) {
        mix = mix.copyOf().also { it[i] = v }
        mine = android.graphics.Color.HSVToColor(mix)
        slide.to(set(mine))
    }
    val (h, s, v) = mix
    Column(Modifier.padding(horizontal = 16.dp)) {
        NightSlider(stringResource(R.string.hue), h, 0f..359f, "${h.roundToInt()}°", slide::done, track = Brush.horizontalGradient(RAINBOW)) { to(0, it) }
        NightSlider(
            stringResource(R.string.saturation), s, 0f..1f, "${(s * 100).roundToInt()}%", slide::done,
            track = Brush.horizontalGradient(listOf(Color.hsv(h, 0f, v), Color.hsv(h, 1f, v))),
        ) { to(1, it) }
        NightSlider(
            stringResource(R.string.brightness), v, 0f..1f, "${(v * 100).roundToInt()}%", slide::done,
            track = Brush.horizontalGradient(listOf(Color.Black, Color.hsv(h, s, 1f))),
        ) { to(2, it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LayerPanel(e: Editor, l: Layer) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 12.dp
        val w = ((maxWidth - 16.dp - gap) / 4).coerceIn(64.dp, 88.dp)
        val m = Modifier.width(w)

        @Composable
        fun Group(name: Int, tools: @Composable () -> Unit) = Column(Modifier.width(w * 2)) {
            Text(stringResource(name), Modifier.padding(start = 4.dp).title(), Pale, 12.sp, fontWeight = FontWeight.SemiBold)
            Row { tools() }
        }

        @Composable
        fun Tool(icon: ImageVector, name: Int, go: () -> Unit) = Tool(icon, stringResource(name), m, lines = 2, go = go)

        FlowRow(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(8.dp, 8.dp),
            Arrangement.spacedBy(gap), Arrangement.spacedBy(4.dp),
        ) {
            Group(R.string.group_edit) {
                if (l.kind == Kind.TEXT) Tool(Ic.PENCIL, R.string.edit_text) { e.beginText(l.id) }
                if (l.kind == Kind.PICTURE) {
                    if (l.frames?.moving == true) Tool(Ic.WAND, R.string.no_back) { e.cutAgain(l) }
                    else Tool(Ic.SCISSORS, R.string.cut_out) { e.cutAgain(l) }
                    Tool(Ic.SHAPES, R.string.tool_shape) { e.pickShape(l) }
                }
            }
            Group(R.string.group_adjust) {
                if (l.kind != Kind.TEXT) Tool(Ic.FLIP, R.string.flip) { e.change { d -> d.change(l.id) { it.copy(flipped = !it.flipped) } } }
                Tool(Ic.FIT, R.string.fit) {
                    e.change { d -> d.change(l.id) { it.copy(x = CANVAS / 2, y = CANVAS / 2, turn = 0f).sized(fit(it.w, it.h, CANVAS).first / it.w) } }
                }
            }
            Group(R.string.group_order) {
                Tool(Ic.UP, R.string.forward) { e.change { it.toFront(l.id) } }
                Tool(Ic.DOWN, R.string.backward) { e.change { it.toBack(l.id) } }
            }
            Group(R.string.group_layer) {
                Tool(Ic.COPY, R.string.duplicate) {
                    val n = l.copy(id = nextId(), x = min(l.x + 24, CANVAS - 10), y = min(l.y + 24, CANVAS - 10))
                    e.change { it.add(n) }
                    e.sel = n.id
                }
                Tool(Ic.TRASH, R.string.delete) { e.change { it.remove(l.id) } }
            }
        }
    }
}

@Composable
private fun LayerSliders(e: Editor, l: Layer, modifier: Modifier) {
    var before by remember(l.id) { mutableStateOf<Doc?>(null) }
    fun slide(f: (Layer) -> Layer) {
        if (before == null) before = e.doc
        e.doc = e.doc.change(l.id, f)
    }
    val done = {
        before?.let(e::push)
        before = null
    }
    Column(modifier) {
        val top = min(l.maxScale, 8f)
        NightSlider(stringResource(R.string.size), ln(l.scale.coerceIn(MIN_SCALE, top)), ln(MIN_SCALE)..ln(top), "${(l.scale * 100).roundToInt()}%", done) { v -> slide { it.sized(exp(v)) } }
        val a = ((l.turn + 180) % 360 + 360) % 360 - 180
        NightSlider(stringResource(R.string.turn), a, -180f..180f, "${a.roundToInt()}°", done) { v -> slide { it.copy(turn = v) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SaveSheet(e: Editor) {
    val moving = e.doc.moving
    val packs = e.app.packs
    fun why(p: Pack) = when {
        p.moving != moving -> if (p.moving) R.string.why_moving else R.string.why_still
        p.room <= 0 -> R.string.why_full
        else -> null
    }
    val shown = packs.sortedBy { why(it) != null }
    val into = remember {
        val fits = packs.filter { why(it) == null }
        mutableStateListOf<String>().apply { (fits.find { it.id == e.pack } ?: fits.firstOrNull())?.let { add(it.id) } }
    }
    var fresh by remember { mutableStateOf(into.isEmpty()) }
    var name by remember { mutableStateOf("") }
    val pic = remember(e.doc) { e.thumb().asImageBitmap() }
    ModalBottomSheet({ e.saving = false }, sheetState = rememberModalBottomSheetState(true), containerColor = Color.White) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp).verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.save_title), Modifier.title(), fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
            Box(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), Alignment.Center) {
                // Dark enough for a white border to show.
                Box(Modifier.size(140.dp).background(SoftBlue, RoundedCornerShape(16.dp)).padding(8.dp)) { Image(pic, null, Modifier.fillMaxSize()) }
            }
            SwitchRow(stringResource(R.string.border), e.doc.border != null, Modifier.padding(horizontal = 12.dp)) { e.border(it) }
            Spacer(Modifier.height(8.dp))
            for (p in shown) PackLine(p.name, "${p.stickers.size}/${Store.MOST}", p.id in into, why(p)?.let { stringResource(it) }) {
                if (!into.remove(p.id)) into += p.id
            }
            if (packs.isNotEmpty()) PackLine(stringResource(R.string.save_new), null, fresh) { fresh = !fresh }
            if (fresh || packs.isEmpty()) Field(name, stringResource(R.string.pack_name), Modifier.padding(top = 6.dp), help = stringResource(R.string.pack_name_help)) { name = it.take(Store.NAME_MAX) }
            Spacer(Modifier.height(16.dp))
            BigButton(stringResource(R.string.save), Modifier.fillMaxWidth(), on = fresh || into.isNotEmpty()) {
                e.save(packs.filter { it.id in into }, name.takeIf { fresh })
            }
        }
    }
}
