// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.InputType
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import helium314.keyboard.latin.utils.prefs
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Gryboard v0.2.0 Myu harness: consent-gated IME text injection.
 * OFF by default. Grimm enables per session in Typing settings: a rotating
 * 128-bit token is generated, auto-off after [SESSION_MS], visible
 * notification (tap = kill) + toast when the keyboard opens.
 * Transport v1: ADB broadcast over the existing tunnel:
 *   adb shell am broadcast -a com.grimm.keyboard.HARNESS \
 *     --es token <token> --es text "hello" [--es action commit|delete|enter]
 * Result is returned as broadcast result data (visible in adb output).
 * Hard refusals: disabled/expired, bad token, keyboard inactive (never
 * auto-switches IME), password/PIN fields, payment-app blocklist.
 * Audit log on-device only, records result + text length, never the text.
 */
object MyuHarness {
    const val ACTION = "com.grimm.keyboard.HARNESS"
    const val ACTION_KILL = "com.grimm.keyboard.HARNESS_KILL"
    const val PREF_ENABLED = "gryboard_harness_enabled"
    const val PREF_TOKEN = "gryboard_harness_token"
    const val PREF_EXPIRY = "gryboard_harness_expiry"
    const val SESSION_MS = 15 * 60 * 1000L
    private const val NOTIF_ID = 4711
    private const val CHANNEL_ID = "myu_harness"

    private val paymentBlocklist = listOf(
        "gcash", "maya", "paymaya", "coins.ph", "bank", "bpi", "bdo", "metrobank",
        "landbank", "unionbank", "securitybank", "pnb", "rcbc", "chinabank",
        "paypal", "wise", "wallet", "payment", "checkout"
    )

    fun isActive(ctx: Context): Boolean {
        val p = ctx.prefs()
        if (!p.getBoolean(PREF_ENABLED, false)) return false
        if (System.currentTimeMillis() > p.getLong(PREF_EXPIRY, 0L)) {
            disable(ctx, "expired")
            return false
        }
        return true
    }

    fun enable(ctx: Context): String {
        val token = UUID.randomUUID().toString().replace("-", "")
        ctx.prefs().edit {
            putBoolean(PREF_ENABLED, true)
            putString(PREF_TOKEN, token)
            putLong(PREF_EXPIRY, System.currentTimeMillis() + SESSION_MS)
        }
        audit(ctx, "ENABLED session=15min")
        showIndicator(ctx)
        return token
    }

    fun disable(ctx: Context, reason: String) {
        ctx.prefs().edit {
            putBoolean(PREF_ENABLED, false)
            remove(PREF_TOKEN)
            putLong(PREF_EXPIRY, 0L)
        }
        audit(ctx, "DISABLED reason=$reason")
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIF_ID)
    }

    fun expiry(ctx: Context): Long = ctx.prefs().getLong(PREF_EXPIRY, 0L)
    fun token(ctx: Context): String? = ctx.prefs().getString(PREF_TOKEN, null)

    fun showIndicator(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Myu harness", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val killIntent = Intent(ACTION_KILL).setPackage(ctx.packageName)
        val killPending = PendingIntent.getBroadcast(
            ctx, 0, killIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Myu harness ON")
            .setContentText("Myu can type via Gryboard. Tap to kill.")
            .setOngoing(true)
            .setContentIntent(killPending)
            .build()
        runCatching { nm.notify(NOTIF_ID, notif) }
    }

    /** Called when the keyboard opens: visible indicator while active. */
    fun onKeyboardShown(ctx: Context) {
        if (isActive(ctx)) {
            showIndicator(ctx)
            Toast.makeText(ctx, "Myu harness ON - tap notification to kill", Toast.LENGTH_SHORT).show()
        }
    }

    fun audit(ctx: Context, entry: String) {
        runCatching {
            val file = File(ctx.filesDir, "harness_audit.log")
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            file.appendText("$stamp $entry\n")
            val lines = file.readLines()
            if (lines.size > 200) file.writeText(lines.takeLast(200).joinToString("\n") + "\n")
        }
    }

    fun auditTail(ctx: Context, n: Int = 8): String = runCatching {
        File(ctx.filesDir, "harness_audit.log").readLines().takeLast(n).joinToString("\n")
    }.getOrDefault("")

    /** Returns a result code string; never throws. */
    fun handle(ctx: Context, intent: Intent): String {
        if (intent.action == ACTION_KILL) {
            disable(ctx, "killed-by-tap")
            return "KILLED"
        }
        val text = intent.getStringExtra("text") ?: ""
        val action = intent.getStringExtra("action") ?: "commit"
        fun refuse(code: String): String {
            audit(ctx, "REFUSED $code action=$action len=${text.length}")
            return code
        }
        if (!isActive(ctx)) return refuse("ERR_DISABLED_OR_EXPIRED")
        val expected = token(ctx)
        val given = intent.getStringExtra("token")
        if (expected.isNullOrEmpty() || given != expected) return refuse("ERR_BAD_TOKEN")
        val ime = LatinIME.gryboardInstance ?: return refuse("ERR_KEYBOARD_INACTIVE")
        val editor = ime.currentInputEditorInfo ?: return refuse("ERR_KEYBOARD_INACTIVE")
        val connection = ime.currentInputConnection ?: return refuse("ERR_KEYBOARD_INACTIVE")
        // hard refusal: password / PIN fields
        val inputClass = editor.inputType and InputType.TYPE_MASK_CLASS
        val variation = editor.inputType and InputType.TYPE_MASK_VARIATION
        val isPassword = when (inputClass) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
        if (isPassword) return refuse("ERR_PASSWORD_FIELD")
        // hard refusal: payment apps
        val pkg = (editor.packageName ?: "").lowercase(Locale.US)
        if (paymentBlocklist.any { pkg.contains(it) }) return refuse("ERR_PAYMENT_APP")
        val ok = when (action) {
            "commit" -> connection.commitText(text, 1)
            "delete" -> connection.deleteSurroundingText(text.length.coerceAtLeast(1), 0)
            "enter" -> connection.sendKeyEvent(
                android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ENTER)
            ) && connection.sendKeyEvent(
                android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_ENTER)
            )
            else -> return refuse("ERR_UNKNOWN_ACTION")
        }
        audit(ctx, "${if (ok) "OK" else "FAILED"} action=$action len=${text.length} pkg=$pkg")
        return if (ok) "OK" else "ERR_COMMIT_FAILED"
    }
}

class MyuHarnessReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = runCatching { MyuHarness.handle(context, intent) }
            .getOrElse { "ERR_INTERNAL" }
        // ordered-broadcast result data is visible in `adb shell am broadcast` output
        runCatching {
            resultCode = if (result == "OK" || result == "KILLED") 1 else 0
            resultData = result
        }
    }
}
