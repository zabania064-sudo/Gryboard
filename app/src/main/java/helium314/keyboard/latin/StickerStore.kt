// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.ClipDescription
import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.InputContentInfoCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Gryboard custom emoji / stickers (Discord-style, local only).
 * Files live in filesDir/stickers/, index in filesDir/stickers/index.json.
 * No network, no account. Sending uses commitContent via the existing
 * KeyboardActionListener.onContent path (clipboard fallback built in).
 */
data class Sticker(
    val id: String,
    val pack: String,
    val shortcode: String,
    val fileName: String,
    val mime: String,
    val type: String = TYPE_STICKER, // v0.2.8: "emoji" (small inline) vs "sticker" (large)
    val favorite: Boolean = false, // v0.3.0 star/pin
) {
    val isEmoji get() = type == TYPE_EMOJI
    companion object { const val TYPE_EMOJI = "emoji"; const val TYPE_STICKER = "sticker" }
    fun file(context: Context) = File(StickerStore.dir(context), fileName)
    fun contentInfo(context: Context): InputContentInfoCompat {
        val uri = FileProvider.getUriForFile(
            context, context.getString(R.string.clipboard_provider_authority), file(context)
        )
        return InputContentInfoCompat(uri, ClipDescription(":$shortcode:", arrayOf(mime)), null)
    }
}

object StickerStore {
    fun dir(context: Context): File = File(context.filesDir, "stickers").apply { mkdirs() }
    private fun indexFile(context: Context) = File(dir(context), "index.json")

    @Synchronized
    fun load(context: Context): List<Sticker> {
        val f = indexFile(context)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                Sticker(
                    o.optString("id"), o.optString("pack", "My stickers"),
                    o.optString("shortcode"), o.optString("file"), o.optString("mime", "image/png"),
                    o.optString("type", Sticker.TYPE_STICKER).takeIf { it == Sticker.TYPE_EMOJI } ?: Sticker.TYPE_STICKER,
                    o.optBoolean("fav")
                ).takeIf { it.id.isNotEmpty() && it.file(context).exists() }
            }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    private fun save(context: Context, stickers: List<Sticker>) {
        val arr = JSONArray()
        stickers.forEach {
            arr.put(JSONObject().put("id", it.id).put("pack", it.pack)
                .put("shortcode", it.shortcode).put("file", it.fileName).put("mime", it.mime).put("type", it.type).put("fav", it.favorite))
        }
        indexFile(context).writeText(arr.toString())
    }

    fun sanitizeShortcode(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9_]+"), "_").trim('_').ifEmpty { "sticker" }

