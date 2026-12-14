package br.com.butialabs.nobullsticker

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.VideoView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Checks names, states and sizes through the accessibility tree. */
@RunWith(AndroidJUnit4::class)
class ScreensTest {
    private val ins: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var a: MainActivity
    private val made = ArrayList<String>()
    private val density get() = a.resources.displayMetrics.density

    private val still by lazy {
        Webp.still(Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also { Canvas(it).drawCircle(256f, 256f, 150f, Paint().apply { color = Color.RED }) })
    }

    private fun pack(name: String, n: Int, moving: Boolean = false): Pack {
        val p = Store.newPack(name, moving)
        made += p.id
        repeat(n) { Store.add(p.id, still) }
        return Store[p.id]!!
    }

    @Before fun open() {
        a = ins.startActivitySync(Intent(ins.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
        SystemClock.sleep(1000)
    }

    @After fun close() {
        ins.runOnMainSync { a.finish() }
        Store.removePacks(made.toSet())
    }

    private fun t(id: Int, vararg x: Any) = a.getString(id, *x)
    private fun n(id: Int, n: Int) = a.resources.getQuantityString(id, n, n)

    private fun nodes(): List<AccessibilityNodeInfo> {
        fun under(x: AccessibilityNodeInfo): List<AccessibilityNodeInfo> = listOf(x) + (0 until x.childCount).mapNotNull(x::getChild).flatMap(::under)
        // Compose only notifies real screen readers, so the cache can be stale. Setting serviceInfo clears it.
        if (android.os.Build.VERSION.SDK_INT >= 34) ins.uiAutomation.clearCache() else ins.uiAutomation.serviceInfo = ins.uiAutomation.serviceInfo
        repeat(50) {
            ins.uiAutomation.rootInActiveWindow?.takeIf { it.packageName == a.packageName }?.let { r -> return under(r).filter { it.isVisibleToUser } }
            SystemClock.sleep(100)
        }
        error("No window")
    }

    private fun AccessibilityNodeInfo.says(): String {
        val own = listOfNotNull(contentDescription, text, if (android.os.Build.VERSION.SDK_INT >= 26) hintText else null).joinToString(" ")
        return (listOf(own) + (0 until childCount).mapNotNull(::getChild).map { it.says() }).filter { it.isNotBlank() }.joinToString(" ")
    }

    private fun find(words: String, what: (AccessibilityNodeInfo) -> Boolean = { it.isClickable }): AccessibilityNodeInfo? =
        // The grip's name also has the pack's name.
        nodes().filter { what(it) && (words.startsWith(grip) || it.contentDescription?.startsWith(grip) != true) && it.says().contains(words) }.minByOrNull { it.says().length }

    private val grip get() = t(R.string.order_of, "").trim()

    private fun wait(words: String, what: (AccessibilityNodeInfo) -> Boolean = { it.isClickable }): AccessibilityNodeInfo {
        repeat(50) {
            find(words, what)?.let { return it }
            SystemClock.sleep(100)
        }
        error("\"$words\" isn't there: " + nodes().map { it.says() }.filter { it.isNotBlank() }.distinct())
    }

    private fun gone(words: String, what: (AccessibilityNodeInfo) -> Boolean = { it.isClickable }) {
        repeat(30) {
            if (find(words, what) == null) return
            SystemClock.sleep(100)
        }
        error("\"$words\" is still there")
    }

    private fun tap(words: String) {
        // The node may be gone if the screen is still changing.
        repeat(2) {
            if (wait(words).performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                ins.waitForIdleSync()
                return SystemClock.sleep(600)
            }
            SystemClock.sleep(500)
        }
        act(wait(words), AccessibilityNodeInfo.ACTION_CLICK)
    }
    private fun hold(words: String) = act(wait(words), AccessibilityNodeInfo.ACTION_LONG_CLICK)

    private fun act(x: AccessibilityNodeInfo, action: Int, with: Bundle? = null) {
        assertTrue(x.says(), x.performAction(action, with))
        ins.waitForIdleSync()
        SystemClock.sleep(600)
    }

    /** Everything that can be touched has a name and is big enough to be hit. */
    private fun check(screen: String) {
        val all = nodes()
        val bad = all.filter { it.isClickable || it.isCheckable || it.isLongClickable || it.rangeInfo != null }.mapNotNull { x ->
            val r = Rect().also(x::getBoundsInScreen)
            // Items cut off at the edge report neither their real size nor their full name.
            val cut = generateSequence(x.parent) { it.parent }.filter { it.isScrollable }.map { Rect().also(it::getBoundsInScreen) }
                .any { e -> r.left < e.left + 4 || r.right > e.right - 4 || r.top < e.top + 4 || r.bottom > e.bottom - 4 }
            if (cut) return@mapNotNull null
            val w = r.width() / density
            val h = r.height() / density
            when {
                x.says().isBlank() -> "no name: $r ${x.className}"
                w < 47.5f || h < 47.5f -> "${x.says()}: ${w}x$h"
                else -> null
            }
        }
        assertEquals(screen, emptyList<String>(), bad)
        assertTrue("$screen has no title", android.os.Build.VERSION.SDK_INT < 28 || screen.startsWith("editor") || all.any { it.isHeading })
    }

    @Test fun choosingPacks() {
        val x = pack("Alpha", 2)
        val y = pack("Beta", 3)
        val z = pack("Gamma", 1, true)
        hold("Alpha")
        assertTrue(a.state.packPicks.on)
        assertTrue(wait("Alpha") { it.isCheckable }.isChecked)
        assertFalse(wait("Beta") { it.isCheckable }.isChecked)
        wait(n(R.plurals.packs_picked, 1)) { true }
        assertNull(find(t(R.string.merge_go)))
        assertNotNull(find(t(R.string.delete)))
        check("packs, one picked")
        tap("Gamma")
        wait(t(R.string.merge_kinds)) { true }
        assertFalse(wait(t(R.string.merge_go)).isEnabled)
        tap("Gamma")
        tap("Beta")
        wait(n(R.plurals.packs_picked, 2)) { true }
        tap(t(R.string.merge_go))
        SystemClock.sleep(1000)
        check("merging")
        act(wait("Beta") { it.isCheckable }, AccessibilityNodeInfo.ACTION_CLICK)
        tap(t(R.string.merge_go))
        SystemClock.sleep(1000)
        assertFalse(a.state.packPicks.on)
        assertEquals(5, Store[y.id]!!.stickers.size)
        assertNull(Store[x.id])
        tap(t(R.string.pick))
        wait(t(R.string.pick_packs)) { true }
        tap(t(R.string.pick_all))
        assertEquals(Store.packs.size, a.state.packPicks.among(Store.packs.map { it.id }).size)
        tap(t(R.string.pick_stop))
        assertFalse(a.state.packPicks.on)
        hold("Gamma")
        tap(t(R.string.delete))
        tap(t(R.string.delete))
        SystemClock.sleep(500)
        assertNull(Store[z.id])
        assertFalse(Store.file(z.stickers[0].id).exists())
        assertNotNull(Store[y.id])
    }

    @Test fun choosingStickers() {
        val x = pack("Alpha", 5)
        val y = pack("Beta", 1)
        tap("Alpha")
        check("pack")
        hold(t(R.string.sticker_n, 2))
        tap(t(R.string.sticker_n, 4))
        wait(n(R.plurals.stickers_picked, 2)) { true }
        check("pack, two picked")
        tap(t(R.string.move_go))
        tap("Beta")
        SystemClock.sleep(500)
        assertEquals(y.stickers + listOf(x.stickers[1], x.stickers[3]), Store[y.id]!!.stickers)
        assertFalse(a.state.stickerPicks.on)
        tap(t(R.string.pick))
        tap(t(R.string.pick_all))
        tap(t(R.string.sticker_n, 1))
        tap(t(R.string.delete))
        tap(t(R.string.delete))
        SystemClock.sleep(500)
        assertEquals(listOf(x.stickers[0]), Store[x.id]!!.stickers)
        assertFalse(Store.file(x.stickers[2].id).exists())
        hold(t(R.string.sticker_n, 1))
        ins.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        SystemClock.sleep(800)
        assertFalse(a.state.stickerPicks.on)
        assertTrue(a.state.screens.last() is Screen.OnePack)
    }

    private fun swipe(x0: Float, y0: Float, x1: Float, y1: Float, stay: Long = 0) {
        val from = SystemClock.uptimeMillis()
        fun send(what: Int, x: Float, y: Float) = MotionEvent.obtain(from, SystemClock.uptimeMillis(), what, x, y, 0).let {
            it.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            ins.uiAutomation.injectInputEvent(it, true)
            it.recycle()
        }
        send(MotionEvent.ACTION_DOWN, x0, y0)
        for (i in 1..30) {
            SystemClock.sleep(16)
            send(MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * i / 30, y0 + (y1 - y0) * i / 30)
        }
        SystemClock.sleep(stay)
        send(MotionEvent.ACTION_UP, x1, y1)
        ins.waitForIdleSync()
        SystemClock.sleep(900)
    }

    private fun AccessibilityNodeInfo.box() = Rect().also(::getBoundsInScreen)

    private fun order() = Store.packs.filter { it.id in made }.map { it.name }

    @Test fun packsChangePlaces() {
        for (n in listOf("Delta", "Gamma", "Beta", "Alpha")) pack(n, 2)
        SystemClock.sleep(800)
        check("packs with grips")
        fun grip(n: String) = wait(t(R.string.order_of, n)).box()
        val (from, to) = grip("Alpha") to grip("Gamma")
        swipe(from.exactCenterX(), from.exactCenterY(), from.exactCenterX(), to.exactCenterY() + 30)
        assertEquals(listOf("Beta", "Gamma", "Alpha", "Delta"), order())
        swipe(from.exactCenterX(), from.exactCenterY(), from.exactCenterX(), from.exactCenterY(), 900)
        assertFalse(a.state.packPicks.on)
        tap(t(R.string.move_bottom))
        assertEquals(listOf("Gamma", "Alpha", "Delta", "Beta"), order())
        val card = wait("Delta") { it.isLongClickable }
        act(card, card.actionList.first { it.label == t(R.string.move_up) }.id)
        assertEquals(listOf("Gamma", "Delta", "Alpha", "Beta"), order())
        hold("Delta")
        assertTrue(a.state.packPicks.on)
        gone(t(R.string.order_of, "Delta"))
    }

    /** With more packs than fit, the list scrolls along with what is held at its edge. */
    @Test fun packsGoAllTheWay() {
        for (i in 12 downTo 1) pack("P$i.", 1)
        SystemClock.sleep(800)
        val g = wait(t(R.string.order_of, "P1.")).box()
        val h = a.resources.displayMetrics.heightPixels
        swipe(g.exactCenterX(), g.exactCenterY(), g.exactCenterX(), h * 0.74f, 6000)
        assertEquals((2..12).map { "P$it." } + "P1.", order())
        gone("P2.") { it.isLongClickable }
        swipe(a.resources.displayMetrics.widthPixels - 12f, h * 0.7f, a.resources.displayMetrics.widthPixels - 12f, 60f)
        wait("P2.") { it.isLongClickable }
    }

    @Test fun choosesFromHundreds() {
        val p = pack("Alpha", 1)
        val file = android.net.Uri.fromFile(Store.file(p.stickers[0].id))
        fun group(n: Int, name: String) = Group(name, "", false, false, List(n) { Found(file, false) })
        val pick = ImportPick(a.state, Import.Looked(listOf(group(300, "Big"), group(31, "Small"), group(5, "Last")), false))
        ins.runOnMainSync { a.state.screens += Screen.Incoming(pick) }
        SystemClock.sleep(1500)
        check("choosing what to import")
        val m = a.resources.displayMetrics
        val split = a.resources.getQuantityString(R.plurals.import_split, 2, Store.MOST, 2)
        assertNull(find("Last") { true })
        val top = wait(t(R.string.back)).box().bottom
        swipe(m.widthPixels - 12f, top + 28 * density, m.widthPixels - 12f, m.heightPixels - 20f)
        wait("Last") { true }
        ins.runOnMainSync { pick.all(pick.found.groups[1], true) }
        wait(split) { true }
        ins.runOnMainSync { pick.flip(pick.found.groups[1].items[0]) }
        gone(split) { true }
        ins.runOnMainSync { pick.flip(pick.found.groups[1].items[0]) }
        pick.found.groups[1].let { wait(n(R.plurals.import_n, it.items.size)) }
        val before = Store.packs.map { it.id }.toSet()
        tap(n(R.plurals.import_n, 31))
        repeat(50) { if (a.state.busy != null) SystemClock.sleep(200) }
        val new = Store.packs.filter { it.id !in before }.also { l -> made += l.map { it.id } }
        assertEquals(listOf("Small" to 28, "Small 2" to 3), new.map { it.name to it.stickers.size })
        assertEquals(a.resources.getQuantityString(R.plurals.imported_packs, 31, 31, 2), a.state.note)
    }

    @Test fun repeatsGo() {
        val x = pack("Alpha", 3)
        val y = pack("Beta", 2)
        tap("Alpha")
        tap(t(R.string.repeats_find))
        wait(n(R.plurals.n_alike, 3)) { true }
        check("repeats in one pack")
        tap(n(R.plurals.delete_n, 2))
        tap(t(R.string.delete))
        assertEquals(listOf(x.stickers[0]), Store[x.id]!!.stickers)
        assertTrue(a.state.screens.last() is Screen.OnePack)
        ins.runOnMainSync { a.state.back() }
        SystemClock.sleep(600)
        // The phone may have other packs.
        lateinit var pick: RepeatPick
        val found = kotlinx.coroutines.runBlocking { Repeats.find(Store.packs.filter { it.id in made }) {} }
        ins.runOnMainSync {
            pick = RepeatPick(a.state, found, null)
            a.state.screens += Screen.Repeated(pick)
        }
        wait(t(R.string.repeats_copies))
        check("repeats in all packs")
        // Only the second copy in the same pack is preselected.
        assertEquals(1, pick.on.size)
        tap(t(R.string.repeats_copies))
        assertEquals(2, pick.on.size)
        ins.runOnMainSync { pick.found[0].all.forEach { if (it.sticker.id !in pick.on) pick.flip(it) } }
        wait(t(R.string.repeats_gone)) { true }
        tap(t(R.string.import_none).takeIf { pick.copies(pick.found[0]) } ?: t(R.string.repeats_copies))
        tap(n(R.plurals.delete_n, 2))
        tap(t(R.string.delete))
        assertEquals(1, Store[x.id]!!.stickers.size + Store[y.id]!!.stickers.size)
    }

    @Test fun homeScreens() {
        pack("Alpha", 3)
        SystemClock.sleep(500)
        check("packs")
        tap(t(R.string.import_title))
        wait(t(R.string.import_whatsapp))
        check("import")
        tap(t(R.string.tab_settings))
        check("settings")
        tap(t(R.string.language))
        assertTrue(wait("English") { it.isClickable }.isEnabled)
        assertNotNull(nodes().find { it.isChecked && it.says().isNotBlank() })
    }

    @Test fun blankNamesAreMadeUp() {
        assertEquals("Alpha", a.nameOr(" Alpha "))
        val before = Store.packs.map { it.id }.toSet()
        tap(t(R.string.new_pack))
        tap(t(R.string.create))
        val p = Store.packs.single { it.id !in before }.also { made += it.id }
        assertTrue(p.name.isNotBlank())
        tap(t(R.string.pack_details))
        act(wait(t(R.string.pack_name)) { it.isEditable }, AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "") })
        tap(t(R.string.save))
        val now = Store[p.id]!!.name
        assertTrue(now, now.isNotBlank() && now != p.name)
        assertNull(find(t(R.string.whatsapp_open)))
    }

