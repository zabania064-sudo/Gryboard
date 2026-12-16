// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.Context

/**
 * Gryboard v0.3.0 default emoji search. Bundled Unicode 18.0 set
 * (assets/emoji/emoji_search.tsv, 3,963 fully-qualified emoji with
 * group/subgroup/name incl. skin-tone variants). Fully offline.
 * Keywords: name + subgroup + group words, plus a small alias map for
 * common slang (lol, fire, skull...). Recent emoji stored locally.
 */
data class EmojiEntry(val group: String, val subgroup: String, val emoji: String, val name: String)

object EmojiData {
    @Volatile private var cache: List<EmojiEntry>? = null

    private val ALIASES = mapOf(
        "lol" to "laugh", "lmao" to "rolling on the floor laughing", "dead" to "skull",
        "fire" to "fire", "lit" to "fire", "love" to "heart", "cry" to "crying",
        "sad" to "sad", "happy" to "smiling", "angry" to "angry", "mad" to "angry",
        "cat" to "cat", "dog" to "dog", "food" to "food", "money" to "money",
        "100" to "hundred", "ok" to "ok hand", "thumbs" to "thumbs", "pray" to "folded hands",
        "clap" to "clapping", "wave" to "waving", "sleep" to "sleep", "party" to "party",
        "cool" to "sunglasses", "wow" to "astonished", "think" to "thinking",
        "shrug" to "shrugging", "facepalm" to "facepalm", "eyes" to "eyes",
        "kiss" to "kiss", "wink" to "wink", "poop" to "poop", "ghost" to "ghost",
        "star" to "star", "check" to "check", "x" to "cross mark", "pin" to "pushpin",
    )

    fun load(context: Context): List<EmojiEntry> {
        cache?.let { return it }
        val list = try {
            context.assets.open("emoji/emoji_search.tsv").bufferedReader().useLines { lines ->
                lines.filter { !it.startsWith("#") }.mapNotNull { line ->
                    val p = line.split("\t")
                    if (p.size >= 4) EmojiEntry(p[0], p[1], p[2], p[3]) else null
                }.toList()
            }
        } catch (e: Exception) { emptyList() }
        cache = list
        return list
    }

    fun groups(context: Context): List<String> = load(context).map { it.group }.distinct()

    fun byGroup(context: Context, group: String): List<EmojiEntry> =
        load(context).filter { it.group == group }

    /** Name/keyword search. Every query word must match name/subgroup/group. */
    fun search(context: Context, query: String, limit: Int = 240): List<EmojiEntry> {
        val raw = query.trim().lowercase()
        if (raw.isEmpty()) return emptyList()
        val expanded = ALIASES[raw] ?: raw
        val words = expanded.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return load(context).filter { e ->
            val hay = (e.name + " " + e.subgroup + " " + e.group).lowercase()
            words.all { hay.contains(it) }
        }.sortedWith(compareBy(
            { e: EmojiEntry -> if (e.name.lowercase().startsWith(words.first())) 0 else 1 },
            { e: EmojiEntry -> e.name.length },
        )).take(limit)
    }

    /** Skin-tone / variant siblings: same base name before ": ..." qualifier. */
    fun variants(context: Context, entry: EmojiEntry): List<EmojiEntry> {
        val base = entry.name.substringBefore(":").trim()
        return load(context).filter { it.name.substringBefore(":").trim() == base }
    }

    // ---- recents (local prefs, newest first, cap 48) ----
    private fun prefs(context: Context) =
        context.getSharedPreferences("gryboard_emoji", Context.MODE_PRIVATE)

    fun recent(context: Context): List<EmojiEntry> {
        val stored = prefs(context).getString("recent", "") ?: ""
        if (stored.isEmpty()) return emptyList()
        val byEmoji = load(context).associateBy { it.emoji }
        return stored.split("").mapNotNull { byEmoji[it] }
    }

    fun recordUsed(context: Context, entry: EmojiEntry) {
        val current = (prefs(context).getString("recent", "") ?: "")
            .split("").filter { it.isNotEmpty() && it != entry.emoji }
        val next = (listOf(entry.emoji) + current).take(48)
        prefs(context).edit().putString("recent", next.joinToString("")).apply()
    }
}
