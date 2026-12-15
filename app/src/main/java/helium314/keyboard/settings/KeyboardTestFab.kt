// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Gryboard v0.2.1: SwiftKey-style floating keyboard-test button, bottom-right
 * on every settings screen. Tap opens a test-typing panel in place (field
 * auto-focused, keyboard shows) so settings changes can be tried without
 * returning to the dashboard. Close hides the panel and the keyboard.
 * The button is small and corner-anchored; it never covers a full row.
 */
@Composable
fun KeyboardTestOverlay() {
    var open by rememberSaveable { mutableStateOf(false) }
    var testText by rememberSaveable { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    Box(modifier = Modifier.fillMaxSize()) {
        if (open) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                shadowElevation = 8.dp,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Try out your setup", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = {
                            open = false
                            keyboard?.hide()
                        }) { Text("Close") }
                    }
                    OutlinedTextField(
                        value = testText,
                        onValueChange = { testText = it },
                        placeholder = { Text("Test typing here") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .semantics { contentDescription = "Keyboard test field" },
                    )
                }
            }
            LaunchedEffect(Unit) {
                focusRequester.requestFocus()
                keyboard?.show()
            }
        } else {
            FloatingActionButton(
                onClick = { open = true },
                containerColor = Color(0xFF8AB4F8),
                contentColor = Color.Black,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 16.dp, bottom = 20.dp)
                    .size(56.dp)
                    .semantics { contentDescription = "Test keyboard" },
            ) {
                // mini keyboard glyph drawn, no emoji/icon-font dependency
                Canvas(modifier = Modifier.size(30.dp)) {
                    val cols = 4
                    val rows = 3
                    val pad = size.width * 0.06f
                    val keyW = (size.width - pad * (cols + 1)) / cols
                    val keyH = (size.height - pad * (rows + 2)) / (rows + 1)
                    for (r in 0 until rows) {
                        for (c in 0 until cols) {
                            drawRoundRect(
                                color = Color.Black,
                                topLeft = Offset(pad + c * (keyW + pad), pad + r * (keyH + pad)),
                                size = Size(keyW, keyH),
                                cornerRadius = CornerRadius(keyH * 0.3f, keyH * 0.3f),
                            )
                        }
                    }
                    // spacebar
                    drawRoundRect(
                        color = Color.Black,
                        topLeft = Offset(pad + keyW, pad + rows * (keyH + pad)),
                        size = Size(keyW * 2 + pad, keyH),
                        cornerRadius = CornerRadius(keyH * 0.3f, keyH * 0.3f),
                    )
                }
            }
        }
    }
}
