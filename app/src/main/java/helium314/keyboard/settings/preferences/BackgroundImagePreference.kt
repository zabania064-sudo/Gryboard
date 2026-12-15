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
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.style.TextAlign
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
import kotlin.math.min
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
            onSave = { scale, offsetX, offsetY, frameW, frameH ->
                scope.launch(Dispatchers.IO) {
                    val ok = saveCroppedBackground(ctx, bmp, getFile(), scale, offsetX, offsetY, frameW, frameH)
                    withContext(Dispatchers.Main) {
                        editorBitmap = null
                        if (!ok) showErrorDialog = true
                    }
                }
            },
        )
    }
}

/**
 * Gryboard v0.2.1 crop editor, SwiftKey "Adjust image" shape: fixed
 * keyboard-aspect frame centered on a dimmed stage, image moves/scales
 * behind it, fake keys inside the frame only, sliders in a solid panel
 * below (never over the art). Frame aspect is computed from the real
 * keyboard geometry (display width / keyboard height incl. number row +
 * suggestion strip), and save uses the identical CropMath placement, so
 * the saved background is exactly what was framed. No auto-fit on apply.
 */
@Composable
private fun BackgroundCropEditor(
    bitmap: Bitmap,
    isLandscape: Boolean,
    onDismiss: () -> Unit,
    onSave: (scale: Float, offsetX: Float, offsetY: Float, frameW: Float, frameH: Float) -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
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

    // Real keyboard aspect: display width / (keyboard height + strip).
    val frameAspect = remember(isLandscape) {
        val res = ctx.resources
        val dm = res.displayMetrics
        val numberRow = prefs.getBoolean(Settings.PREF_SHOW_NUMBER_ROW, Defaults.PREF_SHOW_NUMBER_ROW)
        val kbHeight = res.getDimension(R.dimen.config_default_keyboard_height) *
            (if (numberRow && !isLandscape) 1.33f else 1f)
        val strip = res.getDimension(R.dimen.config_suggestions_strip_height)
        val width = if (isLandscape) max(dm.widthPixels, dm.heightPixels) else min(dm.widthPixels, dm.heightPixels)
        (width / (kbHeight + strip)).coerceIn(0.8f, 3.2f)
    }

    var stageW by remember { mutableFloatStateOf(0f) }
    var stageH by remember { mutableFloatStateOf(0f) }
    // Frame rect inside the stage, computed once stage size is known.
    val frameW = if (stageW > 0f) min(stageW - 32f, stageH * frameAspect) else 0f
    val frameH = if (frameW > 0f) frameW / frameAspect else 0f
    val frameX = (stageW - frameW) / 2f
    val frameY = (stageH - frameH) / 2f

    var scale by remember { mutableFloatStateOf(0f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(frameW, frameH) {
        if (!initialized && frameW > 0f) {
            val (s, ox, oy) = CropMath.initialPlacement(bitmap.width, bitmap.height, frameW, frameH)
            scale = s; offsetX = ox; offsetY = oy
            initialized = true
        }
    }

    fun resetFit() {
        if (frameW <= 0f) return
        val (s, ox, oy) = CropMath.initialPlacement(bitmap.width, bitmap.height, frameW, frameH)
        scale = s; offsetX = ox; offsetY = oy
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top bar: back / title / Done (SwiftKey shape)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("←", color = Color.White, style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        "Adjust image",
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                    )
                    TextButton(
                        enabled = initialized,
                        onClick = {
                            prefs.edit {
                                putFloat(Settings.PREF_BACKGROUND_OPACITY, bgOpacity)
                                putFloat(Settings.PREF_KEY_OPACITY, keyOpacity)
                            }
                            onSave(scale, offsetX, offsetY, frameW, frameH)
                        },
                    ) {
                        Text("Done", color = Color(0xFF8AB4F8), style = MaterialTheme.typography.titleMedium)
                    }
                }
                Text(
                    "Pinch to Scale, Drag to Move",
                    color = Color(0xFFBDBDBD),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
                // Stage: dimmed outside, frame centered, image behind frame
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .onSizeChanged { stageW = it.width.toFloat(); stageH = it.height.toFloat() }
                        .pointerInput(bitmap, frameW, frameH) {
                            detectTransformGestures { centroid, pan, gestureZoom, _ ->
                                if (!initialized || frameW <= 0f) return@detectTransformGestures
                                val (zs, zx, zy) = CropMath.zoomAround(
                                    scale, offsetX, offsetY,
                                    centroid.x - frameX, centroid.y - frameY, gestureZoom,
                                    bitmap.width, bitmap.height, frameW, frameH,
                                )
                                scale = zs
                                val (cx, cy) = CropMath.clampOffset(
                                    zx + pan.x, zy + pan.y, zs,
                                    bitmap.width, bitmap.height, frameW, frameH,
                                )
                                offsetX = cx; offsetY = cy
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        if (!initialized || frameW <= 0f) return@Canvas
                        // image behind everything, at frame-relative placement
                        drawImage(
                            image = imageBitmap,
                            dstOffset = IntOffset(
                                (frameX + offsetX).roundToInt(),
                                (frameY + offsetY).roundToInt(),
                            ),
                            dstSize = IntSize(
                                (bitmap.width * scale).roundToInt(),
                                (bitmap.height * scale).roundToInt(),
                            ),
                            alpha = bgOpacity,
                        )
                        // dim everything outside the frame
                        val dim = Color.Black.copy(alpha = 0.68f)
                        drawRect(dim, Offset(0f, 0f), Size(size.width, frameY))
                        drawRect(dim, Offset(0f, frameY + frameH), Size(size.width, size.height - frameY - frameH))
                        drawRect(dim, Offset(0f, frameY), Size(frameX, frameH))
                        drawRect(dim, Offset(frameX + frameW, frameY), Size(size.width - frameX - frameW, frameH))
                        // fake keys inside the frame only, clipped to it
                        clipRect(frameX, frameY, frameX + frameW, frameY + frameH) {
                            val rows = 5
                            val cols = 10
                            val pad = frameW * 0.012f
                            val keyW = (frameW - pad * (cols + 1)) / cols
                            val keyH = (frameH - pad * (rows + 1)) / rows
                            for (r in 0 until rows) {
                                for (c in 0 until cols) {
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = keyOpacity * 0.5f),
                                        topLeft = Offset(frameX + pad + c * (keyW + pad), frameY + pad + r * (keyH + pad)),
                                        size = Size(keyW, keyH),
                                        cornerRadius = CornerRadius(keyH * 0.18f, keyH * 0.18f),
                                    )
                                }
                            }
                        }
                        // frame border
                        drawRect(
                            color = Color.White.copy(alpha = 0.9f),
                            topLeft = Offset(frameX, frameY),
                            size = Size(frameW, frameH),
                            style = Stroke(width = 2f),
                        )
                    }
                }
                // Solid control panel below the stage: readable, never over art
                Surface(color = Color(0xFF1C1C1E), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Background opacity", color = Color.White, style = MaterialTheme.typography.bodyLarge)
                            Text("${(bgOpacity * 100).roundToInt()}%", color = Color(0xFFBDBDBD))
                        }
                        Slider(
                            value = bgOpacity,
                            onValueChange = { bgOpacity = it },
                            valueRange = 0.1f..1f,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = Color(0xFF8AB4F8),
                                inactiveTrackColor = Color(0xFF424242),
                            ),
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Key opacity", color = Color.White, style = MaterialTheme.typography.bodyLarge)
                            Text("${(keyOpacity * 100).roundToInt()}%", color = Color(0xFFBDBDBD))
                        }
                        Slider(
                            value = keyOpacity,
                            onValueChange = { keyOpacity = it },
                            valueRange = 0.1f..1f,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = Color(0xFF8AB4F8),
                                inactiveTrackColor = Color(0xFF424242),
                            ),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            TextButton(onClick = { resetFit() }) {
                                Text("Reset fit", color = Color(0xFFBDBDBD))
                            }
                            TextButton(onClick = onDismiss) {
                                Text(stringResource(android.R.string.cancel), color = Color(0xFFBDBDBD))
                            }
                        }
                    }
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
    scale: Float,
    offsetX: Float,
    offsetY: Float,
    frameW: Float,
    frameH: Float,
): Boolean {
    return try {
        // Exact WYSIWYG: same CropMath placement the editor previewed,
        // output aspect == frame aspect, no auto-fit or re-zoom on apply.
        val outW = 1080
        val outH = CropMath.outputHeight(outW, frameW, frameH)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(out)
        canvas.drawColor(AndroidColor.BLACK)
        val (matrixScale, tx, ty) = CropMath.saveTransform(scale, offsetX, offsetY, frameW, outW)
        val matrix = Matrix().apply {
            setScale(matrixScale, matrixScale)
            postTranslate(tx, ty)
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
