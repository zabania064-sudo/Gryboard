// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.ClipDescription
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.InputContentInfoCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Gryboard v0.3.0 GIFs, all sources (Grimm: "all of the above").
 * Sources: nekos.best (keyless reaction categories), local library
 * (imported GIF stickers + downloaded cache), Klipy free-text search
 * (key entered in Settings, none bundled), GIPHY free-text search
 * (same). Network is touched ONLY when the user opens the GIF tab,
 * taps a category, or submits a search. Typing, prediction and the
 * harness never use the network.
 *
 * Favorites: star/pin any GIF, emoji or sticker. GIF favorites pin a
 * local file copy so they survive a provider dying; history (recents)
 * is a separate list, URL + cached file, capped by cache size.
 */
data class GifItem(
    val id: String,          // stable: source + url hash, or local sticker id
    val title: String,
    val source: String,      // nekos.best / Klipy / GIPHY / Local
    val url: String,         // remote gif url, "" for local
    val previewUrl: String,  // jpg preview if provider gives one
    val localPath: String,   // absolute path if downloaded/imported, else ""
    val favorite: Boolean = false,
    val lastUsed: Long = 0L,
) {
    fun file(context: Context): File? =
        localPath.takeIf { it.isNotEmpty() }?.let { File(it) }?.takeIf { it.exists() }
    fun contentInfo(context: Context): InputContentInfoCompat? {
        val f = file(context) ?: return null
        val uri = FileProvider.getUriForFile(
            context, context.getString(R.string.clipboard_provider_authority), f)
        return InputContentInfoCompat(uri, ClipDescription(title, arrayOf("image/gif")), null)
    }
}

object GifStore {
    const val PREF_KLIPY_KEY = "gryboard_klipy_api_key"
    const val PREF_GIPHY_KEY = "gryboard_giphy_api_key"
    const val PREF_CACHE_MB = "gryboard_gif_cache_mb"
    private const val UA = "Gryboard/0.3.0 (Android keyboard; github.com/zabania064-sudo/Gryboard)"

    // SFW reaction categories only (nekos.best gif endpoints, verified 2026-12-16)
    val NEKOS_CATEGORIES = listOf(
        "hug", "pat", "slap", "cry", "bonk", "facepalm", "tableflip", "yeet",
        "happy", "smile", "laugh", "blush", "wink", "wave", "dance", "clap",
        "shrug", "stare", "poke", "confused", "smug", "tickle", "think",
        "highfive", "bite", "bored", "nom", "yawn", "cuddle", "kick",
        "handshake", "lurk", "shoot", "sleep", "peck", "sip", "wag",
        "teehee", "shocked", "bleh", "nya", "feed",
    )

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("gryboard_gif", Context.MODE_PRIVATE)
    fun klipyKey(context: Context) = prefs(context).getString(PREF_KLIPY_KEY, "") ?: ""
    fun giphyKey(context: Context) = prefs(context).getString(PREF_GIPHY_KEY, "") ?: ""
    fun cacheLimitMb(context: Context) = prefs(context).getInt(PREF_CACHE_MB, 64).coerceIn(8, 512)

    fun dir(context: Context): File = File(context.filesDir, "gifs").apply { mkdirs() }
    private fun indexFile(context: Context) = File(dir(context), "index.json")

