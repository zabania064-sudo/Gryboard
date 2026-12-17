/*
 * Copyright (C) 2011 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */
package helium314.keyboard.latin.suggestions

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.GestureDetector
import android.view.GestureDetector.SimpleOnGestureListener
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.View.OnLongClickListener
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageButton
import android.graphics.drawable.ColorDrawable
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.R
import helium314.keyboard.latin.StickerStore
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.define.DebugFlags
import helium314.keyboard.latin.settings.DebugSettings
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.ToolbarMode
import helium314.keyboard.latin.utils.addPinnedKey
import helium314.keyboard.latin.utils.createToolbarKey
import helium314.keyboard.latin.utils.dpToPx
import helium314.keyboard.latin.utils.getEnabledToolbarKeys
import helium314.keyboard.latin.utils.getPinnedToolbarKeys
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.removeFirst
import helium314.keyboard.latin.utils.removePinnedKey
import helium314.keyboard.latin.utils.setToolbarButtonsActivatedStateOnPrefChange
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.min
import androidx.core.view.isGone
import helium314.keyboard.latin.utils.onClickToolbarKey
import helium314.keyboard.latin.utils.onLongClickToolbarKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SuppressLint("InflateParams")
class SuggestionStripView(context: Context, attrs: AttributeSet?, defStyle: Int) :
    RelativeLayout(context, attrs, defStyle), View.OnClickListener, OnLongClickListener, OnSharedPreferenceChangeListener {

    /** Construct a [SuggestionStripView] for showing suggestions to be picked by the user. */
    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, R.attr.suggestionStripViewStyle)

    interface Listener {
        fun pickSuggestionManually(word: SuggestedWordInfo?)
        fun onCodeInput(primaryCode: Int, x: Int, y: Int, isKeyRepeat: Boolean)
        fun removeSuggestion(word: String?)
        fun removeExternalSuggestions()
        fun onSwipeDownOnToolbar()
        fun onStickerContent(content: androidx.core.view.inputmethod.InputContentInfoCompat)
        fun onEmojiText(text: String)
    }

    private val moreSuggestionsContainer: View
    private val wordViews = ArrayList<TextView>()
    private val debugInfoViews = ArrayList<TextView>()
    private val dividerViews = ArrayList<View>()

    init {
        val inflater = LayoutInflater.from(context)
        inflater.inflate(R.layout.suggestions_strip, this)
        moreSuggestionsContainer = inflater.inflate(R.layout.more_suggestions, null)

        val colors = Settings.getValues().mColors
        colors.setBackground(this, ColorType.STRIP_BACKGROUND)
        repeat(SuggestedWords.MAX_SUGGESTIONS) {
            val word = TextView(context, null, R.attr.suggestionWordStyle)
            word.contentDescription = resources.getString(R.string.spoken_empty_suggestion)
            word.setOnClickListener(this)
            word.setOnLongClickListener(this)
            colors.setBackground(word, ColorType.STRIP_BACKGROUND)
            wordViews.add(word)
            val divider = inflater.inflate(R.layout.suggestion_divider, null)
            dividerViews.add(divider)
            val info = TextView(context, null, R.attr.suggestionWordStyle)
            info.setTextColor(colors.get(ColorType.KEY_TEXT))
            info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, DEBUG_INFO_TEXT_SIZE_IN_DIP)
            debugInfoViews.add(info)
        }

        DEBUG_SUGGESTIONS = context.prefs().getBoolean(DebugSettings.PREF_SHOW_SUGGESTION_INFOS, Defaults.PREF_SHOW_SUGGESTION_INFOS)
    }

    // toolbar views, drawables and setup
    private val toolbar: ViewGroup = findViewById(R.id.toolbar)
    private val toolbarContainer: View = findViewById(R.id.toolbar_container)
    private val pinnedKeys: ViewGroup = findViewById(R.id.pinned_keys)
    private val suggestionsStrip: ViewGroup = findViewById(R.id.suggestions_strip)
    private val toolbarExpandKey = findViewById<ImageButton>(R.id.suggestions_strip_toolbar_key)
    private val toolbarHolder: ViewGroup = findViewById(R.id.toolbar_holder)
    private val toolbarInline: ViewGroup = findViewById(R.id.toolbar_inline)
    private var toolbarInlineVisible = false // Gryboard v0.2.6 inline strip swap, no floating menu
    private val incognitoIcon = KeyboardIconsSet.instance.getNewDrawable(ToolbarKey.INCOGNITO.name, context)
    private val toolbarArrowIcon = KeyboardIconsSet.instance.getNewDrawable(KeyboardIconsSet.NAME_TOOLBAR_KEY, context)
    private val defaultToolbarBackground: Drawable = toolbarExpandKey.background
    private val enabledToolKeyBackground = GradientDrawable()
    private var direction = 1 // 1 if LTR, -1 if RTL

    private val toolbarKeyLayoutParams = LinearLayout.LayoutParams(
        resources.getDimensionPixelSize(R.dimen.config_suggestions_strip_edge_key_width),
        LinearLayout.LayoutParams.MATCH_PARENT
    )

    init {
        val colors = Settings.getValues().mColors

        // expand key
        // weird way of setting size (default is config_suggestions_strip_edge_key_width)
        // but better not change it or people will complain
        // Gryboard v0.2.5 root fix: layoutParams.height is MATCH_PARENT (-1);
        // min(-1, stripHeight) made chevron width MATCH_PARENT (centered icon,
        // predictions invisible). Explicit square size at LEFT of prediction row.
        val chevronSize = 36.dpToPx(resources)
        toolbarExpandKey.layoutParams = LinearLayout.LayoutParams(
            chevronSize, LinearLayout.LayoutParams.MATCH_PARENT
        )
        colors.setBackground(toolbarExpandKey, ColorType.STRIP_BACKGROUND) // necessary because background is re-used for defaultToolbarBackground
        colors.setColor(toolbarExpandKey, ColorType.TOOL_BAR_EXPAND_KEY)
        colors.setColor(toolbarExpandKey.background, ColorType.STRIP_BACKGROUND) // Gryboard: no accent circle, calm strip

        // background indicator for pinned keys
        val color = colors.get(ColorType.TOOL_BAR_KEY_ENABLED_BACKGROUND) or -0x1000000 // ignore alpha (in Java this is more readable 0xFF000000)
        enabledToolKeyBackground.colors = intArrayOf(color, Color.TRANSPARENT)
        enabledToolKeyBackground.gradientType = GradientDrawable.RADIAL_GRADIENT
        enabledToolKeyBackground.gradientRadius = resources.getDimensionPixelSize(R.dimen.config_suggestions_strip_height) / 2.1f

        // Gryboard v0.2.4: chevron at left of prediction row; tools pop upward on press
        toolbarExpandKey.setImageDrawable(toolbarArrowIcon)
        toolbarExpandKey.rotation = 0f
        toolbarHolder.visibility = GONE

        // toolbar keys setup (no need to hide them any more when locked, because then suggestion strip is gone anyway
        for (key in getEnabledToolbarKeys(context.prefs())) {
            val button = createToolbarKey(context, key)
            button.layoutParams = toolbarKeyLayoutParams
            setupKey(button, colors)
            toolbar.addView(button)
        }
        for (pinnedKey in getPinnedToolbarKeys(context.prefs())) {
            val button = createToolbarKey(context, pinnedKey)
            button.layoutParams = toolbarKeyLayoutParams
            setupKey(button, colors)
            pinnedKeys.addView(button)
            val pinnedKeyInToolbar = toolbar.findViewWithTag<View>(pinnedKey)
            if (pinnedKeyInToolbar != null && Settings.getValues().mQuickPinToolbarKeys)
                pinnedKeyInToolbar.background = enabledToolKeyBackground
        }
        toolbarContainer.doOnNextLayout {
            // set min with of the toolbar so the weight of the toolbar keys actually does something
            // todo: results in requestLayout() improperly called by android.widget.LinearLayout during layout: running second layout pass
            toolbar.minimumWidth = toolbarContainer.width
        }

        updateKeys()
    }

    private lateinit var listener: Listener
    private var suggestedWords = SuggestedWords.emptyInstance
    private var startIndexOfMoreSuggestions = 0
    private var isExternalSuggestionVisible = false // Required to disable the more suggestions if other suggestions are visible
    private val layoutHelper = SuggestionStripLayoutHelper(context, attrs, defStyle, wordViews, dividerViews, debugInfoViews)
    private val moreSuggestionsView = moreSuggestionsContainer.findViewById<MoreSuggestionsView>(R.id.more_suggestions_view).apply {
        val slidingListener = object : SimpleOnGestureListener() {
            override fun onScroll(down: MotionEvent?, me: MotionEvent, deltaX: Float, deltaY: Float): Boolean {
                if (down == null) return false
                val dy = me.y - down.y
                val dx = me.x - down.x

                if (Settings.getValues().mToolbarSwipeDownToHide && dy > 50.dpToPx(resources) && abs(dy) > abs(dx)) {
                    listener.onSwipeDownOnToolbar()
                    return true
                }

                return if (!isExternalSuggestionVisible && !toolbarInlineVisible && deltaY > 0 && dy < (-10).dpToPx(resources)) showMoreSuggestions()
                else false
            }
        }
        gestureDetector = GestureDetector(context, slidingListener)
    }

    // public stuff

    val isShowingMoreSuggestionPanel get() = moreSuggestionsView.isShowingInParent

    /** A connection back to the input method. */
    fun setListener(newListener: Listener, inputView: View) {
        listener = newListener
        moreSuggestionsView.listener = newListener
        moreSuggestionsView.mainKeyboardView = inputView.findViewById(R.id.keyboard_view)
    }

    fun setRtl(isRtlLanguage: Boolean) {
        val newLayoutDirection: Int
        if (!Settings.getValues().mVarToolbarDirection)
            newLayoutDirection = LAYOUT_DIRECTION_LOCALE
        else {
            newLayoutDirection = if (isRtlLanguage) LAYOUT_DIRECTION_RTL else LAYOUT_DIRECTION_LTR
            direction = if (isRtlLanguage) -1 else 1
            toolbarExpandKey.scaleX = (if (!toolbarInlineVisible) 1f else -1f) * direction
        }
        layoutDirection = newLayoutDirection
        suggestionsStrip.layoutDirection = newLayoutDirection
    }

    fun setToolbarVisibility(toolbarVisible: Boolean) {
        // Gryboard v0.2.6 (Grimm): chevron temporarily clears the prediction
        // row and toolbar icons spread IN its place; toggle back to predictions.
        // No floating menu.
        toolbarInlineVisible = toolbarVisible
        if (toolbarVisible) {
            if (toolbarInline.childCount == 0) {
                // v0.2.8: ICON entry (Grimm), not the "Stickers" word
                toolbarInline.addView(android.widget.ImageView(context).apply {
                    setImageResource(R.drawable.ic_emoji_emoticons)
                    imageTintList = android.content.res.ColorStateList.valueOf(
                        Settings.getValues().mColors.get(ColorType.TOOL_BAR_KEY))
                    contentDescription = "Custom emoji and stickers"
                    scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                    setPadding(8.dpToPx(resources), 8.dpToPx(resources), 8.dpToPx(resources), 8.dpToPx(resources))
                    setOnClickListener { setToolbarVisibility(false); showStickerPanel() }
                }, LinearLayout.LayoutParams(
                    44.dpToPx(resources), LinearLayout.LayoutParams.MATCH_PARENT))
                // v0.3.0 GIF icon beside emoji icon in chevron strip
                toolbarInline.addView(TextView(context).apply {
                    text = "GIF"; textSize = 13f
                    gravity = android.view.Gravity.CENTER
                    setTextColor(Settings.getValues().mColors.get(ColorType.TOOL_BAR_KEY))
                    contentDescription = "GIF search and favorites"
                    setOnClickListener { setToolbarVisibility(false); showStickerPanel("gif") }
                }, LinearLayout.LayoutParams(
                    44.dpToPx(resources), LinearLayout.LayoutParams.MATCH_PARENT))
                (toolbarHolder.parent as? ViewGroup)?.removeView(toolbarHolder)
                toolbarHolder.visibility = VISIBLE
                toolbarContainer.isVisible = true
                pinnedKeys.isVisible = true
                toolbarInline.addView(toolbarHolder, LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            }
            suggestionsStrip.visibility = GONE
            toolbarInline.visibility = VISIBLE
            toolbarInline.post { toolbar.minimumWidth = toolbarContainer.width } // icons spread across strip
        } else {
            toolbarInline.visibility = GONE
            suggestionsStrip.visibility = VISIBLE
        }
        toolbarExpandKey.rotation = if (toolbarVisible) 90f * direction else 0f
    }

    private var stickerPopup: PopupWindow? = null

    /**
     * Gryboard panel v0.3.0: Emoji / Stickers / GIF / Favorites tabs in the
     * same tinted window inside the keyboard (v0.2.5). Locked v0.2.6 strip
     * surface untouched; v0.2.9 uniform alignment kept, custom emoji a bit
     * larger (38dp image, 7 cols) per Grimm, not back to oversized v0.2.5.
     * Long-press any item = star/unstar favorite. GIF network only on
     * GIF-tab open / category tap / search submit.
     */
    private fun showStickerPanel(initialTab: String = helium314.keyboard.latin.Sticker.TYPE_EMOJI) {
        if (windowToken == null) return
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = 14.dpToPx(resources).toFloat()
                setColor(0xF21F1B18.toInt())
            }
            setPadding(10.dpToPx(resources), 8.dpToPx(resources), 10.dpToPx(resources), 8.dpToPx(resources))
        }
        // v0.3.1: search box is a DISPLAY, not an EditText. An EditText in
        // the IME's own popup never gets an input connection from itself,
        // so no keyboard came up (Grimm). Tapping it enters internal
        // search mode: panel floats above the strip, the letter keyboard
        // stays fully visible, and LatinIME routes keys to the query via
        // PanelSearch instead of the host app.
        var queryText = ""
        var hintText = "Search :shortcode: or pack"
        var searchMode = false
        val backBtn = TextView(context).apply {
            text = "\u2190"; textSize = 18f; setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER
            visibility = GONE
            contentDescription = "Back to panel"
        }
        val search = TextView(context).apply {
            text = hintText
            setTextColor(0xFF9A9189.toInt())
            textSize = 14f
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(8.dpToPx(resources), 10.dpToPx(resources), 8.dpToPx(resources), 10.dpToPx(resources))
            background = GradientDrawable().apply {
                cornerRadius = 10.dpToPx(resources).toFloat(); setColor(0xFF2A2521.toInt())
            }
            contentDescription = "Search"
        }
        val clearBtn = TextView(context).apply {
            text = "\u2715"; textSize = 14f; setTextColor(0xFF9A9189.toInt())
            gravity = android.view.Gravity.CENTER
            visibility = GONE
            contentDescription = "Clear search"
        }
        val searchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(backBtn, LinearLayout.LayoutParams(40.dpToPx(resources), 44.dpToPx(resources)))
            addView(search, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(clearBtn, LinearLayout.LayoutParams(36.dpToPx(resources), 44.dpToPx(resources)))
        }
        fun refreshSearchBox() {
            if (queryText.isEmpty()) {
                search.text = hintText
                search.setTextColor(0xFF9A9189.toInt())
            } else {
                search.text = queryText + if (searchMode) "\u258f" else ""
                search.setTextColor(Color.WHITE)
            }
            clearBtn.visibility = if (queryText.isEmpty()) GONE else VISIBLE
            backBtn.visibility = if (searchMode) VISIBLE else GONE
        }
        // tab: emoji | sticker | gif | fav
        var panelTab = initialTab
        val tabRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val chipScroll = android.widget.HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val chipRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        chipScroll.addView(chipRow)
        val status = TextView(context).apply {
            setTextColor(0xFF9A9189.toInt()); textSize = 11f
            setPadding(4.dpToPx(resources), 2.dpToPx(resources), 4.dpToPx(resources), 2.dpToPx(resources))
        }
        root.addView(tabRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(searchRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(chipScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val gridScroll = android.widget.ScrollView(context)
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        gridScroll.addView(grid)
        root.addView(gridScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 220.dpToPx(resources)))

        lateinit var rebuildFn: (String) -> Unit
        fun toast(msg: String) =
            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()

        fun emptyText(msg: String) {
            grid.removeAllViews()
            grid.addView(TextView(context).apply {
                text = msg; setTextColor(Color.WHITE); textSize = 13f
                setPadding(6.dpToPx(resources), 12.dpToPx(resources), 6.dpToPx(resources), 12.dpToPx(resources))
            })
        }

        // ---- sticker / emoji / favorite-sticker cells (v0.2.9 alignment) ----
        fun stickerGrid(items: List<helium314.keyboard.latin.Sticker>, emptyMsg: String) {
            grid.removeAllViews()
            if (items.isEmpty()) { emptyText(emptyMsg); return }
            val cols = 7
            items.chunked(cols).forEach { rowItems ->
                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                rowItems.forEach { sticker ->
                    val imgDp = if (sticker.isEmoji) 38 else 44
                    val cell = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = android.view.Gravity.CENTER_HORIZONTAL
                        setPadding(2.dpToPx(resources), 2.dpToPx(resources), 2.dpToPx(resources), 2.dpToPx(resources))
                        setOnClickListener {
                            listener.onStickerContent(sticker.contentInfo(context))
                            stickerPopup?.dismiss()
                        }
                        setOnLongClickListener {
                            val nowFav = !sticker.favorite
                            helium314.keyboard.latin.StickerStore.setFavorite(context, sticker, nowFav)
                            toast(if (nowFav) "★ :${sticker.shortcode}: favorited" else ":${sticker.shortcode}: unfavorited")
                            rebuildFn(queryText)
                            true
                        }
                    }
                    val img = android.widget.ImageView(context).apply {
                        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                        contentDescription = ":${sticker.shortcode}:"
                        try {
                            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
                            setImageBitmap(android.graphics.BitmapFactory.decodeFile(sticker.file(context).absolutePath, opts))
                        } catch (e: Exception) { }
                    }
                    cell.addView(img, LinearLayout.LayoutParams(imgDp.dpToPx(resources), imgDp.dpToPx(resources)).apply {
                        gravity = android.view.Gravity.CENTER_HORIZONTAL
                    })
                    cell.addView(TextView(context).apply {
                        text = (if (sticker.favorite) "★" else "") + ":${sticker.shortcode}:"
                        setTextColor(0xFFD8D0C8.toInt()); textSize = 8.5f
                        gravity = android.view.Gravity.CENTER
                        includeFontPadding = false
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                    row.addView(cell, LinearLayout.LayoutParams(0, 62.dpToPx(resources), 1f))
                }
                repeat(cols - rowItems.size) {
                    row.addView(android.view.View(context),
                        LinearLayout.LayoutParams(0, 62.dpToPx(resources), 1f))
                }
                grid.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 62.dpToPx(resources)))
            }
        }

        // ---- GIF cells ----
        fun sendGif(item: helium314.keyboard.latin.GifItem) {
            status.text = "Sending ${item.title}…"
            Thread {
                val file = helium314.keyboard.latin.GifStore.downloadToCache(context, item)
                post {
                    if (file == null) { status.text = "Download failed. Check connection, tap again."; return@post }
                    val stored = item.copy(localPath = file.absolutePath)
                    helium314.keyboard.latin.GifStore.recordUsed(context, stored)
                    val info = stored.contentInfo(context)
                    if (info != null) {
                        listener.onStickerContent(info) // commitContent, clipboard fallback in listener
                        stickerPopup?.dismiss()
                    } else status.text = "Could not attach GIF."
                }
            }.start()
        }

        fun gifGrid(items: List<helium314.keyboard.latin.GifItem>, emptyMsg: String) {
            grid.removeAllViews()
            if (items.isEmpty()) { emptyText(emptyMsg); return }
            val cols = 3
            items.chunked(cols).forEach { rowItems ->
                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                rowItems.forEach { item ->
                    val cell = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = android.view.Gravity.CENTER_HORIZONTAL
                        setPadding(3.dpToPx(resources), 3.dpToPx(resources), 3.dpToPx(resources), 3.dpToPx(resources))
                        setOnClickListener { sendGif(item) }
                        setOnLongClickListener {
                            val nowFav = !item.favorite
                            status.text = if (nowFav) "★ Saving favorite…" else "Unfavoriting…"
                            Thread {
                                if (item.source == "Local") {
                                    val sid = item.id.removePrefix("local:")
                                    helium314.keyboard.latin.StickerStore.load(context)
                                        .firstOrNull { it.id == sid }?.let {
                                            helium314.keyboard.latin.StickerStore.setFavorite(context, it, nowFav)
                                        }
                                } else {
                                    helium314.keyboard.latin.GifStore.setFavorite(context, item, nowFav)
                                }
                                post {
                                    toast(if (nowFav) "★ GIF favorited" else "GIF unfavorited")
                                    rebuildFn(queryText)
                                }
                            }.start()
                            true
                        }
                    }
                    val img = android.widget.ImageView(context).apply {
                        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                        contentDescription = item.title
                        setBackgroundColor(0xFF2A2521.toInt())
                    }
                    cell.addView(img, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 72.dpToPx(resources)))
                    cell.addView(TextView(context).apply {
                        text = (if (item.favorite) "★ " else "") + item.title + " · " + item.source
                        setTextColor(0xFFD8D0C8.toInt()); textSize = 8.5f
                        gravity = android.view.Gravity.CENTER
                        includeFontPadding = false
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                    row.addView(cell, LinearLayout.LayoutParams(0, 92.dpToPx(resources), 1f))
                    // async preview: local file first, else provider still
                    Thread {
                        val bmp = try {
                            val f = item.file(context)
                            if (f != null) {
                                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
                                android.graphics.BitmapFactory.decodeFile(f.absolutePath, opts)
                            } else {
                                helium314.keyboard.latin.GifStore.fetchPreview(item)?.let { bytes ->
                                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                }
                            }
                        } catch (e: Exception) { null }
                        if (bmp != null) post { img.setImageBitmap(bmp) }
                    }.start()
                }
                repeat(cols - rowItems.size) {
                    row.addView(android.view.View(context),
                        LinearLayout.LayoutParams(0, 92.dpToPx(resources), 1f))
                }
                grid.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 92.dpToPx(resources)))
            }
        }

        fun loadGifCategory(category: String) {
            status.text = "nekos.best · $category…"
            Thread {
                try {
                    val items = helium314.keyboard.latin.GifStore.nekosCategory(category)
                    val favIds = helium314.keyboard.latin.GifStore.favorites(context).map { it.id }.toSet()
                    post {
                        status.text = "nekos.best · $category · tap send, long-press ★"
                        gifGrid(items.map { it.copy(favorite = it.id in favIds) }, "No GIFs returned.")
                    }
                } catch (e: Exception) {
                    post { status.text = "nekos.best failed: ${e.message}" }
                }
            }.start()
        }

        fun gifChips() {
            chipRow.removeAllViews()
            fun chip(label: String, action: () -> Unit) {
                chipRow.addView(TextView(context).apply {
                    text = label; textSize = 12f; setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        cornerRadius = 12.dpToPx(resources).toFloat(); setColor(0xFF2A2521.toInt())
                    }
                    setPadding(10.dpToPx(resources), 5.dpToPx(resources), 10.dpToPx(resources), 5.dpToPx(resources))
                    setOnClickListener { action() }
                }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 4.dpToPx(resources), 6.dpToPx(resources), 4.dpToPx(resources))
                })
            }
            chip("Recent") {
                status.text = "History · separate from ★ favorites"
                gifGrid(helium314.keyboard.latin.GifStore.history(context),
                    "No GIF history yet. Send one and it lands here.")
            }
            chip("Local") {
                status.text = "Local GIF library (imported)"
                gifGrid(helium314.keyboard.latin.GifStore.localGifs(context),
                    "No local GIFs. Import GIFs in Settings, Emoji, Custom emoji and stickers.")
            }
            helium314.keyboard.latin.GifStore.NEKOS_CATEGORIES.forEach { cat ->
                chip(cat) { loadGifCategory(cat) }
            }
        }


        fun emojiGrid(items: List<helium314.keyboard.latin.EmojiEntry>, emptyMsg: String) {
            grid.removeAllViews()
            if (items.isEmpty()) { emptyText(emptyMsg); return }
            val cols = 8
            items.chunked(cols).forEach { rowItems ->
                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                rowItems.forEach { entry ->
                    row.addView(TextView(context).apply {
                        text = entry.emoji; textSize = 26f
                        gravity = android.view.Gravity.CENTER
                        contentDescription = entry.name
                        setOnClickListener {
                            helium314.keyboard.latin.EmojiData.recordUsed(context, entry)
                            listener.onEmojiText(entry.emoji)
                        }
                        setOnLongClickListener {
                            val vars = helium314.keyboard.latin.EmojiData.variants(context, entry)
                            if (vars.size > 1) {
                                status.text = entry.name.substringBefore(":") + " · skin tones / variants"
                                emojiGrid(vars, "")
                            } else status.text = entry.name
                            true
                        }
                    }, LinearLayout.LayoutParams(0, 46.dpToPx(resources), 1f))
                }
                repeat(cols - rowItems.size) {
                    row.addView(android.view.View(context),
                        LinearLayout.LayoutParams(0, 46.dpToPx(resources), 1f))
                }
                grid.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 46.dpToPx(resources)))
            }
        }

        fun emojiChips() {
            chipRow.removeAllViews()
            fun chip(label: String, action: () -> Unit) {
                chipRow.addView(TextView(context).apply {
                    text = label; textSize = 12f; setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        cornerRadius = 12.dpToPx(resources).toFloat(); setColor(0xFF2A2521.toInt())
                    }
                    setPadding(10.dpToPx(resources), 5.dpToPx(resources), 10.dpToPx(resources), 5.dpToPx(resources))
                    setOnClickListener { action() }
                }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 4.dpToPx(resources), 6.dpToPx(resources), 4.dpToPx(resources))
                })
            }
            chip("Recent") {
                status.text = "Recent emoji"
                emojiGrid(helium314.keyboard.latin.EmojiData.recent(context),
                    "No recent emoji yet. Tap any emoji and it lands here.")
            }
            helium314.keyboard.latin.EmojiData.groups(context).forEach { group ->
                chip(group) {
                    status.text = group + " · long-press = skin tones"
                    emojiGrid(helium314.keyboard.latin.EmojiData.byGroup(context, group), "Empty.")
                }
            }
        }

        fun rebuild(query: String) {
            rebuildFn = ::rebuild
            val all = helium314.keyboard.latin.StickerStore.load(context)
            chipScroll.visibility = if (panelTab == "gif" || panelTab == "default") VISIBLE else GONE
            when (panelTab) {
                "gif" -> {
                    hintText = "Search GIFs, enter to search"
                    if (query.isBlank()) {
                        status.text = "Tap a reaction, Recent, or Local. Long-press = ★"
                        gifGrid(helium314.keyboard.latin.GifStore.history(context).ifEmpty {
                            helium314.keyboard.latin.GifStore.localGifs(context)
                        }, "Pick a reaction category above, or search.")
                    }
                    // non-blank query searches on IME enter only, not per keystroke
                }
                "default" -> {
                    hintText = "Search emoji by name, e.g. fire, cat, laugh"
                    emojiChips()
                    if (query.isBlank()) {
                        status.text = "All Unicode emoji · search, category, or Recent · long-press = skin tones"
                        emojiGrid(helium314.keyboard.latin.EmojiData.recent(context).ifEmpty {
                            helium314.keyboard.latin.EmojiData.byGroup(context, "Smileys & Emotion")
                        }, "Search above.")
                    } else {
                        val results = helium314.keyboard.latin.EmojiData.search(context, query)
                        status.text = results.size.toString() + " emoji for \"" + query + "\""
                        emojiGrid(results, "No emoji match \"" + query + "\". Try a simpler word.")
                    }
                }
                "fav" -> {
                    hintText = "Search favorites"
                    status.text = "★ favorites · long-press to unstar"
                    val q = query.trim().trim(':').lowercase()
                    val favStickers = all.filter { it.favorite &&
                        (q.isEmpty() || it.shortcode.contains(q) || it.pack.lowercase().contains(q)) }
                    val favGifs = helium314.keyboard.latin.GifStore.favorites(context)
                        .filter { q.isEmpty() || it.title.lowercase().contains(q) }
                    if (favStickers.isEmpty() && favGifs.isEmpty()) {
                        emptyText("No favorites yet. Long-press any emoji, sticker or GIF to ★ it.")
                    } else {
                        // stickers first in their grid, then GIFs appended below
                        stickerGrid(favStickers, "")
                        if (favGifs.isNotEmpty()) {
                            val keep = ArrayList<View>()
                            for (i in 0 until grid.childCount) keep.add(grid.getChildAt(i))
                            gifGrid(favGifs, "")
                            val gifRows = ArrayList<View>()
                            for (i in 0 until grid.childCount) gifRows.add(grid.getChildAt(i))
                            grid.removeAllViews()
                            keep.forEach { grid.addView(it) }
                            gifRows.forEach { grid.addView(it) }
                        }
                    }
                }
                else -> {
                    hintText = "Search :shortcode: or pack"
                    status.text = "Long-press = ★ favorite"
                    val items = helium314.keyboard.latin.StickerStore.search(
                        all.filter { it.type == panelTab }, query)
                    stickerGrid(items, when {
                        all.none { it.type == panelTab } ->
                            if (panelTab == helium314.keyboard.latin.Sticker.TYPE_EMOJI)
                                "No custom emoji yet. Settings, Emoji, Custom emoji and stickers, Emoji tab, Add as Emoji."
                            else "No stickers yet. Settings, Emoji, Custom emoji and stickers, Stickers tab, Add as Sticker."
                        else -> "No match for :$query:"
                    })
                }
            }
        }

        // (refreshSearchBox called by callers after rebuild)
        lateinit var refreshTabs: () -> Unit
        fun tabButton(label: String, tab: String) = TextView(context).apply {
            text = label; textSize = 14f; gravity = android.view.Gravity.CENTER
            setPadding(6.dpToPx(resources), 8.dpToPx(resources), 6.dpToPx(resources), 8.dpToPx(resources))
            setOnClickListener { panelTab = tab; refreshTabs(); rebuild(queryText); refreshSearchBox() }
        }
        val defaultTabBtn = tabButton("☺", "default")
        val emojiTabBtn = tabButton("Emoji", helium314.keyboard.latin.Sticker.TYPE_EMOJI)
        val stickerTabBtn = tabButton("Stickers", helium314.keyboard.latin.Sticker.TYPE_STICKER)
        val gifTabBtn = tabButton("GIF", "gif")
        val favTabBtn = tabButton("★", "fav")
        val tabBtns = listOf(defaultTabBtn to "default",
            emojiTabBtn to helium314.keyboard.latin.Sticker.TYPE_EMOJI,
            stickerTabBtn to helium314.keyboard.latin.Sticker.TYPE_STICKER,
            gifTabBtn to "gif", favTabBtn to "fav")
        refreshTabs = {
            tabBtns.forEach { (btn, tab) ->
                btn.setTextColor(if (panelTab == tab) Color.WHITE else 0xFF9A9189.toInt())
            }
        }
        tabBtns.forEach { (btn, _) ->
            tabRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        refreshTabs()
        gifChips()
        rebuild("")
        // ---- internal search mode (v0.3.1) ----
        val popupWidth = (width - 16.dpToPx(resources)).coerceAtLeast(240.dpToPx(resources))
        var panelPopup: PopupWindow? = null
        fun positionPopup() {
            val popup = panelPopup ?: return
            if (!popup.isShowing) return
            root.measure(
                View.MeasureSpec.makeMeasureSpec(popupWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            val h = root.measuredHeight
            if (searchMode) {
                // float above the strip so the whole letter keyboard shows
                popup.update(this, 8.dpToPx(resources), -(h + height + 2.dpToPx(resources)), popupWidth, h)
            } else {
                popup.update(this, 8.dpToPx(resources), 2.dpToPx(resources), popupWidth, h)
            }
        }
        fun setGridHeight(dp: Int) {
            gridScroll.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp.dpToPx(resources))
            root.requestLayout()
            root.post { positionPopup() }
        }
        fun submitGifSearch() {
            val q = queryText.trim()
            if (q.isEmpty()) return
            status.text = "Searching \"$q\"\u2026"
            Thread {
                val (items, notes) = helium314.keyboard.latin.GifStore.search(context, q)
                post {
                    status.text = notes.joinToString(" ").ifEmpty {
                        "${items.size} results \u00b7 tap send, long-press \u2605" }
                    gifGrid(items, "No GIFs for \"$q\".")
                    root.post { positionPopup() }
                }
            }.start()
        }
        fun onQueryChanged() {
            refreshSearchBox()
            if (panelTab != "gif") rebuild(queryText) else if (queryText.isBlank()) rebuild("")
            refreshSearchBox()
            root.post { positionPopup() }
        }
        fun exitSearchMode() {
            if (!searchMode) return
            searchMode = false
            helium314.keyboard.latin.PanelSearch.clear()
            panelPopup?.isOutsideTouchable = true
            refreshSearchBox()
            setGridHeight(220)
        }
        fun enterSearchMode() {
            if (searchMode) return
            searchMode = true
            panelPopup?.isOutsideTouchable = false // key taps must not dismiss panel
            // make sure the letter keyboard is what shows
            listener.onCodeInput(KeyCode.ALPHA, Constants.SUGGESTION_STRIP_COORDINATE,
                Constants.SUGGESTION_STRIP_COORDINATE, false)
            helium314.keyboard.latin.PanelSearch.handler = { codePoint, keyCode, text ->
                when {
                    keyCode == KeyCode.DELETE -> {
                        if (queryText.isNotEmpty()) {
                            queryText = queryText.dropLast(1); onQueryChanged()
                        }
                        true
                    }
                    keyCode == KeyCode.DELETE_WORD -> {
                        queryText = queryText.trimEnd().substringBeforeLast(' ', "")
                        onQueryChanged(); true
                    }
                    keyCode == KeyCode.ESCAPE || keyCode == KeyCode.BACK -> {
                        exitSearchMode(); true
                    }
                    codePoint == '\n'.code || codePoint == '\r'.code -> {
                        if (panelTab == "gif") submitGifSearch() else exitSearchMode()
                        true
                    }
                    text != null -> { queryText += text; onQueryChanged(); true }
                    codePoint >= 32 -> {
                        queryText += String(Character.toChars(codePoint))
                        onQueryChanged(); true
                    }
                    else -> false // shift / symbol / alpha layout keys: normal path
                }
            }
            refreshSearchBox()
            status.text = "Type to search \u00b7 \u2190 back to panel" +
                if (panelTab == "gif") " \u00b7 enter searches GIFs" else ""
            setGridHeight(150)
        }
        search.setOnClickListener { enterSearchMode() }
        backBtn.setOnClickListener { exitSearchMode() }
        clearBtn.setOnClickListener { queryText = ""; onQueryChanged() }
        search.setOnLongClickListener { queryText = ""; onQueryChanged(); true }
        val popup = PopupWindow(root, popupWidth,
            LinearLayout.LayoutParams.WRAP_CONTENT, false).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = 8.dpToPx(resources).toFloat()
            setOnDismissListener {
                helium314.keyboard.latin.PanelSearch.clear()
                if (stickerPopup === this) stickerPopup = null
            }
        }
        panelPopup = popup
        stickerPopup = popup
        refreshSearchBox()
        popup.showAsDropDown(this, 8.dpToPx(resources), 2.dpToPx(resources))
    }


    fun setSuggestions(suggestions: SuggestedWords, isRtlLanguage: Boolean) {
        clear()
        setRtl(isRtlLanguage)
        suggestedWords = suggestions
        startIndexOfMoreSuggestions = layoutHelper.layoutAndReturnStartIndexOfMoreSuggestions(
            context, suggestedWords, suggestionsStrip, this
        )
        isExternalSuggestionVisible = false
        updateKeys()
    }

    fun setExternalSuggestionView(view: View?, addCloseButton: Boolean) {
        clear()
        isExternalSuggestionVisible = true

        if (addCloseButton) {
            val wrapper = LinearLayout(context)
            suggestionsStrip.doOnNextLayout {
                wrapper.layoutParams = LinearLayout.LayoutParams(suggestionsStrip.width - 30.dpToPx(resources), LayoutParams.MATCH_PARENT)
            }
            wrapper.addView(view)
            suggestionsStrip.addView(wrapper)

            val closeButton = createToolbarKey(context, ToolbarKey.CLOSE_HISTORY)
            closeButton.layoutParams = toolbarKeyLayoutParams
            setupKey(closeButton, Settings.getValues().mColors)
            closeButton.setOnClickListener {
                listener.removeExternalSuggestions()
            }
            suggestionsStrip.addView(closeButton)
        } else {
            suggestionsStrip.addView(view)
        }

        if (Settings.getValues().mAutoHideToolbar) setToolbarVisibility(false)
    }

    fun setMoreSuggestionsHeight(remainingHeight: Int) {
        layoutHelper.setMoreSuggestionsHeight(remainingHeight)
    }

    fun dismissMoreSuggestionsPanel() {
        moreSuggestionsView.dismissPopupKeysPanel()
    }

    // overrides: necessarily public, but not used from outside

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        setToolbarButtonsActivatedStateOnPrefChange(pinnedKeys, key)
        setToolbarButtonsActivatedStateOnPrefChange(toolbar, key)
        if (key == Settings.PREF_ALWAYS_INCOGNITO_MODE)
            GlobalScope.launch { delay(10); withContext(Dispatchers.Main) { updateKeys() } }
    }

    override fun onVisibilityChanged(view: View, visibility: Int) {
        super.onVisibilityChanged(view, visibility)
        // workaround for a bug with inline suggestions views that just keep showing up otherwise, https://github.com/HeliBorg/HeliBoard/pull/386
        if (view === this && !toolbarInlineVisible)
            suggestionsStrip.visibility = visibility
    }

    override fun onDetachedFromWindow() {
        stickerPopup?.dismiss()
        super.onDetachedFromWindow()
        dismissMoreSuggestionsPanel()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // Called by the framework when the size is known. Show the important notice if applicable.
        // This may be overridden by showing suggestions later, if applicable.
    }

    override fun dispatchPopulateAccessibilityEvent(event: AccessibilityEvent): Boolean {
        // Don't populate accessibility event with suggested words and voice key.
        return true
    }

    override fun onInterceptTouchEvent(motionEvent: MotionEvent): Boolean {
        // Detecting sliding up finger to show MoreSuggestionsView.
        return moreSuggestionsView.shouldInterceptTouchEvent(motionEvent)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(motionEvent: MotionEvent): Boolean {
        moreSuggestionsView.touchEvent(motionEvent)
        return true
    }

    override fun onClick(view: View) {
        val tag = view.tag
        if (tag is ToolbarKey) {
            onClickToolbarKey(view) { listener.onCodeInput(it, Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE, false) }
            return
        }
        AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, this, HapticEvent.KEY_PRESS)
        if (view === toolbarExpandKey) {
            setToolbarVisibility(!toolbarInlineVisible)
        }

        // tag for word views is set in SuggestionStripLayoutHelper (setupWordViewsTextAndColor, layoutPunctuationSuggestions)
        if (tag is Int) {
            if (tag >= suggestedWords.size) {
                return
            }
            val wordInfo = suggestedWords.getInfo(tag)
            listener.pickSuggestionManually(wordInfo)
        }
    }

    override fun onLongClick(view: View): Boolean {
        if (view.tag is ToolbarKey) {
            onLongClickToolbarKey(view)
            return true
        }
        AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(this, HapticEvent.KEY_LONG_PRESS)
        return if (view is TextView && wordViews.contains(view)) {
            onLongClickSuggestion(view)
        } else {
            showMoreSuggestions()
        }
    }

    // actually private stuff

    private fun onLongClickToolbarKey(view: View) {
        val tag = view.tag as? ToolbarKey ?: return
        if (!Settings.getValues().mQuickPinToolbarKeys || view.parent === pinnedKeys) {
            onLongClickToolbarKey(view) { code, isRepeat -> listener.onCodeInput(code, Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE, isRepeat) }
        } else if (view.parent === toolbar) {
            AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(this, HapticEvent.KEY_LONG_PRESS)
            val pinnedKeyView = pinnedKeys.findViewWithTag<View>(tag)
            if (pinnedKeyView == null) {
                addKeyToPinnedKeys(tag)
                toolbar.findViewWithTag<View>(tag).background = enabledToolKeyBackground
                addPinnedKey(context.prefs(), tag)
            } else {
                removePinnedKey(context.prefs(), tag)
                toolbar.findViewWithTag<View>(tag).background = defaultToolbarBackground.constantState?.newDrawable(resources)
                pinnedKeys.removeView(pinnedKeyView)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility") // no need for View#performClick, we only return false mostly anyway
    private fun onLongClickSuggestion(wordView: TextView): Boolean {
        var showIcon = true
        if (wordView.tag is Int) {
            val index = wordView.tag as Int
            val type = suggestedWords.getInfo(index).sourceDict
            if (type == Dictionary.DICTIONARY_USER_TYPED || type == Dictionary.DICTIONARY_HARDCODED)
                showIcon = false
        }
        if (showIcon) {
            val icon = KeyboardIconsSet.instance.getNewDrawable(KeyboardIconsSet.NAME_BIN, context)!!
            Settings.getValues().mColors.setColor(icon, ColorType.REMOVE_SUGGESTION_ICON)
            val w = icon.intrinsicWidth
            val h = icon.intrinsicHeight
            wordView.setCompoundDrawablesWithIntrinsicBounds(icon, null, null, null)
            wordView.ellipsize = TextUtils.TruncateAt.END
            val downOk = AtomicBoolean(false)
            wordView.setOnTouchListener { _, motionEvent ->
                if (motionEvent.action == MotionEvent.ACTION_UP && downOk.get()) {
                    val x = motionEvent.x
                    val y = motionEvent.y
                    if (0 < x && x < w && 0 < y && y < h) {
                        removeSuggestion(wordView)
                        wordView.cancelLongPress()
                        wordView.isPressed = false
                        return@setOnTouchListener true
                    }
                } else if (motionEvent.action == MotionEvent.ACTION_DOWN) {
                    val x = motionEvent.x
                    val y = motionEvent.y
                    if (0 < x && x < w && 0 < y && y < h) {
                        downOk.set(true)
                    }
                }
                false
            }
        }
        if (DebugFlags.DEBUG_ENABLED && (isShowingMoreSuggestionPanel || !showMoreSuggestions())) {
            showSourceDict(wordView)
            return true
        }
        return showMoreSuggestions()
    }

    private fun showMoreSuggestions(): Boolean {
        if (suggestedWords.size <= startIndexOfMoreSuggestions) {
            return false
        }
        if (!moreSuggestionsView.show(
                suggestedWords, startIndexOfMoreSuggestions, moreSuggestionsContainer, layoutHelper, this
        ))
            return false
        for (i in 0..<startIndexOfMoreSuggestions) {
            wordViews[i].isPressed = false
        }
        return true
    }

    private fun showSourceDict(wordView: TextView) {
        val word = wordView.text.toString()
        val index = wordView.tag as? Int ?: return
        val suggestedWords = suggestedWords
        if (index >= suggestedWords.size) return
        val info = suggestedWords.getInfo(index)
        if (info.word != word) return

        if (isShowingMoreSuggestionPanel) {
            moreSuggestionsView.dismissPopupKeysPanel()
        }
        var text = info.sourceDict.mDictType + ":" + info.sourceDict.mLocale
        if (index == 1 && suggestedWords.typedWordInfo != null && suggestedWords.typedWordInfo.sourceDict.mDictType != Dictionary.TYPE_USER_TYPED) {
            val dict = suggestedWords.typedWordInfo.sourceDict
            text += "\n${suggestedWords.typedWordInfo.word}: ${dict.mDictType}:${dict.mLocale}"
        }
        KeyboardSwitcher.getInstance().showToast(text, true)
    }

    private fun removeSuggestion(wordView: TextView) {
        val word = wordView.text.toString()
        listener.removeSuggestion(word)
        moreSuggestionsView.dismissPopupKeysPanel()
        // show suggestions, but without the removed word
        val newSuggestedWords = SuggestedWords(
            suggestedWords.filter { it.word != word },
            suggestedWords.rawSuggestions?.filter { it.word != word },
            suggestedWords.typedWordInfo, suggestedWords.typedWordValid, suggestedWords.willAutoCorrect,
            suggestedWords.isObsoleteSuggestions, suggestedWords.inputStyle, suggestedWords.sequenceNumber
        )
        setSuggestions(newSuggestedWords, direction != 1)
        suggestionsStrip.isVisible = !toolbarInlineVisible

        // Show the toolbar if no suggestions are left and the "Auto show toolbar" setting is enabled
        // Gryboard: tools only on chevron press, never auto-popup
    }

    private fun clear() {
        suggestionsStrip.removeAllViews()
        if (DEBUG_SUGGESTIONS) removeAllDebugInfoViews()
        suggestionsStrip.isVisible = !toolbarInlineVisible
        dismissMoreSuggestionsPanel()
        for (word in wordViews) {
            word.setOnTouchListener(null)
        }
    }

    private fun removeAllDebugInfoViews() {
        for (debugInfoView in debugInfoViews) {
            val parent = debugInfoView.parent
            if (parent is ViewGroup) {
                parent.removeView(debugInfoView)
            }
        }
    }

    fun updateVoiceKey() {
        val show = Settings.getValues().mShowsVoiceInputKey
        toolbar.findViewWithTag<View>(ToolbarKey.VOICE)?.isVisible = show
        pinnedKeys.findViewWithTag<View>(ToolbarKey.VOICE)?.isVisible = show
    }

    private fun updateKeys() {
        updateVoiceKey()
        val settingsValues = Settings.getValues()

        val toolbarIsExpandable = settingsValues.mToolbarMode == ToolbarMode.EXPANDABLE
        if (settingsValues.mIncognitoModeEnabled) {
            toolbarExpandKey.setImageDrawable(incognitoIcon)
            toolbarExpandKey.isVisible = true
        } else {
            toolbarExpandKey.setImageDrawable(toolbarArrowIcon)
            toolbarExpandKey.isVisible = toolbarIsExpandable
        }

        toolbarExpandKey.setOnClickListener(if (!toolbarIsExpandable) null else this)
        pinnedKeys.visibility = VISIBLE // Gryboard v0.2.2 toolbar row
        isExternalSuggestionVisible = false
    }

    private fun addKeyToPinnedKeys(pinnedKey: ToolbarKey) {
        val original = toolbar.findViewWithTag<ImageButton>(pinnedKey) ?: return
        // copy the original key to a new ImageButton
        val copy = ImageButton(context, null, R.attr.suggestionWordStyle)
        copy.tag = pinnedKey
        copy.scaleType = original.scaleType
        copy.scaleX = original.scaleX
        copy.scaleY = original.scaleY
        copy.contentDescription = original.contentDescription
        copy.setImageDrawable(original.drawable)
        copy.layoutParams = original.layoutParams
        copy.isActivated = original.isActivated
        setupKey(copy, Settings.getValues().mColors)
        pinnedKeys.addView(copy)
    }

    private fun setupKey(view: ImageButton, colors: Colors) {
        view.setOnClickListener(this)
        view.setOnLongClickListener(this)
        (view.layoutParams as LinearLayout.LayoutParams).weight = 1f
        colors.setColor(view, ColorType.TOOL_BAR_KEY)
        colors.setBackground(view, ColorType.STRIP_BACKGROUND)
    }

    companion object {
        @JvmField
        var DEBUG_SUGGESTIONS = false
        private const val DEBUG_INFO_TEXT_SIZE_IN_DIP = 6.5f
        private val TAG = SuggestionStripView::class.java.simpleName
    }
}
