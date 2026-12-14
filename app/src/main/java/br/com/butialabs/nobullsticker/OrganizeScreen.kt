package br.com.butialabs.nobullsticker

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min

/** [why] explains why it can't be picked. Without [on] there is no checkbox. */
@Composable
fun PackLine(name: String, count: String?, on: Boolean?, why: String? = null, go: () -> Unit) {
    val free = why == null
    val act = if (on == null) Modifier.clickable(free, role = Role.Button, onClick = go) else Modifier.toggleable(on, free, Role.Checkbox) { go() }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(act).heightIn(min = 48.dp).padding(12.dp, 6.dp).alpha(if (free) 1f else 0.6f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (on != null) Checkbox(on, null, Modifier.padding(end = 12.dp), free)
        val more = listOfNotNull(why, count).joinToString(" · ")
        Column(Modifier.weight(1f)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (bigText && more.isNotEmpty()) Text(more, color = Ink2, fontSize = 13.sp, lineHeight = 17.sp)
        }
        if (!bigText && more.isNotEmpty()) Text(more, Modifier.padding(start = 8.dp), Ink2, 13.sp, maxLines = 1)
    }
}

@Composable
fun PackPicker(s: AppState, ids: Set<String>, moving: Boolean, shut: () -> Unit, done: () -> Unit) {
    var fresh by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        shut,
        {
            if (fresh) TextButton({
                s.moveToNew(ids, name, moving)
                done()
            }) { Text(stringResource(R.string.create)) }
        },
        dismissButton = { TextButton(shut) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.move_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (fresh) {
                    Field(name, stringResource(R.string.pack_name), help = stringResource(R.string.pack_name_help)) { name = it.take(Store.NAME_MAX) }
                } else {
                    for (p in s.packs) {
                        if (p.moving != moving) continue
                        val coming = ids.size - p.stickers.count { it.id in ids }
                        if (coming == 0) continue
                        val why = when {
                            p.room <= 0 -> stringResource(R.string.why_full)
                            p.room < coming -> stringResource(R.string.why_room, p.room)
                            else -> null
                        }
                        PackLine(p.name, "${p.stickers.size}/${Store.MOST}", null, why) {
                            s.move(ids, p.id)
                            done()
                        }
                    }
                    if (ids.size <= Store.MOST) PackLine(stringResource(R.string.save_new), null, null) { fresh = true }
                    else PackLine(stringResource(R.string.save_new), null, null, stringResource(R.string.why_room, Store.MOST)) {}
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MergeSheet(s: AppState, chosen: List<Pack>, shut: () -> Unit, done: () -> Unit) {
    var keep by remember { mutableStateOf<String?>(null) }
    val main = chosen.find { it.id == keep } ?: chosen.firstOrNull() ?: return
    ModalBottomSheet(shut, sheetState = rememberModalBottomSheetState(true), containerColor = Color.White) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.merge_keep), Modifier.title(), fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.merge_keep_sub), Modifier.padding(top = 4.dp, bottom = 8.dp), Ink2, 14.sp, lineHeight = 19.sp)
            for (p in chosen) Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).selectable(p.id == main.id, role = Role.RadioButton) { keep = p.id }
                    .heightIn(min = 48.dp).padding(12.dp, 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(p.id == main.id, null, Modifier.padding(end = 12.dp))
                Text(p.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("${p.stickers.size}/${Store.MOST}", Modifier.padding(start = 8.dp), Ink2, 13.sp)
            }
            val all = chosen.sumOf { it.stickers.size }
            val total = min(all, Store.MOST)
            Text(pluralStringResource(R.plurals.merge_total, total, total), Modifier.padding(top = 12.dp), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
            val over = max(0, all - Store.MOST)
            if (over > 0) Text(pluralStringResource(R.plurals.merge_over, over, over), Modifier.padding(top = 2.dp), Ink2, 14.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(16.dp))
            // A full target with non-empty sources would move nothing.
            val useful = main.room > 0 || chosen.any { it.id != main.id && it.stickers.isEmpty() }
            BigButton(stringResource(R.string.merge_go), Modifier.fillMaxWidth(), Ic.MERGE, useful) {
                shut()
                s.merge(main.id, chosen.map { it.id })
                done()
            }
        }
    }
}
