package br.com.butialabs.nobullsticker

import android.content.Context
import android.media.MediaCodec
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import java.nio.ByteBuffer

/** Null on failure. Unlike `runCatching`, cancellation is rethrown. */
inline fun <T> attempt(f: () -> T): T? = try {
    f()
} catch (e: CancellationException) {
    throw e
} catch (e: InterruptedException) {
    throw e
} catch (_: Exception) {
    null
} catch (_: OutOfMemoryError) {
    null
}

/** This context in the language picked in Settings, which the app context ignores before Android 13. */
fun Context.spoken(): Context = ContextCompat.getContextForLanguage(this)

fun Context.nameOr(name: String): String = name.trim().ifEmpty {
    val c = spoken()
    val things = c.resources.getStringArray(R.array.name_things)
    val looks = c.resources.getStringArray(R.array.name_looks)
    val taken = Store.packs.map { it.name }.toHashSet()
    fun roll() = c.getString(R.string.name_random, things.random(), looks.random())
    generateSequence(::roll).take(50).firstOrNull { it !in taken } ?: roll()
}

internal fun MediaCodec.input(i: Int): ByteBuffer = checkNotNull(getInputBuffer(i))
internal fun MediaCodec.output(i: Int): ByteBuffer = checkNotNull(getOutputBuffer(i))
