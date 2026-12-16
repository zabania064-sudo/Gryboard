// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import helium314.keyboard.latin.Sticker
import helium314.keyboard.latin.StickerStore
import helium314.keyboard.latin.GifStore
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.PasswordVisualTransformation
import helium314.keyboard.settings.SearchSettingsScreen

/**
 * Gryboard custom emoji & stickers management: import images/GIFs into packs,
 * :shortcodes:, search, rename, delete. Local storage only.
 * Use in keyboard: chevron (left of predictions) -> Stickers.
 */
@Composable
fun StickersScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    var stickers by remember { mutableStateOf(StickerStore.load(ctx)) }
    var tab by remember { mutableStateOf(Sticker.TYPE_EMOJI) }
    var pack by remember { mutableStateOf("My emoji") }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Sticker?>(null) }
    var status by remember { mutableStateOf("") }

    fun importUris(uris: List<android.net.Uri>) {
        var added = 0
        uris.forEach { uri -> if (StickerStore.import(ctx, uri, pack, type = tab) != null) added++ }
        stickers = StickerStore.load(ctx)
        status = if (added > 0) "Added $added ${if (tab == Sticker.TYPE_EMOJI) "emoji" else "sticker(s)"} to \"$pack\". " +
            "In the keyboard: chevron left of predictions, then the emoji icon."
        else "Nothing imported. Pick PNG, JPG, WEBP or GIF images."
    }
    // v0.2.7: system photo picker first. The old ACTION_OPEN_DOCUMENT route
    // on ColorOS filtered the gallery down to GIFs only, so static PNG/JPG
    // emoji could not even be selected. Photo picker shows all images.
    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(50)
    ) { uris -> if (uris.isNotEmpty()) importUris(uris) }
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) importUris(uris) }

    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = "Custom emoji, stickers & GIF",
        settings = emptyList(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Emoji = small inline (auto-resized to 128px). Sticker = large, original size. " +
                "Pick a tab first, then import: imports land in that type. PNG, JPG, WEBP and GIF all work.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tab == Sticker.TYPE_EMOJI) Button(onClick = {}) { Text("Emoji") }
                else TextButton(onClick = { tab = Sticker.TYPE_EMOJI; pack = "My emoji" }) { Text("Emoji") }
                if (tab == Sticker.TYPE_STICKER) Button(onClick = {}) { Text("Stickers") }
                else TextButton(onClick = { tab = Sticker.TYPE_STICKER; pack = "My stickers" }) { Text("Stickers") }
                if (tab == "gif") Button(onClick = {}) { Text("GIF") }
                else TextButton(onClick = { tab = "gif" }) { Text("GIF") }
                if (tab == "fav") Button(onClick = {}) { Text("★") }
                else TextButton(onClick = { tab = "fav" }) { Text("★") }
            }
            if (tab == "gif") {
                var klipyKey by remember { mutableStateOf(GifStore.klipyKey(ctx)) }
                var giphyKey by remember { mutableStateOf(GifStore.giphyKey(ctx)) }
                var cacheMb by remember { mutableStateOf(GifStore.cacheLimitMb(ctx).toString()) }
                var gifStatus by remember { mutableStateOf("") }
                Text("GIF sources, all of them: nekos.best reaction categories work with no key. " +
                    "Klipy and GIPHY free-text search need your own free API key, paste it here, " +
                    "stored only on this phone. Local GIFs are your imported GIF stickers. " +
                    "Internet permission is used only when you open the GIF tab, tap a category, " +
                    "or submit a search. Typing and prediction stay offline.")
                OutlinedTextField(klipyKey, { klipyKey = it }, label = { Text("Klipy API key (optional)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(giphyKey, { giphyKey = it }, label = { Text("GIPHY API key (optional)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(cacheMb, { cacheMb = it.filter { c -> c.isDigit() } },
                    label = { Text("GIF cache limit MB (favorites never evicted)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(onClick = {
                    GifStore.prefs(ctx).edit()
                        .putString(GifStore.PREF_KLIPY_KEY, klipyKey.trim())
                        .putString(GifStore.PREF_GIPHY_KEY, giphyKey.trim())
                        .putInt(GifStore.PREF_CACHE_MB, cacheMb.toIntOrNull()?.coerceIn(8, 512) ?: 64)
                        .apply()
                    gifStatus = "Saved. GIF tab: chevron, then GIF."
                }) { Text("Save GIF settings") }
                Text("Cache now: " + (GifStore.cacheSizeBytes(ctx) / 1024 / 1024) + " MB · " +
                    "★ GIF favorites: " + GifStore.favorites(ctx).size + " · " +
                    "history: " + GifStore.history(ctx).size + " · " +
                    "local GIFs: " + GifStore.localGifs(ctx).size)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { GifStore.clearHistory(ctx); gifStatus = "GIF history cleared. Favorites kept." }) {
                        Text("Clear history") }
                    TextButton(onClick = { GifStore.trimCache(ctx); gifStatus = "Cache trimmed to limit." }) {
                        Text("Trim cache") }
                }
                if (gifStatus.isNotEmpty()) Text(gifStatus)
                Text("Long-press any GIF, emoji or sticker in the keyboard panel to ★ favorite it. " +
                    "History is separate from favorites.")
            } else if (tab == "fav") {
                val favStickers = stickers.filter { it.favorite }
                Text("★ Favorites: " + favStickers.size + " emoji/stickers, " +
                    GifStore.favorites(ctx).size + " GIFs. Searchable in the keyboard ★ tab. " +
                    "Long-press in the panel to unstar, or tap below to edit.")
                LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(favStickers, key = { it.id }) { sticker ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { editing = sticker }.padding(4.dp)
                                .fillMaxWidth().height(80.dp)) {
                            val bmp = remember(sticker.id) {
                                try {
                                    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                                    BitmapFactory.decodeFile(sticker.file(ctx).absolutePath, opts)
                                } catch (e: Exception) { null }
                            }
                            if (bmp != null) Image(bitmap = bmp.asImageBitmap(),
                                contentDescription = ":${sticker.shortcode}:",
                                modifier = Modifier.size(44.dp), contentScale = ContentScale.Fit)
                            else Text("GIF", Modifier.size(44.dp).padding(8.dp), textAlign = TextAlign.Center)
                            Text("★:${sticker.shortcode}:", maxLines = 1, overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center, fontSize = 9.sp, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                GifStore.favorites(ctx).forEach { Text("★ GIF · " + it.title + " · " + it.source) }
            } else {
            OutlinedTextField(
                value = pack, onValueChange = { pack = it },
                label = { Text("Pack name for new imports") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            Button(onClick = {
                photoPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }) { Text(if (tab == Sticker.TYPE_EMOJI) "Add as Emoji (small)" else "Add as Sticker (large)") }
            TextButton(onClick = {
                filePicker.launch(arrayOf(
                    "image/png", "image/jpeg", "image/gif", "image/webp",
                    "image/bmp", "image/x-ms-bmp", "image/heic", "image/heif",
                ))
            }) { Text("Browse files instead (PNG / JPG / WEBP / GIF / BMP)") }
            if (status.isNotEmpty()) Text(status)
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                label = { Text("Search :shortcode: or pack") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            val shown = StickerStore.search(stickers.filter { it.type == tab }, query)
            Text("${shown.size} ${if (tab == Sticker.TYPE_EMOJI) "emoji" else "stickers"}. Tap one to rename, move type, or delete.")
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (tab == Sticker.TYPE_EMOJI) 7 else 6),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(shown, key = { it.id }) { sticker ->
                    // v0.2.9 unified alignment: uniform fixed-height cells, centered
                    // image box, labels full-width centered single-line ellipsized.
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { editing = sticker }.padding(4.dp)
                            .fillMaxWidth().height(if (sticker.isEmoji) 72.dp else 80.dp),
                    ) {
                        val bmp = remember(sticker.id) {
                            try {
                                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                                BitmapFactory.decodeFile(sticker.file(ctx).absolutePath, opts)
                            } catch (e: Exception) { null }
                        }
                        if (bmp != null) Image(
                            bitmap = bmp.asImageBitmap(), contentDescription = ":${sticker.shortcode}:",
                            modifier = Modifier.size(if (sticker.isEmoji) 38.dp else 44.dp), contentScale = ContentScale.Fit,
                        ) else Text("GIF", Modifier.size(if (sticker.isEmoji) 38.dp else 44.dp).padding(8.dp), textAlign = TextAlign.Center)
                        Text((if (sticker.favorite) "★" else "") + ":${sticker.shortcode}:", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center, fontSize = 9.sp, modifier = Modifier.fillMaxWidth())
                        Text(sticker.pack, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center, fontSize = 8.sp, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            }
        }
    }

    editing?.let { sticker ->
        var code by remember(sticker.id) { mutableStateOf(sticker.shortcode) }
        var packName by remember(sticker.id) { mutableStateOf(sticker.pack) }
        var editType by remember(sticker.id) { mutableStateOf(sticker.type) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(":${sticker.shortcode}:") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(code, { code = it }, label = { Text("Shortcode") }, singleLine = true)
                    OutlinedTextField(packName, { packName = it }, label = { Text("Pack") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (editType == Sticker.TYPE_EMOJI) Button(onClick = {}) { Text("Emoji") }
                        else TextButton(onClick = { editType = Sticker.TYPE_EMOJI }) { Text("Emoji") }
                        if (editType == Sticker.TYPE_STICKER) Button(onClick = {}) { Text("Sticker") }
                        else TextButton(onClick = { editType = Sticker.TYPE_STICKER }) { Text("Sticker") }
                    }
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        stickers = StickerStore.setFavorite(ctx, sticker, !sticker.favorite); editing = null
                    }) { Text(if (sticker.favorite) "Unstar" else "★ Star") }
                    TextButton(onClick = {
                        stickers = StickerStore.delete(ctx, sticker); editing = null
                    }) { Text("Delete") }
                    TextButton(onClick = {
                        stickers = StickerStore.update(ctx, sticker, packName, code, editType); editing = null
                    }) { Text("Save") }
                }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}
