package br.com.butialabs.nobullsticker

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Drag to reorder a list. The order is only tried on screen until the finger lifts, then given to [done]. */
class Reorder(val list: LazyListState, private val scope: CoroutineScope, private val now: () -> List<String>, private val done: (List<String>) -> Unit) {
    /** The order being tried, or null. */
    var order by mutableStateOf<List<String>?>(null)
        private set
    /** The item held, or sliding back into place. */
    var id by mutableStateOf<String?>(null)
        private set
    var held by mutableStateOf(false)
        private set
    private var top by mutableFloatStateOf(0f)
    private var settling: Job? = null

    private fun find(id: String?) = list.layoutInfo.visibleItemsInfo.find { it.key == id }

    fun away(x: String) = if (x != id) 0f else find(x)?.let { top - it.offset } ?: 0f

    fun start(x: String) {
        settling?.cancel()
        val at = find(x) ?: return
        id = x
        order = now()
        top = at.offset.toFloat()
        held = true
    }

    fun move(by: Float) {
        if (!held) return
        top += by
        swap()
    }

    /** Swaps with a neighbour once more than half covered. */
    private fun swap() {
        val me = find(id) ?: return
        val l = order ?: return
        val bottom = top + me.size
        val over = list.layoutInfo.visibleItemsInfo.filter { it.key in l && it.key != id }
        val to = over.lastOrNull { it.index > me.index && bottom > it.offset + it.size / 2f } ?: over.firstOrNull { it.index < me.index && top < it.offset + it.size / 2f } ?: return
        // The list anchors to its top item and would jump along when that one swaps.
        if (me.index == list.firstVisibleItemIndex || to.index == list.firstVisibleItemIndex) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        order = l.toMutableList().apply {
            val spot = indexOf(to.key)
            remove(id)
            add(spot, id!!)
        }
    }

    suspend fun creep(edge: Float, fastest: Float) {
        while (held) {
            withFrameNanos {}
            val me = find(id) ?: continue
            val end = list.layoutInfo.viewportEndOffset
            val near = when {
                top < edge -> (top - edge).coerceAtLeast(-edge)
                top + me.size > end - edge -> (top + me.size - end + edge).coerceAtMost(edge)
                else -> 0f
            }
            if (near != 0f && abs(list.scrollBy(near / edge * fastest)) > 0f) swap()
        }
    }

    fun drop() {
        if (!held) return
        held = false
        val x = id
        order?.let { if (it != now()) done(it) else order = null }
        settling = scope.launch {
            find(x)?.let { me -> animate(top - me.offset, 0f) { v, _ -> find(x)?.let { top = it.offset + v } } }
            id = null
        }
    }

    fun kept() {
        if (!held) order = null
    }

    fun shift(x: String, how: Shift) {
        val l = now().toMutableList()
        val at = l.indexOf(x)
        if (at < 0) return
        l.removeAt(at)
        l.add(
            when (how) {
                Shift.TOP -> 0
                Shift.UP -> (at - 1).coerceAtLeast(0)
                Shift.DOWN -> (at + 1).coerceAtMost(l.size)
                Shift.BOTTOM -> l.size
            },
            x,
        )
        done(l)
    }
}

enum class Shift(val text: Int) { UP(R.string.move_up), DOWN(R.string.move_down), TOP(R.string.move_top), BOTTOM(R.string.move_bottom) }

@Composable
fun rememberReorder(list: LazyListState, ids: List<String>, done: (List<String>) -> Unit): Reorder {
    val scope = rememberCoroutineScope()
    val fresh = remember { mutableStateOf(ids) }.apply { value = ids }
    val r = remember(list) { Reorder(list, scope, { fresh.value }, done) }
    LaunchedEffect(ids) { r.kept() }
    val (edge, fastest) = with(LocalDensity.current) { 72.dp.toPx() to 14.dp.toPx() }
    LaunchedEffect(r.held) { r.creep(edge, fastest) }
    return r
}

private fun shifts(first: Boolean, last: Boolean) = Shift.entries.filter { if (it == Shift.UP || it == Shift.TOP) !first else !last }

@Composable
fun Modifier.shiftable(r: Reorder, id: String, first: Boolean, last: Boolean): Modifier {
    val all = shifts(first, last).filter { it == Shift.UP || it == Shift.DOWN }.map { s ->
        CustomAccessibilityAction(stringResource(s.text)) {
            r.shift(id, s)
            true
        }
    }
    return semantics { customActions = all }
}

/** The grip. A tap opens the same moves as a menu. */
@Composable
fun Grip(r: Reorder, id: String, name: String, first: Boolean, last: Boolean, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(
        modifier.size(48.dp).semantics {
            contentDescription = name
            role = Role.Button
            onClick {
                open = true
                true
            }
        }.pointerInput(r, id) {
            awaitEachGesture {
                val down = awaitFirstDown()
                // Keeps the card below from seeing a long press.
                down.consume()
                var far = 0f
                var moving = false
                val up = try {
                    drag(down.id) {
                        val by = it.positionChange().y
                        it.consume()
                        far += by
                        if (moving) r.move(by)
                        else if (abs(far) > viewConfiguration.touchSlop) {
                            moving = true
                            r.start(id)
                        }
                    }
                } finally {
                    if (moving) r.drop()
                }
                if (up && !moving) open = true
            }
        },
        Alignment.Center,
    ) {
        Icon(Ic.GRIP, 24.dp, Ink2)
        DropdownMenu(open, { open = false }, containerColor = Color.White) {
            for (s in shifts(first, last)) DropdownMenuItem({ Text(stringResource(s.text), fontSize = 16.sp) }, {
                open = false
                r.shift(id, s)
            })
        }
    }
}
