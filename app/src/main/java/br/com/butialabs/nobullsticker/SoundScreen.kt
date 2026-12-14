package br.com.butialabs.nobullsticker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewModelScope
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** [done] gets null when the sound was removed. */
class SoundPick(val app: AppState, start: ShortArray?, private val done: (ShortArray?) -> Unit) {
    val had = start != null
    var pcm by mutableStateOf<ShortArray?>(null)
        private set
    /** Start of the piece shown; long music is shown in pieces. */
    var view by mutableIntStateOf(0)
        private set
    var span by mutableStateOf(Span(1, 1, 1))
        private set
    val total get() = pcm?.let(Sound::ms) ?: 0
    val piece get() = min(total, PIECE)
    var recording by mutableStateOf(false)
        private set
    var level by mutableFloatStateOf(0f)
        private set
    var soFar by mutableIntStateOf(0)
        private set
    var playing by mutableStateOf(false)
        private set
    private var recorder: Recorder? = null
    private var playJob: Job? = null
    private var closed = false

    init {
        start?.let(::take)
    }

    private fun take(p: ShortArray) {
        stop()
        if (Sound.ms(p) < Sound.SHORTEST) return app.say(R.string.err_sound_short)
        pcm = p
        view = 0
        span = Span(piece, Sound.SHORTEST, Sound.LONGEST)
    }

    fun look(at: Int) {
        stop()
        view = at.coerceIn(0, total - piece)
    }

    fun record() {
        stop()
        val r = Recorder()
        recorder = r
        recording = true
        soFar = 0
        app.viewModelScope.launch {
            val got = try {
                withContext(Dispatchers.IO) { r.run { l, ms -> level = l; soFar = ms } }
            } catch (e: Plain) {
                app.say(e.text)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.say(R.string.err_mic)
                null
            }
            recording = false
            if (got != null && !closed) take(got)
        }
    }

    fun endRecording() {
        recorder?.going = false
    }

    fun open(uri: Uri) {
        stop()
        app.work(R.string.sound_reading) { b ->
            take(runInterruptible(Dispatchers.IO) { Sound.read(app.getApplication(), uri) { b.part = it } })
        }
    }

    private fun chosen() = Sound.part(checkNotNull(pcm), view + span.from, view + span.to)

    fun play() {
        if (playing) return stop()
        playing = true
        playJob = app.viewModelScope.launch {
            val ms = withContext(Dispatchers.Default) { Player.play(Sound.tidy(chosen())) }
            delay(ms + 60L)
            playing = false
        }
    }

    fun stop() {
        playJob?.cancel()
        Player.stop()
        playing = false
    }

    fun leave() {
        closed = true
        endRecording()
        stop()
        app.back()
    }

    fun use() {
        val p = chosen()
        leave()
        done(p)
    }

    fun remove() {
        leave()
        done(null)
    }

    companion object {
        /** Longest piece shown, so the handles stay easy to hit. */
        const val PIECE = 20_000
    }
}

private object OpenSound : OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>) =
        super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(Import.DISK, "primary:Music"))
}