    @Test fun editorPanels() {
        lateinit var e: Editor
        ins.runOnMainSync {
            a.state.edit()
            e = (a.state.screens.last() as Screen.Edit).editor
            e.add(Layer.decoration(Emoji.picture(0, 512)))
        }
        SystemClock.sleep(1000)
        check("editor, layer")
        for (p in listOf(R.string.tool_text, R.string.tool_emoji, R.string.tool_stickers)) {
            tap(t(p))
            SystemClock.sleep(800)
            check("editor, ${t(p)}")
            ins.runOnMainSync { e.show(null) }
            SystemClock.sleep(500)
        }
        // The switch row, not the tool with the same name.
        fun switch() = wait(t(R.string.border)) { it.isCheckable && Rect().also(it::getBoundsInScreen).width() > a.resources.displayMetrics.widthPixels / 2 }
        tap(t(R.string.border))
        assertEquals(Edge(), e.doc.border)
        assertTrue(switch().isChecked)
        check("editor, border")
        val steps = e.undo.size
        act(wait(t(R.string.border_size)) { it.rangeInfo != null }, AccessibilityAction.ACTION_SET_PROGRESS.id, Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 20f) })
        assertEquals(20f, e.doc.border!!.size, 0.5f)
        assertEquals(steps + 1, e.undo.size)
        tap(t(R.string.border_color, a.resources.getStringArray(R.array.edge_colors)[3]))
        assertEquals(EDGES[3], e.doc.border!!.color)
        val set = e.doc.border
        act(switch(), AccessibilityNodeInfo.ACTION_CLICK)
        assertNull(e.doc.border)
        act(switch(), AccessibilityNodeInfo.ACTION_CLICK)
        assertEquals(set, e.doc.border)
        ins.runOnMainSync { repeat(4) { e.step(false) } }
        assertEquals(Edge(), e.doc.border)
    }

    private fun video(v: View = a.window.decorView): VideoView? =
        v as? VideoView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { video(g.getChildAt(it)) } }

    /** The sample has a key frame only every five seconds. */
    @Test fun previewRepeatsTheChosenPart() {
        val f = File(a.cacheDir, "gop5.mp4").apply { writeBytes(ins.context.assets.open("gop5.mp4").use { it.readBytes() }) }
        lateinit var t: Trim
        ins.runOnMainSync {
            a.state.edit()
            val e = (a.state.screens.last() as Screen.Edit).editor
            t = Trim(e, Video(a, Uri.fromFile(f)))
            t.sound = true
            e.trim = t
        }
        SystemClock.sleep(3000)
        for (by in listOf(3000, 4000)) {
            ins.runOnMainSync { t.span.slide(by) }
            SystemClock.sleep(1500)
            val at = List(130) {
                SystemClock.sleep(100)
                var x = 0
                ins.runOnMainSync { x = video()!!.currentPosition }
                x
            }
            val part = "${t.span.from}..${t.span.to}: $at"
            assertTrue("starts early $part", at.min() >= t.span.from - 250)
            assertTrue("never gets to the end $part", at.max() >= t.span.to - 400)
            assertTrue("goes past the end $part", at.max() <= t.span.to + 400)
            assertTrue("doesn't repeat $part", at.zipWithNext().count { (x, y) -> y < x - 3000 } >= 2)
        }
        ins.runOnMainSync { t.cancel() }
        SystemClock.sleep(500)
    }

    @Test fun sharingSaysTheSoundStays() {
        val p = pack("Som", 3)
        Store.setSound(p.id, p.stickers[0].id, Sound.pack(a, ShortArray(Sound.RATE) { (it % 100 * 80).toShort() }))
        tap("Som")
        tap(t(R.string.sticker_n, 1))
        tap(t(R.string.share))
        wait(t(R.string.share_silent_text)) { true }
        assertTrue(wait(t(R.string.to_whatsapp)).isEnabled)
        wait(t(R.string.share_silent))
    }

    @Test fun movesLayersWithoutDragging() {
        lateinit var e: Editor
        ins.runOnMainSync {
            a.state.edit()
            e = (a.state.screens.last() as Screen.Edit).editor
            repeat(2) { e.add(Layer.decoration(Emoji.picture(it, 512))) }
        }
        SystemClock.sleep(1000)
        fun canvas() = wait(t(R.string.canvas)) { it.contentDescription == t(R.string.canvas) }
        fun go(id: Int) = act(canvas(), canvas().actionList.first { it.label == t(id) }.id)
        val (first, second) = e.doc.layers
        go(R.string.layer_next)
        assertEquals(first.id, e.sel)
        go(R.string.layer_right)
        assertEquals(first.x + 20, e.doc[first.id]!!.x, 0.01f)
        assertEquals(second.x, e.doc[second.id]!!.x, 0.01f)
        ins.runOnMainSync { e.step(false) }
        assertEquals(first.x, e.doc[first.id]!!.x, 0.01f)
    }
}