    // ---- persistent favorites + history (one index, favorite flag separates) ----
    @Synchronized
    fun load(context: Context): List<GifItem> {
        val f = indexFile(context)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                GifItem(
                    o.optString("id"), o.optString("title"), o.optString("source"),
                    o.optString("url"), o.optString("preview"), o.optString("local"),
                    o.optBoolean("fav"), o.optLong("used"),
                ).takeIf { it.id.isNotEmpty() }
            }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    private fun save(context: Context, items: List<GifItem>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("id", it.id).put("title", it.title).put("source", it.source)
                .put("url", it.url).put("preview", it.previewUrl).put("local", it.localPath)
                .put("fav", it.favorite).put("used", it.lastUsed))
        }
        indexFile(context).writeText(arr.toString())
    }

    fun favorites(context: Context): List<GifItem> =
        load(context).filter { it.favorite }.sortedByDescending { it.lastUsed }
    fun history(context: Context): List<GifItem> =
        load(context).filter { !it.favorite && it.lastUsed > 0 }.sortedByDescending { it.lastUsed }
    fun isFavorite(context: Context, id: String) = load(context).any { it.id == id && it.favorite }

    /** Star/unstar. Starring downloads a local copy first (caller is off-UI). */
    @Synchronized
    fun setFavorite(context: Context, item: GifItem, fav: Boolean): GifItem {
        var stored = item.copy(favorite = fav)
        if (fav && stored.file(context) == null && stored.url.isNotEmpty()) {
            downloadToCache(context, stored)?.let { stored = stored.copy(localPath = it.absolutePath) }
        }
        val list = load(context).filter { it.id != stored.id } + stored
        save(context, list)
        return stored
    }

    @Synchronized
    fun recordUsed(context: Context, item: GifItem) {
        val existing = load(context).firstOrNull { it.id == item.id }
        val merged = item.copy(
            favorite = existing?.favorite ?: item.favorite,
            localPath = item.localPath.ifEmpty { existing?.localPath ?: "" },
            lastUsed = System.currentTimeMillis(),
        )
        save(context, load(context).filter { it.id != item.id } + merged)
        trimCache(context)
    }

    @Synchronized
    fun clearHistory(context: Context) {
        val keep = load(context).filter { it.favorite }
        load(context).filter { !it.favorite }.forEach { it.file(context)?.delete() }
        save(context, keep)
    }

    fun cacheSizeBytes(context: Context): Long =
        dir(context).listFiles()?.filter { it.name.endsWith(".gif") }?.sumOf { it.length() } ?: 0L

    /** Evict oldest non-favorite cached files past the user cache limit. */
    @Synchronized
    fun trimCache(context: Context) {
        val limit = cacheLimitMb(context).toLong() * 1024 * 1024
        var size = cacheSizeBytes(context)
        if (size <= limit) return
        val favPaths = favorites(context).map { it.localPath }.toSet()
        val evictable = dir(context).listFiles()
            ?.filter { it.name.endsWith(".gif") && it.absolutePath !in favPaths }
            ?.sortedBy { it.lastModified() } ?: return
        for (f in evictable) {
            if (size <= limit) break
            size -= f.length(); f.delete()
        }
    }

    // ---- local library: imported GIF stickers are local GIFs ----
    fun localGifs(context: Context): List<GifItem> =
        StickerStore.load(context).filter { it.mime == "image/gif" }.map {
            GifItem("local:${it.id}", ":${it.shortcode}:", "Local", "", "",
                it.file(context).absolutePath, favorite = it.favorite)
        }

    // ---- network (call off UI thread; user tap only) ----
    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "application/json")
        conn.connectTimeout = 10000; conn.readTimeout = 15000
        try {
            if (conn.responseCode !in 200..299) throw RuntimeException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().readText()
        } finally { conn.disconnect() }
    }

    private fun idFor(source: String, url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return source + ":" + digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    fun nekosCategory(category: String, amount: Int = 20): List<GifItem> {
        val json = JSONObject(httpGet("https://nekos.best/api/v2/$category?amount=$amount"))
        val results = json.optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { i ->
            val o = results.optJSONObject(i) ?: return@mapNotNull null
            val url = o.optString("url").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val anime = o.optString("anime_name")
            GifItem(idFor("nekos", url), if (anime.isNotEmpty()) "$category · $anime" else category,
                "nekos.best", url, "", "")
        }
    }

    fun klipySearch(context: Context, query: String): List<GifItem> {
        val key = klipyKey(context)
        if (key.isBlank()) return emptyList()
        val q = URLEncoder.encode(query, "UTF-8")
        val json = JSONObject(httpGet(
            "https://api.klipy.com/api/v1/$key/gifs/search?q=$q&per_page=24&content_filter=medium"))
        val data = json.optJSONObject("data")?.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            val o = data.optJSONObject(i) ?: return@mapNotNull null
            val file = o.optJSONObject("file")
            val hd = file?.optJSONObject("hd") ?: file?.optJSONObject("md")
            val url = hd?.optJSONObject("gif")?.optString("url")?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val preview = hd?.optJSONObject("jpg")?.optString("url") ?: ""
            GifItem(idFor("klipy", url), o.optString("title").ifEmpty { query },
                "Klipy", url, preview, "")
        }
    }

    fun giphySearch(context: Context, query: String): List<GifItem> {
        val key = giphyKey(context)
        if (key.isBlank()) return emptyList()
        val q = URLEncoder.encode(query, "UTF-8")
        val json = JSONObject(httpGet(
            "https://api.giphy.com/v1/gifs/search?api_key=$key&q=$q&limit=24&rating=pg-13"))
        val data = json.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            val o = data.optJSONObject(i) ?: return@mapNotNull null
            val images = o.optJSONObject("images") ?: return@mapNotNull null
            val url = images.optJSONObject("fixed_width")?.optString("url")?.takeIf { it.isNotEmpty() }
                ?: images.optJSONObject("downsized")?.optString("url")?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val preview = images.optJSONObject("fixed_width_still")?.optString("url") ?: ""
            GifItem(idFor("giphy", url), o.optString("title").ifEmpty { query },
                "GIPHY", url, preview, "")
        }
    }

    /** Unified free-text search: local first, then keyed providers. */
    fun search(context: Context, query: String): Pair<List<GifItem>, List<String>> {
        val notes = mutableListOf<String>()
        val out = mutableListOf<GifItem>()
        val q = query.trim().lowercase()
        out += localGifs(context).filter { it.title.lowercase().contains(q) }
        out += load(context).filter { it.title.lowercase().contains(q) }
        if (klipyKey(context).isBlank() && giphyKey(context).isBlank()) {
            notes += "Free-text search needs a Klipy or GIPHY key (Settings, Emoji, GIF). " +
                "Reaction categories below work without a key."
            // category name match doubles as search without a key
            NEKOS_CATEGORIES.filter { it.contains(q) }.take(2).forEach { cat ->
                try { out += nekosCategory(cat, 12) } catch (e: Exception) { notes += "nekos.best: ${e.message}" }
            }
        } else {
            try { out += klipySearch(context, query) } catch (e: Exception) { notes += "Klipy: ${e.message}" }
            try { out += giphySearch(context, query) } catch (e: Exception) { notes += "GIPHY: ${e.message}" }
        }
        val favIds = favorites(context).map { it.id }.toSet()
        return out.distinctBy { it.id }.map { it.copy(favorite = it.id in favIds || it.favorite) } to notes
    }

    /** Download gif bytes into cache (off UI). Returns file or null. */
    fun downloadToCache(context: Context, item: GifItem): File? {
        item.file(context)?.let { return it }
        if (item.url.isEmpty()) return null
        return try {
            val conn = URL(item.url).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", UA)
            conn.connectTimeout = 10000; conn.readTimeout = 30000
            val bytes = conn.inputStream.use { it.readBytes() }
            conn.disconnect()
            if (bytes.size < 6 || String(bytes, 0, 4) != "GIF8") return null
            val dest = File(dir(context), item.id.replace(":", "_") + ".gif")
            dest.writeBytes(bytes)
            trimCache(context)
            dest
        } catch (e: Exception) { null }
    }

    /** Preview bitmap bytes (jpg still or first gif frame source). Off UI. */
    fun fetchPreview(item: GifItem): ByteArray? {
        val src = item.previewUrl.ifEmpty { item.url }
        if (src.isEmpty()) return null
        return try {
            val conn = URL(src).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", UA)
            conn.connectTimeout = 8000; conn.readTimeout = 15000
            val bytes = conn.inputStream.use { it.readBytes() }
            conn.disconnect()
            bytes.takeIf { it.isNotEmpty() }
        } catch (e: Exception) { null }
    }
}