    private fun sniffMime(bytes: ByteArray): String? {
        fun starts(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
        return when {
            starts(0x89, 0x50, 0x4E, 0x47) -> "image/png"
            starts(0xFF, 0xD8, 0xFF) -> "image/jpeg"
            starts(0x47, 0x49, 0x46, 0x38) -> "image/gif" // GIF8
            starts(0x42, 0x4D) -> "image/bmp" // BM
            bytes.size >= 12 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WEBP" -> "image/webp"
            bytes.size >= 12 && String(bytes, 4, 4) == "ftyp" &&
                String(bytes, 8, 4) in listOf("heic", "heix", "hevc", "mif1", "avif") -> "image/heic"
            else -> null
        }
    }

    /**
     * Import one static image or GIF. v0.2.7: trust magic bytes over the
     * provider mime (ColorOS/gallery providers mislabel or omit it, which
     * made PNG/JPG emoji look unimportable while GIFs worked). BMP/HEIC are
     * decoded and re-encoded to PNG so commitContent gets a mime every
     * receiving app accepts; PNG/JPG/WEBP/GIF keep original bytes (GIF and
     * animated WEBP stay animated).
     */
    @Synchronized
    fun import(context: Context, uri: Uri, pack: String, shortcodeHint: String? = null, type: String = Sticker.TYPE_STICKER): Sticker? {
        val providerMime = context.contentResolver.getType(uri)?.lowercase()
        val displayName = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0) c.getString(i) else null
            } else null
        }
        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Exception) { null } ?: return null
        if (bytes.isEmpty()) return null
        val extMime = when (displayName?.substringAfterLast('.', "")?.lowercase()) {
            "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"
            "webp" -> "image/webp"; "bmp" -> "image/bmp"; "heic", "heif" -> "image/heic"
            else -> null
        }
        var mime = sniffMime(bytes) ?: providerMime?.takeIf { it.startsWith("image/") } ?: extMime
            ?: return null
        if (mime == "image/jpg") mime = "image/jpeg"
        if (mime == "image/x-ms-bmp") mime = "image/bmp"
        // Validate static images actually decode (GIF header already sniffed).
        var outBytes = bytes
        var ext = when (mime) {
            "image/gif" -> "gif"; "image/jpeg" -> "jpg"; "image/webp" -> "webp"
            "image/bmp" -> "bmp"; else -> "png"
        }
        if (mime == "image/bmp" || mime == "image/heic") {
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val baos = java.io.ByteArrayOutputStream()
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)) return null
            outBytes = baos.toByteArray(); mime = "image/png"; ext = "png"
        } else if (mime != "image/gif") {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        }
        // v0.2.8 emoji = small inline: static images downscaled to max 128px PNG
        // so they send small like Discord emoji; stickers keep original size.
        if (type == Sticker.TYPE_EMOJI && mime != "image/gif") {
            val src = BitmapFactory.decodeByteArray(outBytes, 0, outBytes.size) ?: return null
            val scale = minOf(1f, 128f / maxOf(src.width, src.height))
            val small = if (scale < 1f) Bitmap.createScaledBitmap(
                src, (src.width * scale).toInt().coerceAtLeast(1),
                (src.height * scale).toInt().coerceAtLeast(1), true) else src
            val baos = java.io.ByteArrayOutputStream()
            if (!small.compress(Bitmap.CompressFormat.PNG, 100, baos)) return null
            outBytes = baos.toByteArray(); mime = "image/png"; ext = "png"
        }
        val id = UUID.randomUUID().toString().take(12)
        val fileName = "$id.$ext"
        val dest = File(dir(context), fileName)
        try { dest.writeBytes(outBytes) } catch (e: Exception) { dest.delete(); return null }
        if (dest.length() == 0L) { dest.delete(); return null }
        val base = shortcodeHint ?: displayName?.substringBeforeLast('.') ?: "sticker"
        val existing = load(context)
        var code = sanitizeShortcode(base)
        if (existing.any { it.shortcode == code }) code = "${code}_$id".take(40)
        val sticker = Sticker(id, pack.ifBlank { if (type == Sticker.TYPE_EMOJI) "My emoji" else "My stickers" }, code, fileName, mime, type)
        save(context, existing + sticker)
        return sticker
    }

    @Synchronized
    fun update(context: Context, sticker: Sticker, pack: String, shortcode: String, type: String = sticker.type): List<Sticker> {
        val list = load(context).map {
            if (it.id == sticker.id) it.copy(
                pack = pack.ifBlank { "My stickers" },
                shortcode = sanitizeShortcode(shortcode), type = type
            ) else it
        }
        save(context, list)
        return list
    }

    @Synchronized
    fun delete(context: Context, sticker: Sticker): List<Sticker> {
        sticker.file(context).delete()
        val list = load(context).filter { it.id != sticker.id }
        save(context, list)
        return list
    }

    @Synchronized
    fun setFavorite(context: Context, sticker: Sticker, fav: Boolean): List<Sticker> {
        val list = load(context).map { if (it.id == sticker.id) it.copy(favorite = fav) else it }
        save(context, list)
        return list
    }

    fun search(stickers: List<Sticker>, query: String): List<Sticker> {
        val q = query.trim().trim(':').lowercase()
        if (q.isEmpty()) return stickers
        return stickers.filter {
            it.shortcode.contains(q) || it.pack.lowercase().contains(q)
        }
    }
}
