// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.ClipDescription
import android.content.Context
import android.net.Uri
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
) {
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
                    o.optString("shortcode"), o.optString("file"), o.optString("mime", "image/png")
                ).takeIf { it.id.isNotEmpty() && it.file(context).exists() }
            }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    private fun save(context: Context, stickers: List<Sticker>) {
        val arr = JSONArray()
        stickers.forEach {
            arr.put(JSONObject().put("id", it.id).put("pack", it.pack)
                .put("shortcode", it.shortcode).put("file", it.fileName).put("mime", it.mime))
        }
        indexFile(context).writeText(arr.toString())
    }

    fun sanitizeShortcode(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9_]+"), "_").trim('_').ifEmpty { "sticker" }

    /** Import one image/GIF. Returns the sticker, or null on failure. */
    @Synchronized
    fun import(context: Context, uri: Uri, pack: String, shortcodeHint: String? = null): Sticker? {
        val mime = context.contentResolver.getType(uri) ?: "image/png"
        if (!mime.startsWith("image/")) return null
        val displayName = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0) c.getString(i) else null
            } else null
        }
        val ext = when {
            mime == "image/gif" -> "gif"
            mime == "image/jpeg" -> "jpg"
            mime == "image/webp" -> "webp"
            else -> "png"
        }
        val id = UUID.randomUUID().toString().take(12)
        val fileName = "$id.$ext"
        val dest = File(dir(context), fileName)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { input.copyTo(it) }
            } ?: return null
        } catch (e: Exception) { dest.delete(); return null }
        if (dest.length() == 0L) { dest.delete(); return null }
        val base = shortcodeHint ?: displayName?.substringBeforeLast('.') ?: "sticker"
        val existing = load(context)
        var code = sanitizeShortcode(base)
        if (existing.any { it.shortcode == code }) code = "${code}_$id".take(40)
        val sticker = Sticker(id, pack.ifBlank { "My stickers" }, code, fileName, mime)
        save(context, existing + sticker)
        return sticker
    }

    @Synchronized
    fun update(context: Context, sticker: Sticker, pack: String, shortcode: String): List<Sticker> {
        val list = load(context).map {
            if (it.id == sticker.id) it.copy(
                pack = pack.ifBlank { "My stickers" },
                shortcode = sanitizeShortcode(shortcode)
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

    fun search(stickers: List<Sticker>, query: String): List<Sticker> {
        val q = query.trim().trim(':').lowercase()
        if (q.isEmpty()) return stickers
        return stickers.filter {
            it.shortcode.contains(q) || it.pack.lowercase().contains(q)
        }
    }
}
