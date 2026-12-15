// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import helium314.keyboard.latin.CrashCatcher

class CrashLogActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val file = CrashCatcher.latest(this)
        val text = file?.readText() ?: "No crash logs yet. Gryboard has not recorded a crash.\n\nLogs are stored in:\n${CrashCatcher.dir(this).absolutePath}"
        val tv = TextView(this).apply {
            this.text = text; setTextColor(Color.BLACK); textSize = 12f; setPadding(32, 32, 32, 32)
            setTextIsSelectable(true)
        }
        val copy = Button(this).apply {
            this.text = "Copy latest crash log"
            setOnClickListener {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Gryboard crash log", text))
                Toast.makeText(this@CrashLogActivity, "Copied", Toast.LENGTH_SHORT).show()
            }
        }
        val share = Button(this).apply {
            this.text = "Share latest crash log"
            setOnClickListener {
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "Gryboard crash log")
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                startActivity(Intent.createChooser(i, "Share crash log"))
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE)
            addView(copy); addView(share)
            addView(ScrollView(this@CrashLogActivity).apply { addView(tv) })
        }
        setContentView(root)
    }
}
