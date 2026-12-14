package br.com.butialabs.nobullsticker

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/** Positions are counted in items, as their heights differ. */
abstract class Roll {
    protected abstract val total: Int
    /** Items in sight, counting fractions. */
    protected abstract val shown: Float
    /** The top line: its first item, the next line's first, its height and how much is scrolled off. */
    protected abstract val top: Line
    protected abstract val up: Boolean
    protected abstract val down: Boolean
    protected abstract suspend fun jump(to: Int)
    protected abstract suspend fun nudge(by: Float)

    protected class Line(val first: Int, val next: Int, val tall: Int, val hidden: Int)

    val needed get() = up || down
    val share get() = if (total == 0) 1f else (shown / total).coerceIn(0f, 1f)
    val at: Float
        get() {
            if (!up) return 0f
            if (!down) return 1f
            val l = top
            val gone = l.first + (l.next - l.first) * l.hidden / max(1, l.tall).toFloat()
            return (gone / max(1f, total - shown)).coerceIn(0f, 1f)
        }

    suspend fun go(part: Float) {
        if (part <= 0f) return jump(0)
        if (part >= 1f) return jump(max(0, total - 1))
        val want = part * max(0f, total - shown)
        jump(floor(want).toInt())
        val l = top
        val rest = (want - l.first) / max(1, l.next - l.first) * l.tall - l.hidden
        if (abs(rest) >= 1f) nudge(rest)
    }
}

private fun seen(from: Int, tall: Int, start: Int, end: Int) =
    if (tall <= 0) 0f else (minOf(from + tall, end) - maxOf(from, start)).coerceAtLeast(0) / tall.toFloat()

@Composable
fun rememberRoll(s: LazyListState): Roll = remember(s) {
    object : Roll() {
        override val total get() = s.layoutInfo.totalItemsCount
        override val shown get() = s.layoutInfo.run { visibleItemsInfo.sumOf { seen(it.offset, it.size, 0, viewportEndOffset - afterContentPadding).toDouble() }.toFloat() }
        override val top get() = Line(s.firstVisibleItemIndex, s.firstVisibleItemIndex + 1, (s.layoutInfo.visibleItemsInfo.find { it.index == s.firstVisibleItemIndex }?.size ?: 0) + s.layoutInfo.mainAxisItemSpacing, s.firstVisibleItemScrollOffset)
        override val up get() = s.canScrollBackward
        override val down get() = s.canScrollForward
        override suspend fun jump(to: Int) = s.scrollToItem(to)
        override suspend fun nudge(by: Float) { s.scrollBy(by) }
    }
}

@Composable
fun rememberRoll(s: LazyGridState): Roll = remember(s) {
    object : Roll() {
        override val total get() = s.layoutInfo.totalItemsCount
        override val shown get() = s.layoutInfo.run { visibleItemsInfo.sumOf { seen(it.offset.y, it.size.height, 0, viewportEndOffset - afterContentPadding).toDouble() }.toFloat() }
        override val top: Line
            get() {
                val all = s.layoutInfo.visibleItemsInfo
                val i = s.firstVisibleItemIndex
                val row = all.find { it.index == i }?.row ?: return Line(i, i + 1, 0, 0)
                val line = all.filter { it.row == row }
                return Line(line.minOf { it.index }, line.maxOf { it.index } + 1, line.maxOf { it.size.height } + s.layoutInfo.mainAxisItemSpacing, s.firstVisibleItemScrollOffset)
            }
        override val up get() = s.canScrollBackward
        override val down get() = s.canScrollForward
        override suspend fun jump(to: Int) = s.scrollToItem(to)
        override suspend fun nudge(by: Float) { s.scrollBy(by) }
    }
}

/** A draggable scroll bar. Taps beside it reach the list; screen readers scroll the list itself. */
@Composable
fun ScrollBar(r: Roll, modifier: Modifier = Modifier, align: Alignment = Alignment.TopStart, content: @Composable BoxScope.() -> Unit) {
    var held by remember { mutableStateOf<Float?>(null) }
    /** Outlives [held], so the end of a quick drag isn't lost. */
    var want by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(r) { snapshotFlow { want }.filterNotNull().conflate().collect { r.go(it) } }
    fun Density.bar(tall: Float): Pair<Float, Float> {
        val room = tall - 8.dp.toPx()
        val h = (room * r.share).coerceIn(minOf(56.dp.toPx(), room), room)
        return h to room - h
    }
    Box(
        modifier.drawWithContent {
            drawContent()
            if (!r.needed) return@drawWithContent
            val (h, room) = bar(size.height)
            val w = (if (held == null) 5.dp else 8.dp).toPx()
            drawRoundRect(if (held == null) LineColor else Primary, Offset(size.width - w - 3.dp.toPx(), 4.dp.toPx() + room * (held ?: r.at)), Size(w, h), CornerRadius(w / 2))
        }.pointerInput(r) {
            awaitEachGesture {
                val down = awaitFirstDown(false, PointerEventPass.Initial)
                if (!r.needed) return@awaitEachGesture
                val (h, room) = bar(size.height.toFloat())
                val from = r.at
                val y = 4.dp.toPx() + room * from
                if (room <= 0f || down.position.x < size.width - 32.dp.toPx() || down.position.y !in y - 4.dp.toPx()..y + h + 4.dp.toPx()) return@awaitEachGesture
                try {
                    var moved = 0f
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial).changes.find { it.id == down.id } ?: break
                        if (held == null && (e.isConsumed || !e.pressed)) break
                        // The release can carry the last bit of movement.
                        moved += e.position.y - e.previousPosition.y
                        if (held == null && abs(moved) > viewConfiguration.touchSlop) moved = 0f.also { held = from }
                        if (held != null) {
                            held = (from + moved / room).coerceIn(0f, 1f)
                            want = held
                            e.consume()
                        }
                        if (!e.pressed) break
                    }
                } finally {
                    held = null
                }
            }
        },
        align, content = content,
    )
}
