package br.com.butialabs.nobullsticker

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.UriMatcher
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/** Implements WhatsApp's sticker provider contract. The manifest limits reads to WhatsApp's permission. */
class StickerProvider : ContentProvider() {
    private val host get() = checkNotNull(context)

    private val match by lazy {
        val a = authority(host)
        UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(a, "metadata", 1)
            addURI(a, "metadata/*", 2)
            addURI(a, "stickers/*", 3)
            addURI(a, "stickers_asset/*/*", 4)
        }
    }

    override fun onCreate(): Boolean {
        Store.init(host)
        return true
    }

    private fun ready(p: Pack) = p.stickers.size >= Store.FEWEST && p.author.isNotBlank()

    override fun query(uri: Uri, projection: Array<String>?, sel: String?, args: Array<String>?, sort: String?): Cursor = when (match.match(uri)) {
        1 -> packs(Store.packs.filter(::ready))
        2 -> packs(listOfNotNull(Store[uri.lastPathSegment]))
        3 -> MatrixCursor(arrayOf("sticker_file_name", "sticker_emoji", "sticker_accessibility_text", SOUND)).apply {
            uri.lastPathSegment?.let { asked(host, it, projection) }
            Store[uri.lastPathSegment]?.stickers?.forEach { addRow(arrayOf(it.id + ".webp", "😀", "", Store.soundFile(it)?.name)) }
        }
        else -> throw IllegalArgumentException("Unknown: $uri")
    }

    private fun packs(list: List<Pack>) = MatrixCursor(
        arrayOf(
            "sticker_pack_identifier", "sticker_pack_name", "sticker_pack_publisher", "sticker_pack_icon",
            "android_play_store_link", "ios_app_download_link", "sticker_pack_publisher_email",
            "sticker_pack_publisher_website", "sticker_pack_privacy_policy_website",
            "sticker_pack_license_agreement_website", "image_data_version", "whatsapp_will_not_cache_stickers",
            "animated_sticker_pack",
        ),
    ).apply {
        for (p in list) addRow(arrayOf(p.id, p.name, p.author, TRAY, "", "", "", "", "", "", p.version.toString(), 0, if (p.moving) 1 else 0))
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (match.match(uri) != 4 || mode != "r") throw FileNotFoundException()
        // Names are looked up in the list, never used as a path.
        val p = Store[uri.pathSegments[1]] ?: throw FileNotFoundException()
        val name = uri.pathSegments[2]
        val f = if (name == TRAY) {
            File(host.cacheDir, "tray-${p.id}-${p.version}.png").also { if (!it.exists()) it.writeBytes(Store.tray(p)) }
        } else {
            p.stickers.firstNotNullOfOrNull { s -> listOfNotNull(Store.file(s.id), Store.soundFile(s)).find { it.name == name } } ?: throw FileNotFoundException()
        }
        if (p.stickers.any { Store.soundFile(it)?.name == name }) heard(host, p)
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = when (match.match(uri)) {
        1 -> "vnd.android.cursor.dir/vnd.${authority(host)}.metadata"
        2 -> "vnd.android.cursor.item/vnd.${authority(host)}.metadata"
        3 -> "vnd.android.cursor.dir/vnd.${authority(host)}.stickers"
        4 -> when (uri.lastPathSegment?.substringAfterLast('.')) {
            "png" -> "image/png"
            "opus" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            else -> "image/webp"
        }
        else -> null
    }

    override fun insert(uri: Uri, values: ContentValues?) = throw UnsupportedOperationException()
    override fun delete(uri: Uri, sel: String?, args: Array<String>?) = throw UnsupportedOperationException()
    override fun update(uri: Uri, v: ContentValues?, sel: String?, args: Array<String>?) = throw UnsupportedOperationException()

    companion object {
        const val TRAY = "tray.png"
        private const val SOUND = "sticker_sound_file_name"

        private fun notes(c: Context) = c.getSharedPreferences("whatsapp", Context.MODE_PRIVATE)

        /** A WhatsApp without sticker sounds doesn't ask for their column. */
        private fun asked(c: Context, pack: String, columns: Array<String>?) {
            if (columns == null) return
            val wants = SOUND in columns
            if (wants || !notes(c).contains("asked/$pack")) notes(c).edit().putBoolean("asked/$pack", wants).apply()
        }

        private fun heard(c: Context, p: Pack) = notes(c).edit().putInt("heard/${p.id}", p.version).apply()

        /** Call before handing a pack over. WhatsApp only loads it again if the version went up. */
        fun prepare(c: Context, p: Pack) {
            notes(c).edit().remove("asked/${p.id}").apply()
            val mended = Store.mendSounds(p.id)
            if (mended || p.stickers.any { it.sound != null } && notes(c).getInt("heard/${p.id}", 0) != p.version) Store.change(p.id) { it }
        }

        /** Whether WhatsApp loaded the pack since [prepare] without asking for its sounds. */
        fun leftSilent(c: Context, p: Pack) = p.stickers.any { it.sound != null } && !notes(c).getBoolean("asked/${p.id}", true)

        fun authority(c: Context) = c.packageName + ".stickercontentprovider"

        fun has(c: Context, app: String) = try {
            c.packageManager.getApplicationInfo(app, 0).enabled
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }

        fun whatsApps(c: Context) = listOf("com.whatsapp", "com.whatsapp.w4b").filter { has(c, it) }

        fun hasWhatsApp(c: Context) = whatsApps(c).isNotEmpty()

        fun holder(c: Context, pack: String, guess: String?): String? {
            var unsure = false
            for (app in whatsApps(c)) when (holds(c, app, pack)) {
                true -> return app
                null -> unsure = true
                false -> {}
            }
            return if (unsure) guess else null
        }

        private fun holds(c: Context, app: String, pack: String): Boolean? = attempt {
            val uri = Uri.Builder().scheme("content").authority("$app.provider.sticker_whitelist_check").appendPath("is_whitelisted")
                .appendQueryParameter("authority", authority(c)).appendQueryParameter("identifier", pack).build()
            c.contentResolver.query(uri, null, null, null, null)?.use { if (it.moveToFirst()) it.getInt(it.getColumnIndexOrThrow("result")) == 1 else null }
        }

        fun addIntent(c: Context, p: Pack): Intent = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK")
            .putExtra("sticker_pack_id", p.id)
            .putExtra("sticker_pack_authority", authority(c))
            .putExtra("sticker_pack_name", p.name)
    }
}
