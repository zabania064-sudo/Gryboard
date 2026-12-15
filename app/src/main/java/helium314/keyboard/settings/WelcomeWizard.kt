// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.UncachedInputMethodManagerUtils
import helium314.keyboard.latin.utils.previewDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Gryboard setup (redesigned 0.1.2): top-anchored, one clear action per step,
 * crash logs reachable from EVERY step, never gated behind setup completion.
 * Logic (step detection, intents) unchanged from upstream; presentation only.
 */
@Composable
fun WelcomeWizard(close: () -> Unit, finish: () -> Unit) {
    val ctx = LocalContext.current
    val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    fun determineStep(): Int = when {
        !UncachedInputMethodManagerUtils.isThisImeEnabled(ctx, imm) -> 1
        !UncachedInputMethodManagerUtils.isThisImeCurrent(ctx, imm) -> 2
        else -> 3
    }
    var step by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope { Dispatchers.IO }
    LaunchedEffect(step) {
        if (step == 2) scope.launch {
            while (step == 2 && !UncachedInputMethodManagerUtils.isThisImeCurrent(ctx, imm)) delay(50)
            step = 3
        }
    }
    val cardColor = Color(ContextCompat.getColor(ctx, R.color.setup_step_background))
    val textColor = Color(ContextCompat.getColor(ctx, R.color.setup_text_action))
    val titleColor = Color(ContextCompat.getColor(ctx, R.color.setup_text_title))
    val appName = stringResource(ctx.applicationInfo.labelRes)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        step = determineStep()
    }

    @Composable fun progress(current: Int) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 1..3) {
                Box(
                    Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (i <= current) titleColor else cardColor)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Step $current of 3", style = MaterialTheme.typography.labelLarge,
            color = textColor.copy(alpha = 0.6f))
    }

    @Composable fun stepCard(title: String, instruction: String) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(cardColor).padding(20.dp)
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold, color = titleColor)
            Spacer(Modifier.height(8.dp))
            Text(instruction, style = MaterialTheme.typography.bodyLarge, color = textColor)
        }
    }

    @Composable fun primaryAction(text: String, icon: Painter, action: () -> Unit) {
        Button(
            onClick = action,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = titleColor, contentColor = cardColor)
        ) {
            Icon(icon, null, Modifier.size(22.dp))
            Spacer(Modifier.size(10.dp))
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
    }

    Surface(color = Color(ContextCompat.getColor(ctx, R.color.setup_background))) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp)
        ) {
            Text(
                if (step == 0) stringResource(R.string.setup_welcome_title, appName)
                else stringResource(R.string.setup_steps_title, appName),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold, color = titleColor
            )
            Spacer(Modifier.height(24.dp))
            when (step) {
                0 -> {
                    Image(painterResource(R.drawable.setup_welcome_image), null,
                        Modifier.fillMaxWidth().height(160.dp))
                    Spacer(Modifier.height(24.dp))
                    primaryAction(stringResource(R.string.setup_start_action),
                        painterResource(R.drawable.ic_setup_key)) { step = determineStep() }
                }
                1 -> {
                    progress(1); Spacer(Modifier.height(16.dp))
                    stepCard(stringResource(R.string.setup_step1_title, appName),
                        stringResource(R.string.setup_step1_instruction, appName))
                    Spacer(Modifier.height(16.dp))
                    primaryAction(stringResource(R.string.setup_step1_action),
                        painterResource(R.drawable.ic_setup_key)) {
                        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                        intent.addCategory(Intent.CATEGORY_DEFAULT)
                        launcher.launch(intent)
                    }
                }
                2 -> {
                    progress(2); Spacer(Modifier.height(16.dp))
                    stepCard(stringResource(R.string.setup_step2_title, appName),
                        stringResource(R.string.setup_step2_instruction, appName))
                    Spacer(Modifier.height(16.dp))
                    primaryAction(stringResource(R.string.setup_step2_action),
                        painterResource(R.drawable.ic_setup_select), imm::showInputMethodPicker)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = close, modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp)) {
                        Text(stringResource(R.string.setup_step3_action), color = textColor)
                    }
                }
                else -> {
                    progress(3); Spacer(Modifier.height(16.dp))
                    stepCard(stringResource(R.string.setup_step3_title),
                        stringResource(R.string.setup_step3_instruction, appName))
                    Spacer(Modifier.height(16.dp))
                    var testText by remember { mutableStateOf("") }
                    OutlinedTextField(value = testText, onValueChange = { testText = it },
                        label = { Text("Test typing here") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(16.dp))
                    primaryAction(stringResource(R.string.setup_finish_action),
                        painterResource(R.drawable.ic_setup_check), finish)
                }
            }
            Spacer(Modifier.height(32.dp))
            TextButton(
                onClick = { ctx.startActivity(Intent(ctx, CrashLogActivity::class.java)) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Crash logs (bug catcher)", color = textColor.copy(alpha = 0.7f))
            }
        }
    }
}

@Preview
@Composable
private fun Preview() {
    Theme(previewDark) { Surface { WelcomeWizard({}) {} } }
}
