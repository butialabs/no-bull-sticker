package br.com.butialabs.nobullsticker.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import br.com.butialabs.nobullsticker.Doc
import br.com.butialabs.nobullsticker.Edge
import br.com.butialabs.nobullsticker.Effect
import br.com.butialabs.nobullsticker.Emoji
import br.com.butialabs.nobullsticker.Frames
import br.com.butialabs.nobullsticker.Layer
import br.com.butialabs.nobullsticker.Render
import br.com.butialabs.nobullsticker.Sound
import br.com.butialabs.nobullsticker.Store
import br.com.butialabs.nobullsticker.TextSpec
import br.com.butialabs.nobullsticker.Webp
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/** Replaces every pack with demo ones: `--es lang en` or `pt`; `--ei times 5` makes five of each. */
class DemoReceiver : BroadcastReceiver() {
    private class Make(val emoji: String, val words: String, val ink: Int, val face: Int, val extra: Int? = null)

    override fun onReceive(context: Context, intent: Intent) {
        val pt = intent.getStringExtra("lang") == "pt"
        val times = intent.getIntExtra("times", 1)
        val going = goAsync()
        thread {
            try {
                fill(context.applicationContext, pt)
                val one = Store.packs
                for (n in 2..times) for (p in one.reversed()) {
                    val copy = Store.newPack("${p.name} $n", p.moving)
                    p.stickers.forEach { Store.add(copy.id, Store.file(it.id).readBytes()) }
                }
                if (times > 1) Log.i("NoBull", "demo copied")
            } catch (e: Exception) {
                Log.e("NoBull", "demo", e)
            } finally {
                going.finish()
            }
        }
    }

    private fun fill(c: Context, pt: Boolean) {
        fun t(en: String, br: String) = if (pt) br else en
        Store.packs.forEach { Store.removePack(it.id) }
        Store.author = "Ana"
        pack(
            t("Work", "Trabalho"),
            Make("🐢", t("on my way", "tô indo"), 7, 6), Make("😴", t("meeting", "reunião"), 8, 12),
            Make("🔥", t("it's fine", "tudo bem"), 2, 13), Make("🚀", t("shipped", "entregue"), 0, 2), Make("👻", t("offline", "sumi"), 16, 7),
        )
        val moving = Store.newPack(t("Moving ones", "Animadas"), true)
        for (e in listOf("🐸", "🎉", "💖", "🐙")) Store.add(moving.id, swing(e))
        val mood = pack(
            t("Good mood", "Bom humor"),
            Make("🐶", t("deal", "fechou"), 3, 10, GLASSES), Make("🐱", t("hello!", "oi, oi!"), 9, 10), Make("🥳", t("friday!", "sextou!"), 3, 13),
            Make("☕", t("not yet", "calma aí"), 0, 5), Make("🍕", t("now?", "bora?"), 2, 12), Make("🐂", "no bull", 0, 0),
            Make("🥰", t("thanks", "valeu"), 9, 6), Make("🦖", "RAWR", 7, 7),
        )
        val tone = ShortArray(Sound.RATE) { (sin(it * 2 * PI * 660 / Sound.RATE) * 8000 * (1 - it / Sound.RATE.toDouble())).toInt().toShort() }
        Store[mood]?.stickers?.getOrNull(1)?.let { Store.setSound(mood, it.id, Sound.pack(c, tone)) }
        Log.i("NoBull", "demo ready")
    }

    private fun pack(name: String, vararg all: Make): String {
        val p = Store.newPack(name, false)
        for (m in all) {
            var d = Doc(border = Edge()).add(Layer.picture(Frames.still(drawing(m.emoji))).copy(y = 150f, scale = 0.78f))
            if (m.extra != null) d = d.add(Layer.decoration(Emoji.draw(Emoji.decorations[m.extra].svg, 512)).copy(y = 132f, scale = 0.95f))
            d = d.add(Layer.words(TextSpec(m.words, m.face, m.ink, Effect.OUTLINE)).copy(y = 296f, scale = 1.5f))
            Store.add(p.id, Webp.still(Render.compose(d)))
        }
        return p.id
    }

    private fun drawing(emoji: String) = Emoji.picture(Emoji.longestMatch(emoji, 0)?.first ?: 0, 512)

    private fun swing(emoji: String): ByteArray {
        val pic = drawing(emoji)
        val pics = List(12) { i ->
            Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also {
                val c = Canvas(it)
                c.scale(0.8f, 0.8f, 256f, 256f)
                c.rotate(14 * sin(i * 2 * PI / 12).toFloat(), 256f, 420f)
                c.drawBitmap(pic, 0f, 0f, null)
            }
        }
        val d = Doc(listOf(Layer.picture(Frames(pics, List(12) { 80 }))))
        val (n, step) = Render.timeline(d)
        return Webp.moving(n, step, { Render.compose(d, ms = it * step.toLong()) }, {})
    }

    private companion object {
        const val GLASSES = 14
    }
}
