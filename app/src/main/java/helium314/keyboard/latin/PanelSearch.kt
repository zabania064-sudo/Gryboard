// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

/**
 * Gryboard v0.3.1: internal panel search routing.
 *
 * An EditText inside the IME's own popup can never receive an input
 * connection from itself, so tapping it brought up no keyboard and soft
 * keys kept committing to the host app (Grimm, v0.3.0). Instead the
 * panel search box is a plain display; tapping it installs [handler]
 * and LatinIME routes key events here while it is set. Returning false
 * lets the event continue through the normal input path (shift, symbol
 * and alphabet layout keys, etc.).
 */
object PanelSearch {
    @Volatile
    var handler: ((codePoint: Int, keyCode: Int, text: String?) -> Boolean)? = null

    @get:JvmStatic
    val isActive: Boolean get() = handler != null

    @JvmStatic
    fun dispatch(codePoint: Int, keyCode: Int, text: String?): Boolean =
        handler?.invoke(codePoint, keyCode, text) ?: false

    @JvmStatic
    fun clear() { handler = null }
}
