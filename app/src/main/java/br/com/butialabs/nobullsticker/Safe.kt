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

internal fun MediaCodec.input(i: Int): ByteBuffer = checkNotNull(getInputBuffer(i))
internal fun MediaCodec.output(i: Int): ByteBuffer = checkNotNull(getOutputBuffer(i))
