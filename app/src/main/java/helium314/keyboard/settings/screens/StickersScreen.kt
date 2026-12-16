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
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.Sticker
import helium314.keyboard.latin.StickerStore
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
    var pack by remember { mutableStateOf("My stickers") }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Sticker?>(null) }
    var status by remember { mutableStateOf("") }

    fun importUris(uris: List<android.net.Uri>) {
        var added = 0
        uris.forEach { uri -> if (StickerStore.import(ctx, uri, pack) != null) added++ }
        stickers = StickerStore.load(ctx)
        status = if (added > 0) "Added $added sticker(s) to \"$pack\". " +
            "In the keyboard: chevron left of predictions, then Stickers."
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
        title = "Custom emoji & stickers",
        settings = emptyList(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Discord-style packs, stored only on this phone. PNG, JPG, WEBP and GIF all work. " +
                "Animated GIFs send as rich content where the app supports it, clipboard fallback otherwise.")
            OutlinedTextField(
                value = pack, onValueChange = { pack = it },
                label = { Text("Pack name for new imports") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            Button(onClick = {
                photoPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }) { Text("Import images / GIFs") }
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
            val shown = StickerStore.search(stickers, query)
            Text("${shown.size} of ${stickers.size} stickers. Tap one to rename or delete.")
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(shown, key = { it.id }) { sticker ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { editing = sticker }.padding(4.dp),
                    ) {
                        val bmp = remember(sticker.id) {
                            try {
                                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                                BitmapFactory.decodeFile(sticker.file(ctx).absolutePath, opts)
                            } catch (e: Exception) { null }
                        }
                        if (bmp != null) Image(
                            bitmap = bmp.asImageBitmap(), contentDescription = ":${sticker.shortcode}:",
                            modifier = Modifier.size(44.dp), contentScale = ContentScale.Crop,
                        ) else Text("GIF", Modifier.size(44.dp).padding(12.dp))
                        Text(":${sticker.shortcode}:", maxLines = 1)
                        Text(sticker.pack, maxLines = 1)
                    }
                }
            }
        }
    }

    editing?.let { sticker ->
        var code by remember(sticker.id) { mutableStateOf(sticker.shortcode) }
        var packName by remember(sticker.id) { mutableStateOf(sticker.pack) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(":${sticker.shortcode}:") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(code, { code = it }, label = { Text("Shortcode") }, singleLine = true)
                    OutlinedTextField(packName, { packName = it }, label = { Text("Pack") }, singleLine = true)
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        stickers = StickerStore.delete(ctx, sticker); editing = null
                    }) { Text("Delete") }
                    TextButton(onClick = {
                        stickers = StickerStore.update(ctx, sticker, packName, code); editing = null
                    }) { Text("Save") }
                }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}
