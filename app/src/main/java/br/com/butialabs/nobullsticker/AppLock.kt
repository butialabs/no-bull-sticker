package br.com.butialabs.nobullsticker

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity

/** Locks the app with the phone's own screen lock, on opening and after [AWAY_MS] in the background. */
class AppLock(private val activity: FragmentActivity, alreadyOpen: Boolean = false) {
    private val notes = activity.getSharedPreferences("app", Context.MODE_PRIVATE)

    var on by mutableStateOf(notes.getBoolean(KEY, false))
        private set

    var locked by mutableStateOf(on && !alreadyOpen)
        private set

    /** The lock is on, but the phone no longer has a screen lock. */
    var missing by mutableStateOf(false)
        private set

    private var leftAt = 0L
    private var asking = false

    val possible: Boolean
        get() = BiometricManager.from(activity).canAuthenticate(WAYS) == BiometricManager.BIOMETRIC_SUCCESS ||
            // Older phones may not count the PIN; having one is enough.
            activity.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    fun onStart() {
        hideFromRecents()
        if (on && leftTooLong(leftAt, SystemClock.elapsedRealtime())) locked = true
    }

    fun onStop() {
        leftAt = SystemClock.elapsedRealtime()
    }

    fun open() {
        missing = !possible
        if (locked && !missing) ask(R.string.lock_prompt) { locked = false }
    }

    /** Asks first, so nobody turns on a lock they can't open. */
    fun turnOn() = ask(R.string.lock_title) { keep(true) }

    fun turnOff() = keep(false)

    private fun keep(yes: Boolean) {
        on = yes
        notes.edit { putBoolean(KEY, yes) }
        hideFromRecents()
    }

    private fun hideFromRecents() {
        if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(!on)
    }

    private fun ask(title: Int, then: () -> Unit) {
        if (asking) return
        asking = true
        val answer = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                asking = false
                then()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                asking = false
            }
        }
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), answer)
            .authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(activity.getString(title)).setAllowedAuthenticators(WAYS).build())
    }

    companion object {
        const val AWAY_MS = 60_000L
        private const val KEY = "lock"
        private const val WAYS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

        /** Times are since boot; [leftAt] is 0 when the app hasn't been left. */
        fun leftTooLong(leftAt: Long, now: Long) = leftAt != 0L && now - leftAt > AWAY_MS
    }
}

/** A window of its own, because sheets and dialogs would show over a plain cover. */
@Composable
fun LockScreen(missing: Boolean, open: () -> Unit, leave: () -> Unit) = Dialog(
    leave, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
) {
    BackHandler(onBack = leave)
    LaunchedEffect(Unit) { open() }
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect {
        // This window doesn't inherit the bar colours of the one below.
        if (window != null) WindowCompat.getInsetsController(window, window.decorView).run {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
    }
    Column(Modifier.fillMaxSize().background(Color.White), Arrangement.Center, Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.ic_mark), null, Modifier.size(160.dp))
        Text(stringResource(R.string.lock_locked), color = InkColor, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (missing) Text(stringResource(R.string.lock_none), Modifier.padding(24.dp, 8.dp), Ink2, 14.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        BigButton(stringResource(R.string.lock_open), icon = Ic.LOCK, go = open)
    }
}