@Composable
fun SoundScreen(p: SoundPick) {
    BackHandler { p.leave() }
    val c = LocalContext.current
    val pick = rememberLauncherForActivityResult(OpenSound) { it?.let(p::open) }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { if (it) p.record() else p.app.say(R.string.err_mic_no) }
    val record = {
        if (ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) p.record()
        else ask.launch(Manifest.permission.RECORD_AUDIO)
    }
    val choose = { pick.launch(arrayOf("audio/*", "application/ogg", "video/*")) }
    DisposableEffect(p) { onDispose { p.stop() } }

    Column(Modifier.fillMaxSize().background(Night).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Ic.X, stringResource(R.string.cancel), color = Color.White) { p.leave() }
            Text(stringResource(R.string.sound_title), Modifier.weight(1f).padding(start = 8.dp).title(), Color.White, 18.sp, fontWeight = FontWeight.Bold)
            BigButton(stringResource(R.string.done), Modifier.padding(end = 8.dp), Ic.CHECK, p.pcm != null && !p.recording) { p.use() }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp, 12.dp),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            val pcm = p.pcm
            if (p.recording) {
                Round(Ic.STOP, stringResource(R.string.sound_stop), Red, 1f + min(1f, p.level * 1.6f) * 0.25f) { p.endRecording() }
                Text(stringResource(R.string.seconds, p.soFar / 1000f), Modifier.padding(top = 24.dp), Color.White, 28.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.sound_recording), Modifier.padding(top = 6.dp), Pale, 14.sp, textAlign = TextAlign.Center)
            } else if (pcm != null) {
                Round(if (p.playing) Ic.STOP else Ic.PLAY, stringResource(if (p.playing) R.string.sound_stop else R.string.sound_play), Primary) { p.play() }
                Text(stringResource(R.string.seconds, p.span.length / 1000f), Modifier.padding(top = 18.dp), Color.White, 22.sp, fontWeight = FontWeight.Bold)
                val bars = remember(pcm, p.view) { Sound.wave(Sound.part(pcm, p.view, p.view + p.piece), 72) }
                RangeBar(p.span, Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(12.dp, 10.dp)) {
                    Canvas(Modifier.fillMaxSize()) {
                        val step = size.width / bars.size
                        bars.forEachIndexed { i, v ->
                            val h = max(2.dp.toPx(), v * size.height * 0.8f)
                            val x = (i + 0.5f) * step
                            drawLine(Color.White, Offset(x, (size.height - h) / 2), Offset(x, (size.height + h) / 2), step * 0.55f, StrokeCap.Round)
                        }
                    }
                }
                if (p.total > p.piece) Column(Modifier.widthIn(max = 560.dp)) {
                    NightSlider(stringResource(R.string.sound_where), p.view.toFloat(), 0f..(p.total - p.piece).toFloat(), "%d:%02d".format(p.view / 60_000, p.view / 1000 % 60), {}) { p.look(it.toInt()) }
                }
                Text(stringResource(R.string.sound_hint), Modifier.padding(top = 4.dp), Pale, 13.sp, textAlign = TextAlign.Center)
            } else {
                Round(Ic.MIC, stringResource(R.string.sound_record), Red, go = record)
                Text(stringResource(R.string.sound_record), Modifier.padding(top = 16.dp), Color.White, 18.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.sound_record_sub), Modifier.padding(top = 4.dp, bottom = 24.dp), Pale, 14.sp, textAlign = TextAlign.Center)
            }
            if (!p.recording) {
                Spacer(Modifier.height(18.dp))
                Column(Modifier.widthIn(max = 420.dp), Arrangement.spacedBy(10.dp)) {
                    if (pcm != null) BigButton(stringResource(R.string.sound_again), Modifier.fillMaxWidth(), Ic.MIC, fill = Night3, go = record)
                    BigButton(stringResource(R.string.sound_file), Modifier.fillMaxWidth(), Ic.NOTES, fill = Night3, go = choose)
                    if (p.had) BigButton(stringResource(R.string.sound_off), Modifier.fillMaxWidth(), Ic.TRASH, fill = Night3, ink = NightRed) { p.remove() }
                }
            }
        }
        Text(stringResource(R.string.sound_note), Modifier.fillMaxWidth().padding(20.dp, 12.dp), Pale, 13.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Round(icon: ImageVector, name: String, color: Color, swell: Float = 1f, go: () -> Unit) {
    Box(Modifier.size(124.dp), Alignment.Center) {
        Box(Modifier.size((96 * swell).dp).background(color.copy(alpha = 0.35f), CircleShape))
        Box(
            Modifier.size(92.dp).clip(CircleShape).background(color).clickable(role = Role.Button, onClick = go).semantics { contentDescription = name },
            Alignment.Center,
        ) { Icon(icon, 40.dp, Color.White) }
    }
}
