package com.endiq.turtlelauncher.ui.dialog

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.DialogVirtualKeyboardBinding
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A keyboard the launcher draws itself, for phones that run out of memory before the
 * system IME can start: the tile on the home screen opens this card immediately, and the
 * card is dragged anywhere by its top strip.
 *
 * The card floats in a transparent full-screen window instead of a WRAP_CONTENT dialog,
 * because dragging then only moves the card's own translation - no WindowManager relayout
 * on every touch move, and the keys outside the card never take a touch.
 *
 * Typed text lands in the field at the top of the card (the system IME is explicitly kept
 * away from it). The overflow menu and the clipboard panel move that text out again:
 * copy-all, paste, select-all, clear. Shortcut: it does not type into another app's field,
 * upgrade it into an InputMethodService if that is ever needed.
 */
class VirtualKeyboardDialog(context: Context) : Dialog(context, R.style.FullScreenDialog) {

    private val binding = DialogVirtualKeyboardBinding.inflate(layoutInflater)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val repeatHandler = Handler(Looper.getMainLooper())
    private var repeatAction: (() -> Unit)? = null
    private var symbolsPage = false
    private var shift = false
    private var capsLock = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setGravity(Gravity.TOP or Gravity.START)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        }
        setContentView(binding.root)

        binding.vkInput.showSoftInputOnFocus = false
        binding.vkHide.setOnClickListener { dismiss() }
        binding.vkTabEmoji.setOnClickListener { togglePanel(binding.vkEmojiPanel) }
        binding.vkTabClipboard.setOnClickListener { togglePanel(binding.vkClipPanel) }
        binding.vkTabMore.setOnClickListener { showMoreMenu() }
        binding.vkTabSettings.setOnClickListener { showSettings() }

        buildEmojiPanel()
        buildClipboardActions()
        buildKeys()
        setupDrag()

        binding.vkCard.post {
            sizeCard()
            placeCard()
        }
    }

    /** A phone-width card, capped so it never looks stretched on a tablet. */
    private fun sizeCard() {
        val metrics = context.resources.displayMetrics
        val width = min(
            (metrics.widthPixels * 0.94f).roundToInt(),
            (360 * metrics.density).roundToInt()
        )
        binding.vkCard.layoutParams = binding.vkCard.layoutParams.apply { this.width = width }
        binding.vkCard.requestLayout()
    }

    private fun freeSpace(): Pair<Float, Float> {
        val maxX = (binding.vkScreen.width - binding.vkCard.width).coerceAtLeast(0).toFloat()
        val maxY = (binding.vkScreen.height - binding.vkCard.height).coerceAtLeast(0).toFloat()
        return maxX to maxY
    }

    /** Restores the place the card was left at, stored as a fraction so rotation keeps it. */
    private fun placeCard() {
        val (maxX, maxY) = freeSpace()
        binding.vkCard.translationX = prefs.getFloat(KEY_X, 0.03f) * maxX
        binding.vkCard.translationY = prefs.getFloat(KEY_Y, 0.55f) * maxY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDrag() {
        val card = binding.vkCard
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0f
        var startY = 0f
        var dragging = false

        binding.vkDragHandle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = card.translationX
                    startY = card.translationY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                    if (dragging) {
                        val (maxX, maxY) = freeSpace()
                        card.translationX = (startX + dx).coerceIn(0f, maxX)
                        card.translationY = (startY + dy).coerceIn(0f, maxY)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        val (maxX, maxY) = freeSpace()
                        prefs.edit()
                            .putFloat(KEY_X, if (maxX > 0f) card.translationX / maxX else 0f)
                            .putFloat(KEY_Y, if (maxY > 0f) card.translationY / maxY else 0f)
                            .apply()
                    }
                    dragging
                }
                else -> false
            }
        }
    }

    // ---------------------------------------------------------------- keys

    private class Key(val label: String, val weight: Float, val action: String)

    private fun buildKeys() {
        binding.vkKeyRows.removeAllViews()
        rows().forEach { binding.vkKeyRows.addView(buildRow(it)) }
    }

    private fun letter(c: String): String = if (shift || capsLock) c.uppercase() else c

    private fun rows(): List<List<Key>> {
        val shiftKey = Key(if (capsLock) "⇪" else "⇧", 1.4f, "SHIFT")
        val deleteKey = Key("⌫", 1.4f, "DEL")
        val enterKey = Key("⏎", 1.4f, "ENTER")
        val pageKey = Key(if (symbolsPage) "abc" else "?123", 1.4f, "PAGE")
        if (!symbolsPage) {
            fun keys(source: String) = source.map { c ->
                val text = letter(c.toString())
                Key(text, 1f, "TEXT:$text")
            }
            return listOf(
                "1234567890".map { Key("$it", 1f, "TEXT:$it") },
                keys("qwertyuiop"),
                keys("asdfghjkl"),
                listOf(shiftKey) + keys("zxcvbnm") + listOf(deleteKey),
                listOf(pageKey, Key(",", 1f, "TEXT:,"), Key(" ", 4f, "TEXT: "), Key(".", 1f, "TEXT:."), enterKey)
            )
        }
        fun keys(source: String) = source.map { Key("$it", 1f, "TEXT:$it") }
        return listOf(
            keys("!@#$%^&*()"),
            keys("-=_+[]{}"),
            keys("|;:'\"<>,/\\~`"),
            listOf(Key(" ", 4f, "TEXT: "), deleteKey),
            listOf(pageKey, Key(",", 1f, "TEXT:,"), Key(".", 1f, "TEXT:."), enterKey)
        )
    }

    private fun buildRow(keys: List<Key>): LinearLayout {
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(if (prefs.getBoolean(KEY_BIG, false)) 50 else 42)
        )
        keys.forEachIndexed { index, key ->
            val view = TextView(context)
            view.text = key.label
            view.gravity = Gravity.CENTER
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            view.setTextColor(ContextCompat.getColor(context, R.color.turtle_primary_text))
            view.background = ContextCompat.getDrawable(context, R.drawable.background_grid_card)
            view.isClickable = true
            view.isFocusable = true
            view.contentDescription = key.label
            val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, key.weight)
            params.marginStart = if (index == 0) 0 else dp(3)
            row.addView(view, params)
            bindKey(view, key.action)
        }
        return row
    }

    private fun bindKey(view: TextView, action: String) {
        view.setOnClickListener {
            fire(action)
            feedback(view)
        }
        if (action != "DEL") return
        // Hold to keep deleting, like the phone's own keyboard.
        view.setOnLongClickListener { startRepeat { backspace() }; true }
        view.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                stopRepeat()
            }
            false
        }
    }

    private fun fire(action: String) {
        when {
            action.startsWith("TEXT:") -> {
                insert(action.removePrefix("TEXT:"))
                if (shift && !capsLock) {
                    shift = false
                    buildKeys()
                }
            }
            action == "SHIFT" -> {
                if (capsLock) {
                    capsLock = false
                    shift = false
                } else if (shift) {
                    capsLock = true
                } else {
                    shift = true
                }
                buildKeys()
            }
            action == "DEL" -> backspace()
            action == "ENTER" -> insert("\n")
            action == "PAGE" -> {
                symbolsPage = !symbolsPage
                shift = false
                buildKeys()
            }
        }
    }

    private fun feedback(view: View) {
        if (prefs.getBoolean(KEY_VIBRATE, true)) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        if (prefs.getBoolean(KEY_SOUND, true)) {
            view.playSoundEffect(SoundEffectConstants.CLICK)
        }
    }

    private fun startRepeat(action: () -> Unit) {
        stopRepeat()
        repeatAction = action
        repeatHandler.postDelayed(object : Runnable {
            override fun run() {
                val current = repeatAction ?: return
                current()
                repeatHandler.postDelayed(this, 60L)
            }
        }, 260L)
    }

    private fun stopRepeat() {
        repeatAction = null
        repeatHandler.removeCallbacksAndMessages(null)
    }

    // ---------------------------------------------------------------- text

    private fun insert(text: String) {
        val field = binding.vkInput
        val start = min(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
        val end = max(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
        field.text.replace(start, end, text)
        field.setSelection((start + text.length).coerceAtMost(field.text.length))
    }

    private fun backspace() {
        val field = binding.vkInput
        val start = field.selectionStart
        val end = field.selectionEnd
        if (start < 0) return
        if (start != end) {
            field.text.delete(min(start, end), max(start, end))
            return
        }
        if (start == 0) return
        field.text.delete(start - 1, start)
    }

    private fun copyAll() {
        val text = binding.vkInput.text.toString()
        if (text.isEmpty()) return
        clipboard().setPrimaryClip(ClipData.newPlainText("keyboard", text))
        Toast.makeText(context, R.string.virtual_keyboard_copied, Toast.LENGTH_SHORT).show()
    }

    private fun clipboard(): ClipboardManager =
        context.getSystemService(ClipboardManager::class.java)

    private fun clipboardText(): String =
        clipboard().primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()

    // ---------------------------------------------------------------- panels

    private fun togglePanel(target: View) {
        val open = target.visibility != View.VISIBLE
        binding.vkEmojiPanel.visibility = View.GONE
        binding.vkClipPanel.visibility = View.GONE
        binding.vkKeyRows.visibility = if (open) View.GONE else View.VISIBLE
        if (open) {
            target.visibility = View.VISIBLE
            if (target === binding.vkClipPanel) {
                val text = clipboardText()
                binding.vkClipText.text =
                    text.ifEmpty { context.getString(R.string.virtual_keyboard_clipboard_empty) }
            }
        }
    }

    private val emoji = listOf(
        "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🙂", "🙃", "😉",
        "😊", "😇", "🥰", "😍", "🤩", "😘", "😋", "😛", "😜", "🤪",
        "🤗", "🤔", "😐", "😶", "😏", "😒", "🙄", "😬", "😌", "😔",
        "😪", "😴", "😷", "🤒", "🥳", "😎", "🤓", "🧐", "😕", "😮",
        "😲", "😳", "🥺", "😨", "😰", "😥", "😢", "😭", "😱", "😖",
        "😞", "😤", "😡", "😈", "👻", "💀", "👍", "👎", "👌", "✌️",
        "🤞", "🤘", "👏", "🙏", "💪", "❤️", "💚", "💙", "💜", "💯",
        "🔥", "⭐", "🎉", "🎁", "🍀", "☀️", "🌙", "☁️", "❄️", "🐢"
    )

    private fun buildEmojiPanel() {
        val panel = binding.vkEmojiPanel
        panel.removeAllViews()
        emoji.chunked(10).forEach { chunk ->
            val row = LinearLayout(context)
            row.orientation = LinearLayout.HORIZONTAL
            row.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(40)
            )
            chunk.forEachIndexed { index, glyph ->
                val view = TextView(context)
                view.text = glyph
                view.gravity = Gravity.CENTER
                view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                view.background = ContextCompat.getDrawable(context, R.drawable.background_island_action)
                val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                params.marginStart = if (index == 0) 0 else dp(2)
                row.addView(view, params)
                view.setOnClickListener {
                    insert(glyph)
                    feedback(it)
                }
            }
            panel.addView(row)
        }
    }

    private fun buildClipboardActions() {
        val row = binding.vkClipActions
        row.removeAllViews()
        listOf(
            R.string.virtual_keyboard_paste,
            R.string.virtual_keyboard_copy_all,
            R.string.virtual_keyboard_clear
        ).forEachIndexed { index, label ->
            val view = TextView(context)
            view.setText(label)
            view.gravity = Gravity.CENTER
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            view.setTextColor(ContextCompat.getColor(context, R.color.turtle_primary_text))
            view.background = ContextCompat.getDrawable(context, R.drawable.background_grid_card)
            val params = LinearLayout.LayoutParams(0, dp(40), 1f)
            params.marginStart = if (index == 0) 0 else dp(3)
            row.addView(view, params)
            view.setOnClickListener {
                when (label) {
                    R.string.virtual_keyboard_paste -> insert(clipboardText())
                    R.string.virtual_keyboard_copy_all -> copyAll()
                    else -> clipboard().setPrimaryClip(ClipData.newPlainText("", ""))
                }
                feedback(it)
            }
        }
    }

    private fun showMoreMenu() {
        val items = arrayOf(
            context.getString(R.string.virtual_keyboard_copy_all),
            context.getString(R.string.virtual_keyboard_paste),
            context.getString(R.string.virtual_keyboard_select_all),
            context.getString(R.string.virtual_keyboard_clear)
        )
        AlertDialog.Builder(context)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> copyAll()
                    1 -> insert(clipboardText())
                    2 -> binding.vkInput.selectAll()
                    else -> binding.vkInput.setText("")
                }
            }
            .show()
    }

    private fun showSettings() {
        val items = arrayOf(
            context.getString(R.string.virtual_keyboard_vibrate),
            context.getString(R.string.virtual_keyboard_sound),
            context.getString(R.string.virtual_keyboard_big_keys)
        )
        val checked = booleanArrayOf(
            prefs.getBoolean(KEY_VIBRATE, true),
            prefs.getBoolean(KEY_SOUND, true),
            prefs.getBoolean(KEY_BIG, false)
        )
        AlertDialog.Builder(context)
            .setTitle(R.string.virtual_keyboard_settings)
            .setMultiChoiceItems(items, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(R.string.generic_confirm) { _, _ ->
                prefs.edit()
                    .putBoolean(KEY_VIBRATE, checked[0])
                    .putBoolean(KEY_SOUND, checked[1])
                    .putBoolean(KEY_BIG, checked[2])
                    .apply()
                buildKeys()
            }
            .setNegativeButton(R.string.generic_close, null)
            .show()
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()

    override fun dismiss() {
        stopRepeat()
        super.dismiss()
    }

    companion object {
        private const val PREFS = "virtual_keyboard"
        private const val KEY_X = "card_x"
        private const val KEY_Y = "card_y"
        private const val KEY_VIBRATE = "vibrate"
        private const val KEY_SOUND = "sound"
        private const val KEY_BIG = "big_keys"
    }
}
