package br.com.butialabs.nobullsticker

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CallMerge
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.AutoFixNormal
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Deselect
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FilterFrames
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SettingsBackupRestore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor

val Primary = Color(0xFF0055FD)
val PrimaryDark = Color(0xFF0044CC)
val SoftBlue = Color(0xFFDEE4F7)
val PaleBlue = Color(0xFFF7F9FF)
val Guide = Color(0xFF00F5FF)
val Orange = Color(0xFFFFA800)
val Red = Color(0xFFFF5656)
val RedInk = Color(0xFFD42A2A)
val InkColor = Color(0xFF222222)
val Ink2 = Color(0xFF5E6370)
/** Outlines of controls, dark enough to meet WCAG contrast. */
val LineColor = Color(0xFF7C8291)
val Night = Color(0xFF222222)
val Night2 = Color(0xFF2C2C2C)
val Night3 = Color(0xFF3A3A3A)
val CheckA = Color(0xFF2A2A2A)
val CheckB = Color(0xFF313131)
val Pale = Color(0xFFB2B2B2)
val NightLine = Color(0xFF8F8F8F)
/** A lighter blue for dark screens. */
val NightBlue = Color(0xFF8FB3FF)
val NightRed = Color(0xFFFF9C9C)
val Off = Color(0xFF858B99)

object Ic {
    val X = Icons.Outlined.Close
    val PLUS = Icons.Outlined.Add
    val UNDO = Icons.AutoMirrored.Outlined.Undo
    val REDO = Icons.AutoMirrored.Outlined.Redo
    val IMAGE = Icons.Outlined.Image
    val IMAGES = Icons.Outlined.PhotoLibrary
    val TEXT = Icons.Outlined.TextFields
    val SMILEY = Icons.Outlined.EmojiEmotions
    val STAR = Icons.Outlined.StarBorder
    val BUCKET = Icons.Outlined.FormatColorFill
    val TRASH = Icons.Outlined.Delete
    val CHECK = Icons.Outlined.Check
    val PENCIL = Icons.Outlined.Edit
    val SCISSORS = Icons.Outlined.ContentCut
    val WAND = Icons.Outlined.AutoFixHigh
    val UP = Icons.Outlined.ArrowUpward
    val DOWN = Icons.Outlined.ArrowDownward
    val FLIP = Icons.Outlined.Flip
    val COPY = Icons.Outlined.ContentCopy
    val FIT = Icons.Outlined.FitScreen
    val RECT = Icons.Outlined.CropSquare
    val LASSO = Icons.Outlined.Gesture
    val FULL = Icons.Outlined.Fullscreen
    val BRUSH = Icons.Outlined.Brush
    val ERASER = Icons.Outlined.AutoFixNormal
    val BACK = Icons.AutoMirrored.Outlined.ArrowBack
    val GEAR = Icons.Outlined.Settings
    val STICKER = Icons.AutoMirrored.Outlined.StickyNote2
    val RIGHT = Icons.AutoMirrored.Outlined.KeyboardArrowRight
    val LEFT_ALIGN = Icons.AutoMirrored.Outlined.FormatAlignLeft
    val CENTER_ALIGN = Icons.Outlined.FormatAlignCenter
    val RIGHT_ALIGN = Icons.AutoMirrored.Outlined.FormatAlignRight
    val SHARE = Icons.Outlined.Share
    val DOWNLOAD = Icons.Outlined.FileDownload
    val FILM = Icons.Outlined.Movie
    val CHAT = Icons.AutoMirrored.Outlined.Chat
    val VIDEO = Icons.Outlined.Videocam
    val SHAPES = Icons.Outlined.Category
    val MIC = Icons.Outlined.Mic
    val NOTES = Icons.Outlined.MusicNote
    val SPEAKER = Icons.AutoMirrored.Outlined.VolumeUp
    val PLAY = Icons.Outlined.PlayArrow
    val STOP = Icons.Outlined.Stop
    val ZIP = Icons.Outlined.FolderZip
    val KEEP = Icons.Outlined.Backup
    val RESTORE = Icons.Outlined.SettingsBackupRestore
    val MOVE = Icons.AutoMirrored.Outlined.DriveFileMove
    val LOCK = Icons.Outlined.Lock
    val BORDER = Icons.Outlined.FilterFrames
    val MERGE = Icons.AutoMirrored.Outlined.CallMerge
    val PICK = Icons.Outlined.Checklist
    val PALETTE = Icons.Outlined.Palette
    val ALL = Icons.Outlined.SelectAll
    val NONE = Icons.Outlined.Deselect
    val REPEATS = Icons.Outlined.FilterNone
    val GRIP = Icons.Outlined.DragIndicator
}

