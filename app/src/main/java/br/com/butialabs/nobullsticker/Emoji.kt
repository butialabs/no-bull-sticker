package br.com.butialabs.nobullsticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import com.caverock.androidsvg.SVG
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlin.math.max
import kotlin.math.roundToInt

object Emoji {
    class One(val name: String, val group: String, val chars: String, val at: Int, val size: Int)
    class Deco(val group: String, val svg: String)

    val GROUPS = listOf(
        "Smileys & Emotion", "People & Body", "Animals & Nature", "Food & Drink", "Activities",
        "Travel & Places", "Objects", "Symbols", "Flags",
    )

    private lateinit var app: Context

    fun init(context: Context) {
        app = context.applicationContext
    }

    val all: List<One> by lazy {
        var at = 0
        app.assets.open("emoji.tsv").bufferedReader().useLines { l ->
            l.map { line ->
                val (n, g, c, size) = line.split('\t')
                One(n, g, c, at, size.toInt()).also { at += it.size }
            }.toList()
        }
    }

    /** Concatenated drawings, each compressed on its own. */
    private val drawings by lazy { app.assets.open("emoji.bin").use { it.readBytes() } }

    private fun svg(e: One) = InflaterInputStream(ByteArrayInputStream(drawings, e.at, e.size), Inflater(true)).use { it.readBytes() }.decodeToString()

    val decorations: List<Deco> by lazy {
        val a = JSONArray(app.assets.open("decorations.json").bufferedReader().use { it.readText() })
        List(a.length()) { i -> a.getJSONObject(i).run { Deco(getString("g"), getString("s")) } }
    }

    private const val LOOK = '️' // "show this as a picture"; carries no meaning of its own

    private val byChars: Map<String, Int> by lazy {
        all.withIndex().associate { (i, e) -> e.chars.filter { it != LOOK } to i }
    }
    private val longest by lazy { byChars.keys.maxOf { it.length } }

    /** Longest emoji starting at [from]: its index and length in characters. */
    fun longestMatch(s: String, from: Int): Pair<Int, Int>? {
        val key = StringBuilder()
        var best: Pair<Int, Int>? = null
        var i = from
        while (i < s.length && key.length <= longest) {
            if (s[i] != LOOK) key.append(s[i])
            i++
            byChars[key.toString()]?.let { best = it to i - from }
        }
        return best
    }

    fun picture(i: Int, side: Int) = draw(svg(all[i]), side)

    fun draw(src: String, side: Int): Bitmap {
        val svg = SVG.getFromString(src)
        val box = svg.documentViewBox
        val (w0, h0) = if (box != null) box.width() to box.height() else max(1f, svg.documentWidth) to max(1f, svg.documentHeight)
        val k = side / max(w0, h0)
        val (w, h) = max(1, (w0 * k).roundToInt()) to max(1, (h0 * k).roundToInt())
        svg.setDocumentWidth("100%")
        svg.setDocumentHeight("100%")
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        svg.renderToCanvas(Canvas(b))
        return b
    }
}
