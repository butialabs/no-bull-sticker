package br.com.butialabs.nobullsticker

import android.media.MediaPlayer
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class Span(val total: Int, shortest: Int, private val longest: Int) {
    private val shortest = min(shortest, total)
    var from by mutableIntStateOf(0)
        private set
    var to by mutableIntStateOf(min(total, longest))
        private set
    val length get() = to - from

    fun moveFrom(v: Int) {
        from = v.coerceIn(0, to - shortest)
        if (to - from > longest) to = from + longest
    }

    fun moveTo(v: Int) {
        to = v.coerceIn(from + shortest, total)
        if (to - from > longest) from = to - longest
    }

    fun slide(by: Int) {
        val d = by.coerceIn(-from, total - to)
        from += d
        to += d
    }
}

class Trim(val e: Editor, val video: Video) {
    val span = Span(video.ms, Video.PART_MIN, Video.PART_MAX)
    val framing = Framing(video.shape, 1f)
    var sound by mutableStateOf(false)
    val strip = mutableStateListOf<ImageBitmap>()
    /** MediaMetadataRetriever isn't thread-safe. */
    private val one = Mutex()
    private var closed = false

    suspend fun fillStrip() {
        for (i in strip.size until STRIP) {
            val b = withContext(Dispatchers.IO) {
                one.withLock { if (closed) null else video.at(video.ms * i / STRIP, 160) }
            } ?: continue
            strip += b.asImageBitmap()
        }
    }

    fun use() = e.app.work(R.string.trim_reading) { b ->
        val crop = framing.crop
        val f = withContext(Dispatchers.IO) { one.withLock { runInterruptible { video.part(span.from, span.to, crop?.window) { b.part = it } } } }
        val pcm = if (sound) runInterruptible(Dispatchers.IO) { Sound.read(e.app.getApplication(), video.uri, span.from, span.to) } else null
        leave()
        e.add(Layer.picture(f, crop = crop?.let { Crop(it.shape) }))
        if (pcm != null) e.sound = pcm
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        one.withLock {
            if (!closed) video.close()
            closed = true
        }
    }

    private suspend fun leave() {
        e.trim = null
        close()
    }

    fun cancel() = e.app.work { leave() }

    companion object {
        const val STRIP = 8
    }
}

/** [start] is where it last went back to. Being before [from] doesn't count: a player that lands early would never get out. */
internal fun mustRewind(start: Int?, from: Int, to: Int, at: Int, playing: Boolean) = start != from || at >= to || !playing

/** VideoView's own seekTo stops at the key frame before [ms]. */
private suspend fun MediaPlayer.rewind(ms: Int) {
    val there = CompletableDeferred<Unit>()
    // Fails if the player was released, as when the app goes to the background.
    runCatching {
        setOnSeekCompleteListener { there.complete(Unit) }
        seekTo(ms.toLong(), MediaPlayer.SEEK_CLOSEST)
    }.onFailure { return }
    withTimeoutOrNull(5000) { there.await() }
}

