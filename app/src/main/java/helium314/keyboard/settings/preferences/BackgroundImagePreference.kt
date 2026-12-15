// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.IntentUtils
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.InfoDialog
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Gryboard v0.2.0 background: pick image -> free crop/pan/zoom editor against
 * the keyboard rectangle -> saved downscaled (1080 wide) locally. The picked
 * source is kept (max 2048px) so the crop can be re-adjusted later.
 */
@Composable
fun BackgroundImagePref(setting: Setting, isLandscape: Boolean) {
    var showDayNightDialog by rememberSaveable { mutableStateOf(false) }
    var showSelectionDialog by rememberSaveable { mutableStateOf(false) }
    var showErrorDialog by rememberSaveable { mutableStateOf(false) }
    var isNight by rememberSaveable { mutableStateOf(false) }
    var editorBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val ctx = LocalContext.current
    fun getFile() = Settings.getCustomBackgroundFile(ctx, isNight, isLandscape)
    fun getSourceFile() = File(getFile().absolutePath + "_source")
    val b = (ctx.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")
    val dayNightPref = ctx.prefs().getBoolean(Settings.PREF_THEME_DAY_NIGHT, Defaults.PREF_THEME_DAY_NIGHT)
    if (!dayNightPref)
        isNight = false
    val scope = rememberCoroutineScope { Dispatchers.IO }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        showSelectionDialog = false
        showDayNightDialog = false
        scope.launch(Dispatchers.IO) {
            val bmp = decodeDownscaled(ctx, uri, 2048)
            if (bmp == null) {
                showErrorDialog = true
            } else {
                // keep source for re-crop, local only
                runCatching {
                    FileOutputStream(getSourceFile()).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                }
                withContext(Dispatchers.Main) { editorBitmap = bmp }
            }
        }
    }
    val intent = IntentUtils.getResolvableTypeIntent(ctx, "image/*")
        .setAction(Intent.ACTION_OPEN_DOCUMENT)
    Preference(
        name = setting.title,
        description = if (getFile().exists()) "Set - tap to adjust crop, replace, or delete" else "Pick an image, then crop it to the keyboard",
        onClick = {
            if (dayNightPref) {
                showDayNightDialog = true
            } else if (!getFile().exists()) {
                launcher.launch(intent)
            } else {
                showSelectionDialog = true
            }
        }
    )
    if (showDayNightDialog) {
        ConfirmationDialog(
            onDismissRequest = { showDayNightDialog = false },
            onConfirmed = {
                isNight = false
                if (getFile().exists()) showSelectionDialog = true else launcher.launch(intent)
            },
            confirmButtonText = stringResource(R.string.day_or_night_day),
            cancelButtonText = "",
            onNeutral = {
                isNight = true
                if (getFile().exists()) showSelectionDialog = true else launcher.launch(intent)
            },
            neutralButtonText = stringResource(R.string.day_or_night_night),
            title = { Text(stringResource(R.string.day_or_night_image)) },
        )
    }
    if (showSelectionDialog) {
        AlertDialog(
            onDismissRequest = { showSelectionDialog = false },
            title = { Text(stringResource(R.string.customize_background_image)) },
            text = {
                Column {
                    TextButton(onClick = {
                        showSelectionDialog = false
                        scope.launch(Dispatchers.IO) {
                            val src = if (getSourceFile().exists()) getSourceFile() else getFile()
                            val bmp = runCatching { BitmapFactory.decodeFile(src.absolutePath) }.getOrNull()
                            withContext(Dispatchers.Main) {
                                if (bmp != null) editorBitmap = bmp else showErrorDialog = true
                            }
                        }
                    }) { Text("Adjust crop / position") }
                    TextButton(onClick = {
                        showSelectionDialog = false
                        launcher.launch(intent)
                    }) { Text(stringResource(R.string.button_load_custom)) }
                    TextButton(onClick = {
                        getFile().delete()
                        getSourceFile().delete()
                        Settings.clearCachedBackgroundImages()
                        KeyboardSwitcher.getInstance().setThemeNeedsReload()
                        showSelectionDialog = false
                    }) { Text(stringResource(R.string.delete)) }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSelectionDialog = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
    if (showErrorDialog) {
        InfoDialog(stringResource(R.string.file_read_error)) { showErrorDialog = false }
    }
    editorBitmap?.let { bmp ->
        BackgroundCropEditor(
            bitmap = bmp,
            isLandscape = isLandscape,
            onDismiss = { editorBitmap = null },
            onSave = { zoom, panX, panY, viewW, viewH ->
                scope.launch(Dispatchers.IO) {
                    val ok = saveCroppedBackground(ctx, bmp, getFile(), zoom, panX, panY, viewW, viewH)
                    withContext(Dispatchers.Main) {
                        editorBitmap = null
                        if (!ok) showErrorDialog = true
                    }
                }
            },
        )
    }
}

@Composable
private fun BackgroundCropEditor(
    bitmap: Bitmap,
    isLandscape: Boolean,
    onDismiss: () -> Unit,
    onSave: (zoom: Float, panX: Float, panY: Float, viewW: Int, viewH: Int) -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var viewW by remember { mutableStateOf(1) }
    var viewH by remember { mutableStateOf(1) }
    var bgOpacity by remember {
        mutableFloatStateOf(prefs.getFloat(Settings.PREF_BACKGROUND_OPACITY, Defaults.PREF_BACKGROUND_OPACITY))
    }
    var keyOpacity by remember {
        mutableFloatStateOf(
            if (prefs.contains(Settings.PREF_KEY_OPACITY))
                prefs.getFloat(Settings.PREF_KEY_OPACITY, Defaults.PREF_KEY_OPACITY)
            else 0.78f // translucent keys over art, SwiftKey-style first save
        )
    }
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

    fun clampPan() {
        val base = max(viewW.toFloat() / bitmap.width, viewH.toFloat() / bitmap.height)
        val dstW = bitmap.width * base * zoom
        val dstH = bitmap.height * base * zoom
        val maxPanX = max(0f, (dstW - viewW) / 2f)
        val maxPanY = max(0f, (dstH - viewH) / 2f)
        panX = panX.coerceIn(-maxPanX, maxPanX)
        panY = panY.coerceIn(-maxPanY, maxPanY)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Text("Position background", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Drag to move, pinch to zoom. The frame is the keyboard area.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(if (isLandscape) 2.4f else 1.6f)
                        .background(Color.Black)
                        .onSizeChanged { viewW = it.width; viewH = it.height }
                        .pointerInput(bitmap) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                zoom = (zoom * gestureZoom).coerceIn(1f, 5f)
                                panX += pan.x
                                panY += pan.y
                                clampPan()
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val base = max(size.width / bitmap.width, size.height / bitmap.height)
                        val dstW = bitmap.width * base * zoom
                        val dstH = bitmap.height * base * zoom
                        drawImage(
                            image = imageBitmap,
                            dstOffset = IntOffset(
                                ((size.width - dstW) / 2f + panX).roundToInt(),
                                ((size.height - dstH) / 2f + panY).roundToInt(),
                            ),
                            dstSize = IntSize(dstW.roundToInt(), dstH.roundToInt()),
                            alpha = bgOpacity,
                        )
                        // fake key rows to preview key translucency over the art
                        val rows = 4
                        val cols = 10
                        val pad = size.width * 0.012f
                        val keyW = (size.width - pad * (cols + 1)) / cols
                        val keyH = (size.height - pad * (rows + 1)) / rows
                        for (r in 0 until rows) {
                            for (c in 0 until cols) {
                                drawRoundRect(
                                    color = Color.White.copy(alpha = keyOpacity * 0.55f),
                                    topLeft = Offset(pad + c * (keyW + pad), pad + r * (keyH + pad)),
                                    size = Size(keyW, keyH),
                                    cornerRadius = CornerRadius(keyH * 0.18f, keyH * 0.18f),
                                )
                            }
                        }
                    }
                }
                Text("Background opacity ${(bgOpacity * 100).toInt()}%", modifier = Modifier.padding(top = 16.dp))
                Slider(
                    value = bgOpacity,
                    onValueChange = { bgOpacity = it },
                    valueRange = 0.1f..1f,
                )
                Text("Key opacity ${(keyOpacity * 100).toInt()}%")
                Slider(
                    value = keyOpacity,
                    onValueChange = { keyOpacity = it },
                    valueRange = 0.1f..1f,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(onClick = { zoom = 1f; panX = 0f; panY = 0f }) { Text("Reset fit") }
                    TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
                    Button(onClick = {
                        prefs.edit {
                            putFloat(Settings.PREF_BACKGROUND_OPACITY, bgOpacity)
                            putFloat(Settings.PREF_KEY_OPACITY, keyOpacity)
                        }
                        onSave(zoom, panX, panY, viewW, viewH)
                    }) { Text("Save") }
                }
            }
        }
    }
}

private fun decodeDownscaled(ctx: Context, uri: Uri, maxDim: Int): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val rotation = ctx.contentResolver.openInputStream(uri)?.use { input ->
                when (ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
            if (rotation != 0f) {
                val matrix = Matrix().apply { postRotate(rotation) }
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
            }
        }
        bmp
    } catch (_: Exception) {
        null
    }
}

private fun saveCroppedBackground(
    ctx: Context,
    bitmap: Bitmap,
    imageFile: File,
    zoom: Float,
    panX: Float,
    panY: Float,
    viewW: Int,
    viewH: Int,
): Boolean {
    return try {
        val outW = 1080
        val outH = (outW.toFloat() * viewH / viewW).roundToInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(out)
        canvas.drawColor(AndroidColor.BLACK)
        val base = max(viewW.toFloat() / bitmap.width, viewH.toFloat() / bitmap.height)
        val totalScale = base * zoom
        val dstW = bitmap.width * totalScale
        val dstH = bitmap.height * totalScale
        val offsetX = (viewW - dstW) / 2f + panX
        val offsetY = (viewH - dstH) / 2f + panY
        val factor = outW.toFloat() / viewW
        val matrix = Matrix().apply {
            setScale(totalScale * factor, totalScale * factor)
            postTranslate(offsetX * factor, offsetY * factor)
        }
        canvas.drawBitmap(bitmap, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        FileOutputStream(imageFile).use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        Settings.clearCachedBackgroundImages()
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
        true
    } catch (_: Exception) {
        false
    }
}
