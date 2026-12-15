// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Gryboard bug catcher: local-only crash logs, no SDK, no network. */
object CrashCatcher {
    fun install(ctx: Context) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try { write(ctx, thread.name, e) } catch (_: Throwable) {}
            prev?.uncaughtException(thread, e)
        }
    }
    fun log(ctx: Context, where: String, e: Throwable) {
        try { write(ctx, where, e) } catch (_: Throwable) {}
    }
    fun dir(ctx: Context): File {
        val ext = ctx.getExternalFilesDir(null)
        val base = if (ext != null) File(ext, "crashes") else File(ctx.filesDir, "crashes")
        base.mkdirs(); return base
    }
    fun latest(ctx: Context): File? = dir(ctx).listFiles()?.maxByOrNull { it.lastModified() }
    private fun write(ctx: Context, where: String, e: Throwable) {
        val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
        val ts = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val info = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0) } catch (_: Exception) { null }
        val text = buildString {
            appendLine("Gryboard crash log")
            appendLine("time: ${Date()}")
            appendLine("where: $where")
            appendLine("app: ${info?.versionName} (${info?.versionCode}) package=${ctx.packageName}")
            appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine()
            append(sw.toString())
        }
        File(dir(ctx), "crash-$ts.txt").writeText(text)
        // keep last 20
        dir(ctx).listFiles()?.sortedByDescending { it.lastModified() }?.drop(20)?.forEach { it.delete() }
    }
}