@Composable
fun NoBullTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Primary, onPrimary = Color.White, secondary = PrimaryDark, background = Color.White, surface = Color.White,
            onSurface = InkColor, onBackground = InkColor, onSurfaceVariant = Ink2, outline = LineColor, error = RedInk,
            surfaceContainerHigh = Color.White, surfaceContainerLow = Color.White, surfaceContainer = PaleBlue,
            secondaryContainer = SoftBlue, onSecondaryContainer = PrimaryDark, primaryContainer = SoftBlue,
            onPrimaryContainer = PrimaryDark, surfaceContainerHighest = SoftBlue,
        ),
        content = content,
    )
}

/** Has no description: the label beside it or its button says what it is. */
@Composable
fun Icon(icon: ImageVector, size: Dp = 24.dp, color: Color = LocalContentColor.current, modifier: Modifier = Modifier) =
    MaterialIcon(icon, null, modifier.size(size), color)

@Composable
fun IconButton(icon: ImageVector, name: String, modifier: Modifier = Modifier, on: Boolean = true, color: Color = LocalContentColor.current, go: () -> Unit) {
    Box(
        modifier.size(48.dp).alpha(if (on) 1f else 0.3f).clip(CircleShape)
            .clickable(enabled = on, role = Role.Button, onClick = go).semantics { contentDescription = name },
        Alignment.Center,
    ) { Icon(icon, color = color) }
}

