package br.com.butialabs.nobullsticker

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsTest {
    private val c: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val notes = c.getSharedPreferences("app", Context.MODE_PRIVATE)

    private fun speak(a: ActivityScenario<MainActivity>, tag: String) {
        a.onActivity { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag)) }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        SystemClock.sleep(1500)
    }

    @After fun clean() {
        notes.edit(commit = true) { remove("lock") }
        ActivityScenario.launch(MainActivity::class.java).use { speak(it, "") }
    }

    @Test fun speaksThePickedLanguage() {
        ActivityScenario.launch(MainActivity::class.java).use { a ->
            for ((tag, word) in listOf("pt-BR" to "Ajustes", "en" to "Settings", "pt-BR" to "Ajustes")) {
                speak(a, tag)
                a.onActivity { assertEquals(word, it.getString(R.string.tab_settings)) }
                val s = AppState(c.applicationContext as Application)
                s.say(R.string.tab_settings)
                assertEquals(word, s.note)
            }
        }
    }

    @Test fun locksOnOpening() {
        ActivityScenario.launch(MainActivity::class.java).use { a -> a.onActivity { assertFalse(it.lock.locked) } }
        notes.edit(commit = true) { putBoolean("lock", true) }
        ActivityScenario.launch(MainActivity::class.java).use { a ->
            a.onActivity { assertTrue(it.lock.locked) }
            a.recreate()
            a.onActivity {
                assertTrue(it.lock.locked)
                it.lock.turnOff()
            }
        }
    }

    @Test fun staysOpenWhenTurned() {
        notes.edit(commit = true) { putBoolean("lock", true) }
        ActivityScenario.launch(MainActivity::class.java).use { a ->
            a.onActivity { AppLock::class.java.getDeclaredMethod("setLocked", Boolean::class.java).apply { isAccessible = true }.invoke(it.lock, false) }
            a.recreate()
            a.onActivity { assertFalse(it.lock.locked) }
            a.moveToState(Lifecycle.State.CREATED)
            a.moveToState(Lifecycle.State.RESUMED)
            a.onActivity { assertFalse(it.lock.locked) }
        }
    }
}
