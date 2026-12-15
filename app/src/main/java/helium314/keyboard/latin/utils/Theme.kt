// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.utils

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.font.FontWeight
import helium314.keyboard.latin.R

@Composable
fun Theme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val material3 = Typography()
    // Gryboard: fixed black/white monochrome, never Material You dynamic color
    val colorScheme = if (dark) darkColorScheme(
        primary = Color.White, onPrimary = Color.Black,
        background = Color.Black, onBackground = Color.White,
        surface = Color(0xFF111111), onSurface = Color.White,
        surfaceVariant = Color(0xFF222222), onSurfaceVariant = Color(0xFFDDDDDD),
        outline = Color(0xFF555555)
    ) else lightColorScheme(
        primary = Color.Black, onPrimary = Color.White,
        background = Color.White, onBackground = Color.Black,
        surface = Color.White, onSurface = Color.Black,
        surfaceVariant = Color(0xFFEEEEEE), onSurfaceVariant = Color(0xFF222222),
        outline = Color(0xFF999999)
    )
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(
            titleLarge = material3.titleLarge.copy(fontWeight = FontWeight.Bold),
            titleMedium = material3.titleMedium.copy(fontWeight = FontWeight.Bold),
            titleSmall = material3.titleSmall.copy(fontWeight = FontWeight.Bold)
        ),
        //shapes = Shapes(),
        content = content
    )
}

const val previewDark = true
