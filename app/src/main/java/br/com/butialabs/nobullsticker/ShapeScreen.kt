package br.com.butialabs.nobullsticker

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

class Framing(val w: Float, val h: Float, crop: Crop? = null) {
    var shape by mutableStateOf(crop?.shape ?: Shape.NONE)
    var window by mutableStateOf(crop?.window ?: Window())
    val crop get() = if (shape == Shape.NONE) null else Crop(shape, window)
}

@Composable
fun FrameOverlay(f: Framing, modifier: Modifier) {
    Canvas(
        modifier.pointerInput(f) {
            detectTransformGestures { _, pan, zoom, _ ->
                if (f.shape != Shape.NONE) f.window = f.window.moved(pan.x / size.width * f.w, pan.y / size.height * f.h, zoom, f.w, f.h)
            }
        },
    ) {
        if (f.shape == Shape.NONE) return@Canvas
        val r = f.window.on(size.width, size.height)
        val shape = f.shape.path(r)
        val out = android.graphics.Path(shape).apply {
            fillType = android.graphics.Path.FillType.EVEN_ODD
            addRect(0f, 0f, size.width, size.height, android.graphics.Path.Direction.CW)
        }.asComposePath().apply { fillType = PathFillType.EvenOdd }
        drawPath(out, Color.Black.copy(alpha = 0.65f))
        drawPath(shape.asComposePath(), Color.White, style = Stroke(2.dp.toPx()))
    }
}

@Composable
fun ShapePicker(f: Framing) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(4.dp)) {
        for (s in Shape.entries) {
            val on = f.shape == s
            val name = stringResource(s.text)
            Column(
                Modifier.widthIn(min = 64.dp).picked(on, RoundedCornerShape(10.dp), Color.Transparent)
                    .clickable(role = Role.RadioButton) { f.shape = s }.semantics { contentDescription = name; selected = on }.padding(6.dp, 8.dp),
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Canvas(Modifier.size(26.dp)) {
                    if (s == Shape.NONE) {
                        val d = 4.dp.toPx()
                        drawRect(Color.White, Offset(0f, d), size.copy(height = size.height - 2 * d), style = Stroke(2.dp.toPx()))
                    } else {
                        drawPath(s.path(android.graphics.RectF(0f, 0f, size.width, size.height)).asComposePath(), Color.White)
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text(name, color = Color.White, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
    }
    if (f.shape != Shape.NONE) Column(Modifier.padding(horizontal = 16.dp)) {
        NightSlider(stringResource(R.string.size), f.window.part, Window.SMALLEST..1f, "${(f.window.part * 100).roundToInt()}%", {}) {
            f.window = f.window.copy(part = it).moved(0f, 0f, 1f, f.w, f.h)
        }
    }
}

class ShapePick(val e: Editor, val layer: Long, val content: Content.Picture) {
    val framing = Framing(content.frames.w.toFloat(), content.frames.h.toFloat(), content.crop ?: Crop(Shape.CIRCLE))
}

@Composable
fun ShapeScreen(p: ShapePick) {
    BackHandler { p.e.shaping = null }
    val frames = p.content.frames
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(p) { while (frames.moving) withFrameMillis { now = it } }
    Column(Modifier.fillMaxSize().background(Night).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ic.X, stringResource(R.string.cancel), color = Color.White) { p.e.shaping = null }
            Text(stringResource(R.string.shape_title), Modifier.weight(1f).padding(start = 8.dp).title(), Color.White, 18.sp, fontWeight = FontWeight.Bold)
            BigButton(stringResource(R.string.apply), Modifier.padding(end = 8.dp), Ic.CHECK) { p.e.applyShape(p) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), Alignment.Center) {
            Box(Modifier.aspectRatio(frames.w / frames.h.toFloat())) {
                Canvas(Modifier.fillMaxSize()) {
                    checker(Rect(0f, 0f, size.width, size.height))
                    drawIntoCanvas { it.nativeCanvas.drawBitmap(frames.at(now), null, android.graphics.RectF(0f, 0f, size.width, size.height), SMOOTH) }
                }
                FrameOverlay(p.framing, Modifier.matchParentSize())
            }
        }
        ShapePicker(p.framing)
        Text(stringResource(R.string.shape_hint), Modifier.padding(16.dp, 8.dp), Pale, 13.sp, textAlign = TextAlign.Center)
    }
}
