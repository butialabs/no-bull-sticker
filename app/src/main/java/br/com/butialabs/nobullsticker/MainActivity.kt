package br.com.butialabs.nobullsticker

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.IntentCompat
import kotlinx.coroutines.delay

class MainActivity : AppCompatActivity() {
    val state: AppState by viewModels()
    lateinit var lock: AppLock
        private set

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        // Rotation and language changes recreate the activity; those don't ask again.
        lock = AppLock(this, saved?.getBoolean(OPEN) == true)
        if (saved == null) opened(intent)
        setContent { NoBullTheme { Root(state, this) } }
    }

    override fun onStart() {
        super.onStart()
        lock.onStart()
    }

    override fun onStop() {
        super.onStop()
        lock.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Only for a recreation in place. After the process dies, the lock asks again.
        outState.putBoolean(OPEN, !lock.locked && isChangingConfigurations)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        opened(intent)
    }

    /** A picture or video sent here from another app starts a new sticker; a pack file is offered. */
    private fun opened(i: Intent?) {
        // Reopening from Recents delivers the old intent again.
        if (i == null || i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val uri = when (i.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_VIEW -> i.data
            else -> null
        } ?: return
        if (uri.scheme != "content") return
        val media = i.type?.let { it.startsWith("image/") || it.startsWith("video/") } == true
        if (i.action == Intent.ACTION_SEND && media) state.edit { it.open(uri) } else state.offer(uri)
    }

    private companion object {
        const val OPEN = "open"
    }
}

@Composable
private fun Root(s: AppState, a: MainActivity) {
    val now = s.screens.last()
    val dark = now is Screen.Edit || now is Screen.Sounds
    LaunchedEffect(dark) {
        val clear = android.graphics.Color.TRANSPARENT
        val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        a.enableEdgeToEdge(style, style)
    }
    val kept = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize().background(Color.White)) {
        when (now) {
            is Screen.Home -> kept.SaveableStateProvider("home") { HomeScreen(s, a.lock) }
            is Screen.OnePack -> kept.SaveableStateProvider("pack/${now.id}") { PackScreen(s, now.id) }
            is Screen.Edit -> EditorScreen(now.editor)
            is Screen.Sounds -> SoundScreen(now.pick)
            is Screen.Incoming -> ImportScreen(now.pick)
            is Screen.Repeated -> RepeatsScreen(now.pick)
        }
        s.note?.let { n ->
            val time = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(3500, containsText = true) ?: 3500
            LaunchedEffect(n) {
                delay(time)
                s.note = null
            }
            Text(
                n,
                Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(start = 16.dp, end = 16.dp, bottom = 152.dp)
                    .background(InkColor, RoundedCornerShape(14.dp)).clickable { s.note = null }.padding(18.dp, 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                Color.White, 14.sp, textAlign = TextAlign.Center,
            )
        }
    }
    if (a.lock.locked) {
        LockScreen(a.lock.missing, a.lock::open) { a.moveTaskToBack(true) }
        // What follows would open over the lock, so it waits.
        return
    }
    s.offered?.let { OfferDialog(it, s::answer) }
    s.busy?.let { b ->
        Dialog({}, DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
            Column(Modifier.background(Color.White, RoundedCornerShape(20.dp)).padding(28.dp, 24.dp, 28.dp, 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(b.what), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = InkColor)
                Box(Modifier.padding(top = 18.dp, bottom = 10.dp)) {
                    if (b.part < 0) CircularProgressIndicator() else LinearProgressIndicator({ b.part }, Modifier.width(220.dp), drawStopIndicator = {})
                }
                TextButton({ s.stopWork() }) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}