@Composable
fun BigButton(
    text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, on: Boolean = true,
    fill: Color = Primary, ink: Color = Color.White, border: BorderStroke? = null, pad: Dp = 20.dp, go: () -> Unit,
) {
    Button(
        go, modifier.defaultMinSize(minHeight = 48.dp), on, RoundedCornerShape(24.dp),
        ButtonDefaults.buttonColors(fill, ink, fill.copy(alpha = 0.4f), ink.copy(alpha = 0.7f)),
        border = border, contentPadding = PaddingValues(horizontal = pad, vertical = 10.dp),
    ) {
        if (icon != null) {
            Icon(icon, 20.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 19.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** [picked] is null for tools that can't stay selected. */
@Composable
fun Tool(icon: ImageVector, name: String, modifier: Modifier = Modifier, picked: Boolean? = null, on: Boolean = true, lines: Int = 1, go: () -> Unit) {
    val here = remember { BringIntoViewRequester() }
    LaunchedEffect(picked) { if (picked == true) here.bringIntoView() }
    Column(
        modifier.bringIntoViewRequester(here).alpha(if (on) 1f else 0.35f).picked(picked == true, RoundedCornerShape(10.dp), Color.Transparent)
            .clickable(remember { MutableInteractionSource() }, ripple(color = Color.White), on, role = Role.Button, onClick = go)
            .semantics { if (picked != null) selected = picked }.padding(vertical = 8.dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Icon(icon, 24.dp, Color.White)
        Spacer(Modifier.height(4.dp))
        Text(name, color = Color.White, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, minLines = lines, maxLines = lines, softWrap = lines > 1, overflow = TextOverflow.Visible, fontWeight = FontWeight.SemiBold)
    }
}

/** [label] stays visible while typing; [help] goes under the field. */
@Composable
fun Field(
    value: String, label: String, modifier: Modifier = Modifier, single: Boolean = true, dark: Boolean = false, help: String? = null, change: (String) -> Unit,
) {
    val ink = if (dark) Color.White else InkColor
    val ink2 = if (dark) Pale else Ink2
    val fill = if (dark) Color(0xFF191919) else PaleBlue
    val focus = if (dark) NightBlue else Primary
    val line = if (dark) NightLine else LineColor
    OutlinedTextField(
        value, change, modifier.fillMaxWidth(), singleLine = single, maxLines = if (single) 1 else 3,
        label = { Text(label) }, supportingText = help?.let { { Text(it) } }, shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = ink, unfocusedTextColor = ink, focusedContainerColor = fill, unfocusedContainerColor = fill,
            focusedBorderColor = focus, unfocusedBorderColor = line, cursorColor = if (dark) Color.White else Primary,
            focusedLabelColor = focus, unfocusedLabelColor = ink2, focusedSupportingTextColor = ink2, unfocusedSupportingTextColor = ink2,
        ),
    )
}

/** For the dark screens. [say] names it for screen readers when [name] isn't enough; [track] draws the bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NightSlider(
    name: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String, done: () -> Unit, say: String = name, track: Brush? = null, change: (Float) -> Unit,
) {
    val big = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    val colors = SliderDefaults.colors(Color.White, NightBlue, inactiveTrackColor = Color(0xFF777777))
    val m = Modifier.semantics {
        contentDescription = say
        stateDescription = shown
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.width(84.dp * big).padding(end = 4.dp).clearAndSetSemantics {}, Pale, 13.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val touch = remember { MutableInteractionSource() }
        Slider(
            value, change, m.weight(1f), valueRange = range, onValueChangeFinished = done, colors = colors, interactionSource = touch,
            thumb = {
                Box(Modifier.height(48.dp), Alignment.Center) {
                    // A plain white knob could get lost over colours.
                    if (track == null) SliderDefaults.Thumb(touch, colors = colors)
                    else Box(Modifier.size(26.dp).background(Color.White, CircleShape).border(3.dp, Night, CircleShape))
                }
            },
            track = {
                if (track == null) SliderDefaults.Track(it, colors = colors)
                else Box(Modifier.fillMaxWidth().height(16.dp).border(1.dp, NightLine, CircleShape).background(track, CircleShape))
            },
        )
        Text(shown, Modifier.width(56.dp * big).clearAndSetSemantics {}, Color.White, 13.sp, textAlign = TextAlign.End, fontWeight = FontWeight.SemiBold)
    }
}

fun Modifier.named(name: String?) = if (name == null) this else semantics { contentDescription = name }

val bigText: Boolean @Composable get() = LocalDensity.current.fontScale > 1.3f

fun Modifier.title() = semantics { heading() }

fun Modifier.picked(on: Boolean, shape: Shape, idle: Color) =
    clip(shape).background(if (on) Primary else idle).border(1.5.dp, if (on) NightBlue else Color.Transparent, shape)

/** On and off differ in shape as well as colour. The row around it takes the touch. */
@Composable
fun AppSwitch(on: Boolean, enabled: Boolean = true, dark: Boolean = false) {
    val line = if (dark) Pale else Ink2
    val back = if (dark) Night2 else Color.White
    Switch(
        on, null, enabled = enabled,
        thumbContent = if (on) { { Icon(Ic.CHECK, 16.dp) } } else null,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White, checkedTrackColor = Primary, checkedIconColor = Primary, checkedBorderColor = if (dark) NightBlue else Primary,
            uncheckedThumbColor = line, uncheckedTrackColor = back, uncheckedBorderColor = line,
            disabledUncheckedThumbColor = Off, disabledUncheckedTrackColor = back, disabledUncheckedBorderColor = Off,
        ),
    )
}

@Composable
fun SwitchRow(text: String, on: Boolean, modifier: Modifier = Modifier, dark: Boolean = false, icon: ImageVector? = null, flip: (Boolean) -> Unit) {
    val ink = if (dark) Color.White else InkColor
    Row(
        modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = flip).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, 20.dp, ink, Modifier.padding(end = 10.dp))
        Text(text, Modifier.weight(1f).padding(end = 12.dp), ink, 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        AppSwitch(on, dark = dark)
    }
}

/** Scrolls when [n] tools don't fit, showing half of one at the edge as a hint. */
@Composable
fun ToolBar(n: Int, modifier: Modifier = Modifier, tools: @Composable RowScope.(Modifier) -> Unit) {
    val least = 62.dp * LocalDensity.current.fontScale.coerceIn(1f, 2f)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val fits = maxWidth / least
        val w = if (fits >= n) maxWidth / n else maxWidth / (floor(fits - 0.5f).coerceAtLeast(1f) + 0.5f)
        Row(Modifier.horizontalScroll(rememberScrollState())) { tools(Modifier.width(w).padding(horizontal = 1.dp)) }
    }
}

@Composable
fun SideBySide(modifier: Modifier = Modifier, gap: Dp = 10.dp, buttons: @Composable () -> Unit) = Layout(buttons, modifier) { all, space ->
    val g = gap.roundToPx()
    val want = all.map { it.maxIntrinsicWidth(Constraints.Infinity) }
    val room = space.maxWidth - g * (all.size - 1)
    val widths = when {
        want.max() * all.size <= room -> want.map { room / all.size }
        want.sum() <= room -> want.map { it + (room - want.sum()) / all.size }
        else -> null
    }
    if (widths != null) {
        val tall = all.indices.maxOf { all[it].minIntrinsicHeight(widths[it]) }
        val p = all.mapIndexed { i, m -> m.measure(Constraints(widths[i], widths[i], tall, Constraints.Infinity)) }
        layout(space.maxWidth, p.maxOf { it.height }) {
            var x = 0
            for (q in p) {
                q.placeRelative(x, 0)
                x += q.width + g
            }
        }
    } else {
        val p = all.map { it.measure(Constraints(space.maxWidth, space.maxWidth)) }
        val apart = 6.dp.roundToPx()
        layout(space.maxWidth, p.sumOf { it.height } + apart * (p.size - 1)) {
            var y = 0
            for (q in p) {
                q.placeRelative(0, y)
                y += q.height + apart
            }
        }
    }
}

class Picks {
    var on by mutableStateOf(false)
        private set
    private val ids = mutableStateMapOf<String, Boolean>()

    /** Ignores picks that are no longer in [all]. */
    fun among(all: List<String>) = all.filter { it in ids }

    fun start(id: String? = null) {
        on = true
        if (id != null) ids[id] = true
    }

    fun flip(id: String) {
        if (ids.remove(id) == null) ids[id] = true
    }

    fun set(all: List<String>, yes: Boolean) = all.forEach { if (yes) ids[it] = true else ids.remove(it) }

    fun stop() {
        on = false
        ids.clear()
    }
}

@Composable
fun Modifier.pickable(p: Picks, id: String, ticked: Boolean, open: () -> Unit): Modifier =
    if (p.on) toggleable(ticked, role = Role.Checkbox) { p.flip(id) }
    else combinedClickable(role = Role.Button, onLongClickLabel = stringResource(R.string.pick), onLongClick = { p.start(id) }, onClick = open)

@Composable
fun Tick(on: Boolean, modifier: Modifier = Modifier) = Box(
    modifier.size(24.dp).background(if (on) Primary else Color.White, CircleShape).border(2.dp, if (on) Color.White else Ink2, CircleShape), Alignment.Center,
) { if (on) Icon(Ic.CHECK, 16.dp, Color.White) }

@Composable
fun PickBar(text: String, all: Boolean, every: (Boolean) -> Unit, shut: () -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically,
) {
    IconButton(Ic.X, stringResource(R.string.pick_stop), go = shut)
    Text(
        text, Modifier.weight(1f).padding(horizontal = 4.dp).semantics {
            heading()
            liveRegion = LiveRegionMode.Polite
        },
        fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold,
    )
    val name = stringResource(if (all) R.string.import_none else R.string.pick_all)
    if (bigText) IconButton(if (all) Ic.NONE else Ic.ALL, name, color = Primary) { every(!all) }
    else TextButton({ every(!all) }) { Text(name, fontWeight = FontWeight.SemiBold) }
}

/** The buttons move to their own line when the words are too long. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListHead(modifier: Modifier, repeats: Boolean, find: () -> Unit, pick: () -> Unit, icons: Boolean = true, title: @Composable () -> Unit) = FlowRow(
    modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.Center, Alignment.CenterVertically,
) {
    title()
    Row {
        if (repeats) Tiny(Ic.REPEATS.takeIf { icons && !bigText }, R.string.repeats_short, stringResource(R.string.repeats_find), find)
        Tiny(Ic.PICK.takeIf { icons && !bigText }, R.string.pick, null, pick)
    }
}

@Composable
private fun Tiny(icon: ImageVector?, word: Int, say: String?, go: () -> Unit) = TextButton(go, contentPadding = PaddingValues(horizontal = 8.dp)) {
    if (icon != null) Icon(icon, 18.dp, modifier = Modifier.padding(end = 6.dp))
    Text(stringResource(word), Modifier.named(say), fontWeight = FontWeight.SemiBold, maxLines = 1)
}

class Act(val icon: ImageVector, val name: String, val on: Boolean = true, val ink: Color = Color.White, val go: () -> Unit)

/** [why] explains a disabled action. */
@Composable
fun FloatingActions(acts: List<Act>, modifier: Modifier = Modifier, why: String? = null) = Column(
    modifier.padding(16.dp).widthIn(max = 420.dp).shadow(8.dp, RoundedCornerShape(24.dp)).background(InkColor, RoundedCornerShape(24.dp)).padding(8.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    if (why != null) Text(why, Modifier.padding(12.dp, 6.dp), Color.White, 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        // Keyed by name, or a new button would briefly take an old one's.
        for (a in acts) key(a.name) {
            Column(
                Modifier.weight(1f, false).widthIn(min = 104.dp).alpha(if (a.on) 1f else 0.4f).clip(RoundedCornerShape(16.dp))
                    .clickable(a.on, role = Role.Button, onClick = a.go).heightIn(min = 56.dp).padding(12.dp, 8.dp),
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Icon(a.icon, 24.dp, a.ink)
                Text(a.name, color = a.ink, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
fun Ask(title: String, text: String, shut: () -> Unit, go: () -> Unit) = AlertDialog(
    shut, { TextButton(go) { Text(stringResource(R.string.delete), color = RedInk) } },
    dismissButton = { TextButton(shut) { Text(stringResource(R.string.cancel)) } },
    title = { Text(title) }, text = { Text(text) },
)
