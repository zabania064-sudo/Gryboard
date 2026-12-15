// SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
package helium314.keyboard.latin

import android.app.Application
import android.content.Context
import android.os.Build
import helium314.keyboard.keyboard.emoji.SupportedEmojis
import helium314.keyboard.latin.define.DebugFlags
import helium314.keyboard.latin.dictionary.ExpandableDictionaryUtils
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.FoldableUtils
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.addPinnedKey
import helium314.keyboard.latin.utils.upgradeToolbarPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashCatcher.install(this)
        app = this
        val ctx: Context = this
        DebugFlags.init(this) // needed by several other inits, so do it first

        val scope = CoroutineScope(Dispatchers.Default)
        // other inits can be in parallel, except what depends on SubtypeSettings
        val jobs = listOf(
            scope.launch {
                SubtypeSettings.init(ctx)
                RichInputMethodManager.init(ctx)
                checkVersionUpgrade(ctx)
            },
            scope.launch { FoldableUtils.init(ctx) },
            scope.launch { Settings.init(ctx) },
            // upgrade toolbar on every debug apk start because we may work on adding a new toolbar key
            scope.launch {
                upgradeToolbarPrefs(prefs())
                // Gryboard 0.1.3 one-time: pin emoji + voice for existing installs
                val p = prefs()
                if (!p.getBoolean("gryboard_toolbar_migration_013", false)) {
                    addPinnedKey(p, ToolbarKey.EMOJI); addPinnedKey(p, ToolbarKey.VOICE)
                    // curated toolbar order (emoji/voice/clipboard/settings primary, rest overflow)
                    p.edit().putString(Settings.PREF_TOOLBAR_KEYS, helium314.keyboard.latin.utils.defaultToolbarPref).apply()
                    p.edit().putBoolean("gryboard_toolbar_migration_013", true).apply()
                }
                // Gryboard 0.2.2 one-time: SwiftKey visual parity (rounded bordered keys,
                // slim toolbar, no pinned icons compressing suggestions, emoji bottom-row only)
                if (!p.getBoolean("gryboard_parity_migration_022", false)) {
                    p.edit()
                        .putString(Settings.PREF_TOOLBAR_KEYS, helium314.keyboard.latin.utils.defaultToolbarPref)
                        .putString(Settings.PREF_PINNED_TOOLBAR_KEYS, helium314.keyboard.latin.utils.defaultPinnedToolbarPref)
                        .putString(Settings.PREF_THEME_STYLE, helium314.keyboard.keyboard.KeyboardTheme.STYLE_ROUNDED)
                        .putBoolean(Settings.PREF_THEME_KEY_BORDERS, true)
                        .putBoolean("gryboard_parity_migration_022", true)
                        .apply()
                }

                // Gryboard 0.2.3 one-time: undo 0.2.2 Rounded-style clobber (dark opaque pill keys
                // hiding background). Restore Material bordered style; never touch user opacity.
                if (!p.getBoolean("gryboard_gapfix_migration_023", false)) {
                    val e = p.edit()
                    if (p.getString(Settings.PREF_THEME_STYLE, null) == helium314.keyboard.keyboard.KeyboardTheme.STYLE_ROUNDED)
                        e.putString(Settings.PREF_THEME_STYLE, helium314.keyboard.keyboard.KeyboardTheme.STYLE_MATERIAL)
                    e.putBoolean(Settings.PREF_THEME_KEY_BORDERS, true)
                    if (!p.contains(Settings.PREF_KEY_OPACITY))
                        e.putFloat(Settings.PREF_KEY_OPACITY, 0.72f)
                    e.putBoolean("gryboard_gapfix_migration_023", true).apply()
                }
                // Gryboard 0.2.4 one-time: huge-gap root cause was gap-scale prefs
                // (upstream narrow-gaps migration wrote 1.75/1.1; defaults 1.0) multiplying
                // gap fractions. Force tight scale + SwiftKey muted key opacity once.
                if (!p.getBoolean("gryboard_shading_migration_024", false)) {
                    val e = p.edit()
                    for (i in 0..3) {
                        val key = helium314.keyboard.latin.settings.createPrefKeyForBooleanSettings(
                            Settings.PREF_KEY_GAP_SCALE_PREFIX, i, 2)
                        e.putFloat(key, 0.65f)
                    }
                    e.putFloat(Settings.PREF_KEY_OPACITY, 0.55f)
                    e.putBoolean("gryboard_shading_migration_024", true).apply()
                }
                // Gryboard 0.2.0 one-time: SwiftKey-style number row + key popup preview
                if (!p.getBoolean("gryboard_customization_migration_020", false)) {
                    p.edit()
                        .putString(Settings.PREF_TOOLBAR_KEYS, helium314.keyboard.latin.utils.defaultToolbarPref)
                        .putString(Settings.PREF_PINNED_TOOLBAR_KEYS, helium314.keyboard.latin.utils.defaultPinnedToolbarPref)
                        .putBoolean(Settings.PREF_SHOW_NUMBER_ROW, true)
                        .putBoolean(Settings.PREF_POPUP_ON, true)
                        .putBoolean("gryboard_customization_migration_020", true)
                        .apply()
                }
            },
            scope.launch { transferOldPinnedClips(ctx) }, // todo: remove in a few months, maybe end 2026
            scope.launch { Defaults.initDynamicDefaults(ctx) }
        )
        runBlocking { jobs.joinAll() } // word should be finished before anything else is started

        scope.launch { // do some uncritical work in background for faster startup
            SupportedEmojis.load(this@App)
            ExpandableDictionaryUtils.initUpToDateDicts(this@App)
            LayoutUtilsCustom.removeMissingLayouts(this@App)
            val packageInfo = packageManager.getPackageInfo(packageName, 0)
            @Suppress("DEPRECATION")
            Log.i(
                "startup", "Starting ${applicationInfo.processName} version ${packageInfo.versionName} (${
                    packageInfo.versionCode
                }) on Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
            )
        }
    }

    companion object {
        // used so JniUtils can access application once
        private var app: App? = null
        fun getApp(): App? {
            val application = app
            app = null
            return application
        }
    }
}