@Composable
fun TrimScreen(t: Trim) {
    BackHandler { t.cancel() }
    var player by remember { mutableStateOf<VideoView?>(null) }
    var media by remember { mutableStateOf<MediaPlayer?>(null) }
    LaunchedEffect(t) { t.fillStrip() }
    LaunchedEffect(media, t.sound) {
        val v = if (t.sound) 1f else 0f
        runCatching { media?.setVolume(v, v) }
    }
    LaunchedEffect(media) {
        val p = player ?: return@LaunchedEffect
        val m = media ?: return@LaunchedEffect
        var start: Int? = null
        while (isActive) {
            if (t.e.app.busy != null) {
                if (p.isPlaying) p.pause()
            } else {
                val from = t.span.from
                if (mustRewind(start, from, t.span.to, p.currentPosition, p.isPlaying)) {
                    start = from
                    m.rewind(from)
                }
                if (!p.isPlaying) p.start()
            }
            delay(40)
        }
    }
    DisposableEffect(t) {
        onDispose {
            media = null
            player?.stopPlayback()
        }
    }
    val picture: @Composable (Modifier) -> Unit = { m ->
        Box(m.padding(16.dp, 8.dp), Alignment.Center) {
            Box(Modifier.aspectRatio(t.video.shape)) {
                AndroidView(
                    { c ->
                        VideoView(c).apply {
                            setAudioFocusRequest(android.media.AudioManager.AUDIOFOCUS_NONE)
                            setVideoURI(t.video.uri)
                            setOnPreparedListener {
                                it.setVolume(0f, 0f)
                                player = this
                                media = it
                            }
                            setOnErrorListener { _, _, _ -> true }
                        }
                    },
                    Modifier.matchParentSize(),
                )
                FrameOverlay(t.framing, Modifier.matchParentSize())
            }
        }
    }
    val controls: @Composable (Modifier) -> Unit = { m ->
        Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.seconds, t.span.length / 1000f), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            RangeBar(t.span, Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp)) {
                t.strip.forEach { Image(it, null, Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop) }
                if (t.strip.size in 1 until Trim.STRIP) Spacer(Modifier.weight((Trim.STRIP - t.strip.size).toFloat()))
            }
            Text(stringResource(R.string.trim_hint), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), Pale, 13.sp, textAlign = TextAlign.Center)
            ShapePicker(t.framing)
            if (t.video.hasSound) SwitchRow(stringResource(R.string.sound_video), t.sound, Modifier.padding(horizontal = 20.dp), dark = true, icon = Ic.SPEAKER) { t.sound = it }
            Spacer(Modifier.height(8.dp))
        }
    }
    Column(Modifier.fillMaxSize().background(Night).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ic.X, stringResource(R.string.cancel), color = Color.White) { t.cancel() }
            Text(stringResource(R.string.trim_title), Modifier.weight(1f).padding(start = 8.dp).title(), Color.White, 18.sp, fontWeight = FontWeight.Bold)
            BigButton(stringResource(R.string.done), Modifier.padding(end = 8.dp), Ic.CHECK) {
                player?.pause()
                t.use()
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth > maxHeight * 1.15f) Row(Modifier.fillMaxSize()) {
                picture(Modifier.weight(1f).fillMaxHeight())
                controls(Modifier.width(360.dp).fillMaxHeight().verticalScroll(rememberScrollState()))
            } else Column(Modifier.fillMaxSize()) {
                picture(Modifier.weight(1f).fillMaxWidth())
                controls(Modifier.fillMaxWidth())
            }
        }
    }
}

/** The handles' touch area is wider than they look. [back] is drawn behind them. */
@Composable
fun RangeBar(t: Span, modifier: Modifier, back: @Composable RowScope.() -> Unit) {
    val d = LocalDensity.current.density
    BoxWithConstraints(modifier.height(60.dp)) {
        val inner = maxWidth - 32.dp
        val perDp = t.total / max(1f, inner.value)
        val a = (t.from / perDp).dp
        val b = (t.to / perDp).dp
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Night3)) {
            Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, content = back)
            val shade = Color.Black.copy(alpha = 0.6f)
            Box(Modifier.width(a + 16.dp).fillMaxHeight().background(shade))
            Box(Modifier.align(Alignment.CenterEnd).width(inner + 16.dp - b).fillMaxHeight().background(shade))
            for (x in listOf(a, b + 16.dp)) Box(Modifier.offset(x = x).width(16.dp).fillMaxHeight().background(Color.White), Alignment.Center) {
                Box(Modifier.width(3.dp).height(20.dp).background(Primary, RoundedCornerShape(2.dp)))
            }
        }
        fun drag(go: (Int) -> Unit): Modifier = Modifier.pointerInput(t, perDp) {
            var left = 0f
            detectHorizontalDragGestures { c, x ->
                c.consume()
                left += x / d * perDp
                val whole = left.toInt()
                left -= whole
                go(whole)
            }
        }
        Box(Modifier.offset(x = a + 16.dp).width(b - a).fillMaxHeight().then(drag { t.slide(it) }))
        End(R.string.part_start, t.from, t.total, Modifier.offset(x = a - 32.dp).width(48.dp).then(drag { t.moveFrom(t.from + it) })) { t.moveFrom(it) }
        End(R.string.part_end, t.to, t.total, Modifier.offset(x = b + 16.dp).width(48.dp).then(drag { t.moveTo(t.to + it) })) { t.moveTo(it) }
    }
}

/** Screen readers move it like a slider, in quarter seconds. */
@Composable
private fun End(name: Int, at: Int, total: Int, modifier: Modifier, go: (Int) -> Unit) {
    val label = stringResource(name)
    val shown = stringResource(R.string.seconds, at / 1000f)
    Box(
        modifier.fillMaxHeight().semantics {
            contentDescription = label
            stateDescription = shown
            progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..total.toFloat(), max(0, total / 250 - 1))
            setProgress {
                go(it.roundToInt())
                true
            }
        },
    )
}
