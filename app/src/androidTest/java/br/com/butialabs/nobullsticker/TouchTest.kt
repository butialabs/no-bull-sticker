package br.com.butialabs.nobullsticker

import android.app.Instrumentation
import android.content.ContentValues
import android.content.Intent
import android.os.SystemClock
import android.provider.MediaStore
import android.view.InputDevice
import android.view.MotionEvent
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class TouchTest {
    private val ins: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var a: MainActivity
    private lateinit var e: Editor

    @Before fun open() {
        a = ins.startActivitySync(Intent(ins.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
        onUi {
            a.state.edit()
            e = (a.state.screens.last() as Screen.Edit).editor
            e.add(Layer.decoration(Emoji.picture(0, 512)))
        }
        SystemClock.sleep(1500)
    }

    @After fun close() = onUi { a.finish() }

    private fun onUi(f: () -> Unit) = ins.runOnMainSync(f)

    private fun canvas(): android.graphics.Rect {
        fun find(x: AccessibilityNodeInfo): AccessibilityNodeInfo? =
            if (x.contentDescription == ins.targetContext.getString(R.string.canvas)) x else (0 until x.childCount).firstNotNullOfOrNull { i -> x.getChild(i)?.let(::find) }
        // Slow phones need a moment.
        repeat(50) {
            ins.uiAutomation.rootInActiveWindow?.let(::find)?.let { n -> return android.graphics.Rect().also(n::getBoundsInScreen) }
            SystemClock.sleep(200)
        }
        error("No canvas on the screen")
    }

    private val dp get() = a.resources.displayMetrics.density

    /** Middle of the sticker and the size of one canvas unit. */
    private fun middle(): Pair<Offset, Float> {
        val r = canvas()
        val tall = r.height() - FOOT * dp
        return Offset(r.exactCenterX(), r.top + tall / 2) to min(r.width().toFloat(), tall) / CANVAS
    }

    private fun move(steps: Int, vararg paths: (Float) -> Offset) {
        val t0 = SystemClock.uptimeMillis()
        fun send(action: Int, n: Int, at: Float) {
            val p = Array(n) { i -> PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val c = Array(n) { i -> PointerCoords().apply { paths[i](at).let { x = it.x; y = it.y }; pressure = 1f; size = 1f } }
            val ev = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), action, n, p, c, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            assertTrue(ins.uiAutomation.injectInputEvent(ev, true))
            ev.recycle()
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        send(MotionEvent.ACTION_DOWN, 1, 0f)
        if (paths.size > 1) send(MotionEvent.ACTION_POINTER_DOWN or second, 2, 0f)
        for (i in 1..steps) {
            SystemClock.sleep(16)
            send(MotionEvent.ACTION_MOVE, paths.size, i / steps.toFloat())
        }
        if (paths.size > 1) send(MotionEvent.ACTION_POINTER_UP or second, 2, 1f)
        send(MotionEvent.ACTION_UP, 1, 1f)
        ins.waitForIdleSync()
        SystemClock.sleep(300)
    }

    private val only get() = e.doc.layers.single()

    @Test fun oneFingerDrags() {
        val (m, k) = middle()
        val (x, y) = only.x to only.y
        move(30, { m + Offset(60 * k, 40 * k) * it })
        assertEquals(x + 60, only.x, 14f)
        assertEquals(y + 40, only.y, 14f)
        assertEquals(2, e.undo.size)
        onUi { e.step(false) }
        assertEquals(x, only.x, 0.01f)
    }

    /** With a border everything is a little smaller, and the finger still has to stay on it. */
    @Test fun dragsWithBorder() {
        onUi { e.border(true) }
        SystemClock.sleep(500)
        val (m, whole) = middle()
        val k = whole * Edge().shrink
        val (x, y) = only.x to only.y
        move(30, { m + Offset(60 * k, 40 * k) * it })
        assertEquals(x + 60, only.x, 14f)
        assertEquals(y + 40, only.y, 14f)
        assertEquals(Edge(), e.doc.border)
        onUi { e.step(false); e.step(false) }
        assertNull(e.doc.border)
    }

    @Test fun twoFingersResizeAndTurn() {
        val (m, k) = middle()
        val s = only.scale
        fun at(side: Int): (Float) -> Offset = { t ->
            val r = (40 + 40 * t) * k * side
            val g = Math.toRadians(50.0 * t)
            m + Offset((cos(g) * r).toFloat(), (sin(g) * r).toFloat())
        }
        move(40, at(1), at(-1))
        assertEquals(s * 2, only.scale, s * 0.2f)
        assertEquals(50f, only.turn, 9f)
        assertEquals(CANVAS / 2, only.x, 12f)
    }

    @Test fun binTakesItAway() {
        val (m, _) = middle()
        val bin = Offset(m.x, canvas().bottom - 24 * dp)
        move(40, { m + (bin - m) * it })
        assertTrue(e.doc.layers.isEmpty())
        assertNull(e.sel)
        onUi { e.step(false) }
        assertEquals(1, e.doc.layers.size)
    }

    @Test fun sharedPhotoOpens() {
        val c = ins.targetContext
        val uri = c.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, "shared-test.png"); put(MediaStore.Images.Media.MIME_TYPE, "image/png") },
        )!!
        try {
            c.contentResolver.openOutputStream(uri)!!.use { it.write(Store.png(Emoji.picture(3, 900))) }
            c.startActivity(
                Intent(Intent.ACTION_SEND).setClass(c, MainActivity::class.java).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            var got: Editor? = null
            repeat(50) {
                SystemClock.sleep(200)
                onUi { got = (a.state.screens.last() as? Screen.Edit)?.editor?.takeIf { it !== e && it.adjust != null } }
                if (got != null) return@repeat
            }
            assertEquals(900, got!!.adjust!!.original.width)
        } finally {
            c.contentResolver.delete(uri, null, null)
        }
    }

    @Test fun lettingGoOutsideGoesBack() {
        val (m, k) = middle()
        val y = only.y
        move(30, { m + Offset(0f, -(CANVAS / 2 + 12) * k) * it })
        assertEquals(y, only.y, 0.01f)
        assertEquals(1, e.doc.layers.size)
    }
}
