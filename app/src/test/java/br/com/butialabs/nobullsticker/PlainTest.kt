package br.com.butialabs.nobullsticker

import kotlinx.coroutines.CancellationException
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs on the JVM. */
class PlainTest {
    @Test fun namesTheFile() {
        assertEquals("familia-silva", Store.slug("  Família Silva! 😀"))
        assertEquals("zoeira-do-joao-2", Store.slug("Zoeira_do/João...2"))
        assertEquals("amor", Store.slug("❤️ Amor ❤️"))
        assertEquals("мои-стикеры", Store.slug("Мои стикеры"))
        assertEquals("stickers", Store.slug("😀😀"))
        assertEquals(60, Store.slug("a".repeat(128)).length)
    }

    @Test fun sharesOutStickers() {
        for (n in listOf(0, 1, 2, 3, 30, 31, 32, 33, 60, 61, 72, 2000)) {
            val l = Import.sizes(n)
            assertEquals(n, l.sum())
            assertTrue("$n: $l", l.all { it <= Store.MOST && (n < Store.FEWEST || it >= Store.FEWEST) })
            assertEquals((n + 29) / 30, l.size)
        }
        assertEquals(listOf(30, 28, 3), Import.sizes(61))
        assertEquals(listOf(30, 30, 12), Import.sizes(72))
    }

    @Test fun locksAfterAMinuteAway() {
        assertFalse("never left", AppLock.leftTooLong(0, 10_000_000))
        assertFalse(AppLock.leftTooLong(5_000, 5_000 + AppLock.AWAY_MS))
        assertTrue(AppLock.leftTooLong(5_000, 5_001 + AppLock.AWAY_MS))
    }

    @Test fun beingCalledOffIsNoFailure() {
        assertEquals(1, attempt { 1 })
        assertNull(attempt<Int> { error("no") })
        assertNull(attempt<Int> { throw OutOfMemoryError() })
        assertThrows(InterruptedException::class.java) { attempt<Int> { throw InterruptedException() } }
        assertThrows(CancellationException::class.java) { attempt<Int> { throw CancellationException() } }
    }

    /** WCAG 2.2 contrast ratio. */
    private fun contrast(a: Color, b: Color): Float {
        val (x, y) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (x + 0.05f) / (y + 0.05f)
    }

    @Test fun coloursCanBeToldApart() {
        // Text.
        for ((ink, back) in listOf(
            InkColor to Color.White, InkColor to PaleBlue, Ink2 to Color.White, Ink2 to PaleBlue, Ink2 to SoftBlue, PrimaryDark to SoftBlue, PrimaryDark to PaleBlue,
            Primary to Color.White, Color.White to Primary, RedInk to Color.White, Color.White to InkColor, NightRed to InkColor, NightRed to Night3,
            Pale to Night, Pale to Night2, Color.White to Night3, NightBlue to Night2, Orange to Night, Color.White to Color(0xFF6A6A6A),
        )) assertTrue("$ink on $back: ${contrast(ink, back)}", contrast(ink, back) >= 4.5f)
        // Controls.
        for ((line, back) in listOf(
            LineColor to Color.White, LineColor to PaleBlue, Ink2 to Color.White, Off to Color.White, Primary to SoftBlue, NightBlue to Night, NightBlue to Night2, NightBlue to Night3,
            NightLine to Night2, Color(0xFF777777) to Night2,
        )) assertTrue("$line on $back: ${contrast(line, back)}", contrast(line, back) >= 3f)
    }
}
