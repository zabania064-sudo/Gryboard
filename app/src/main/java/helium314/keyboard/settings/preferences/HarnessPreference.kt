// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.MyuHarness
import helium314.keyboard.settings.Setting
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Gryboard Myu harness consent UI: off by default, per-session enable. */
@Composable
fun HarnessPreference(setting: Setting) {
    val ctx = LocalContext.current
    var active by remember { mutableStateOf(MyuHarness.isActive(ctx)) }
    var token by remember { mutableStateOf(if (active) MyuHarness.token(ctx) else null) }
    var showAudit by remember { mutableStateOf(false) }
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(setting.title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Off by default. When on, Myu can type through Gryboard for 15 minutes " +
                        "with a session token. Password/PIN and payment apps are hard-refused. " +
                        "Tap the notification to kill instantly.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = active,
                onCheckedChange = { on ->
                    if (on) {
                        if (Build.VERSION.SDK_INT >= 33)
                            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        token = MyuHarness.enable(ctx)
                        active = true
                    } else {
                        MyuHarness.disable(ctx, "settings-off")
                        token = null
                        active = false
                    }
                },
            )
        }
        if (active && token != null) {
            val until = SimpleDateFormat("HH:mm", Locale.US).format(Date(MyuHarness.expiry(ctx)))
            Text(
                "Session token (give to Myu): $token\nAuto-off at $until",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Button(
                    onClick = {
                        // Re-validate at tap time: never copy a stale/expired token.
                        val fresh = if (MyuHarness.isActive(ctx)) MyuHarness.token(ctx) else null
                        if (fresh.isNullOrEmpty()) {
                            token = null
                            active = false
                            Toast.makeText(
                                ctx, "Harness expired - token not copied", Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            val clip = ClipData.newPlainText("Gryboard harness token", fresh)
                            if (Build.VERSION.SDK_INT >= 33) {
                                clip.description.extras = PersistableBundle().apply {
                                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                                }
                            }
                            val clipboard =
                                ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(ctx, "Token copied", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) { Text("Copy token") }
                Button(
                    onClick = {
                        MyuHarness.disable(ctx, "kill-button")
                        token = null
                        active = false
                    },
                ) { Text("Kill harness now") }
            }
        }
        TextButton(onClick = { showAudit = !showAudit }) {
            Text(if (showAudit) "Hide audit log" else "Show audit log")
        }
        if (showAudit) {
            Text(
                MyuHarness.auditTail(ctx).ifEmpty { "No harness activity yet." },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
