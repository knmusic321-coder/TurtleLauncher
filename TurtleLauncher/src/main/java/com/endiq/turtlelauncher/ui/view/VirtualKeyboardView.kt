package com.endiq.turtlelauncher.ui.view

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.ViewVirtualKeyboardBinding
import net.endiq.launcher.customcontrols.keyboard.CharacterSenderStrategy
import net.endiq.launcher.customcontrols.keyboard.LwjglCharSender
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The keyboard the launcher draws itself, sitting on top of the game screen. Its keys go
 * straight into the game through [CharacterSenderStrategy], so text lands in Minecraft's
 * chat box exactly like the system keyboard would (that IME is the thing that never comes
 * up on a low-memory phone).
 *
 * The card floats over the whole screen: its top strip drags it anywhere, and the edit
 * button shows the resize keys and Save, which stores the position and width.
 */
class VirtualKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    private val binding =
        ViewVirtualKeyboardBinding.inflate(LayoutInflater.from(context), this, true)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val sender: CharacterSenderStrategy = LwjglCharSender()
    private val repeatHandler = Handler(Looper.getMainLooper())
    private var repeatAction: (() -> Unit)? = null
    // 0 = letters, 1 and 2 = the two symbol pages, like the phone keyboard's "1/2"/"2/2".
    private var pageIndex = 0
    private var rowHeight = BASE_ROW_H
    private var wStep = 0
    private var hStep = 0
    private var savedWStep = 0
    private var savedHStep = 0
    private var shift = false
    // Vietnamese typing: the raw letters of the word being typed, and the text already sent.
    private val telexRaw = StringBuilder()
    private var telexShown = ""
    private var telex = false
    private var capsLock = false
    private var editing = false
    private var committed = false
    private var savedX = 0f
    private var savedY = 0f
    private var savedWidth = 0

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

    init {
        visibility = View.GONE
        binding.vkHide.setOnClickListener { hide() }
        binding.vkEdit.setOnClickListener { setEditing(!editing) }
        binding.vkSmaller.setOnClickListener { stepWidth(-1) }
        binding.vkBigger.setOnClickListener { stepWidth(1) }
        binding.vkHeightDown.setOnClickListener { stepHeight(-1) }
        binding.vkHeightUp.setOnClickListener { stepHeight(1) }
        binding.vkSave.setOnClickListener { saveGeometry() }
        wStep = prefs.getInt(KEY_W_STEP, 0).coerceIn(-STEP_LIMIT, STEP_LIMIT)
        hStep = prefs.getInt(KEY_H_STEP, 0).coerceIn(-STEP_LIMIT, STEP_LIMIT)
        // Set before the keys are built, because every key reads its height from here.
        rowHeight = heightFor(hStep)
        binding.vkTabEmoji.setOnClickListener { togglePanel(binding.vkEmojiPanel) }
        binding.vkTabClipboard.setOnClickListener { togglePanel(binding.vkClipPanel) }
        binding.vkTabSettings.setOnClickListener { showSettings() }
        binding.vkTelex.setOnClickListener { toggleTelex() }
        binding.vkSlash.setOnClickListener { send("/"); feedback(binding.vkSlash) }
        telex = prefs.getBoolean(KEY_TELEX, false)
        refreshTelexButton()
        buildEmojiPanel()
        buildClipboardActions()
        buildKeys()
        refreshSizeLabel()
        setupDrag()
    }

    // ---------------------------------------------------------------- window

    fun toggle() {
        if (visibility == View.VISIBLE) hide() else show()
    }

    fun show() {
        visibility = View.VISIBLE
        post {
            applyWidth()
            placeCard()
        }
    }

    fun hide() {
        stopRepeat()
        if (editing) cancelEdit()
        visibility = View.GONE
    }

    private fun screenWidth(): Int =
        if (width > 0) width else resources.displayMetrics.widthPixels

    private fun screenHeight(): Int =
        if (height > 0) height else resources.displayMetrics.heightPixels

    private fun setCardWidth(value: Int) {
        binding.vkCard.layoutParams = binding.vkCard.layoutParams.apply { width = value }
    }

    private fun widthLimit(): Pair<Int, Int> {
        val maxWidth = max(screenWidth(), 1)
        return min(dp(180), maxWidth) to maxWidth
    }

    /** The default width, before the user steps it up or down. */
    private fun baseWidth(): Int {
        val (low, high) = widthLimit()
        val metrics = resources.displayMetrics
        return (min(0.94f, 360 * metrics.density / max(high, 1)) * high).roundToInt().coerceIn(low, high)
    }

    /** A phone-width card by default, then the user's own steps, capped at the screen. */
    private fun applyWidth() {
        val (low, high) = widthLimit()
        setCardWidth((baseWidth() * (1f + wStep * WIDTH_STEP)).roundToInt().coerceIn(low, high))
    }

    private fun freeSpace(): Pair<Float, Float> {
        val maxX = (screenWidth() - binding.vkCard.width).coerceAtLeast(0).toFloat()
        val maxY = (screenHeight() - binding.vkCard.height).coerceAtLeast(0).toFloat()
        return maxX to maxY
    }

    /** Restores the place the card was left at, stored as a fraction so rotation keeps it. */
    private fun placeCard() {
        val (maxX, maxY) = freeSpace()
        binding.vkCard.translationX = prefs.getFloat(KEY_X, 0.03f) * maxX
        binding.vkCard.translationY = prefs.getFloat(KEY_Y, 0.55f) * maxY
    }

    private fun saveGeometry() {
        val (maxX, maxY) = freeSpace()
        prefs.edit()
            .putFloat(KEY_X, if (maxX > 0f) binding.vkCard.translationX / maxX else 0f)
            .putFloat(KEY_Y, if (maxY > 0f) binding.vkCard.translationY / maxY else 0f)
            .putInt(KEY_W_STEP, wStep)
            .putInt(KEY_H_STEP, hStep)
            .apply()
        committed = true
        setEditing(false)
        Toast.makeText(context, R.string.virtual_keyboard_saved, Toast.LENGTH_SHORT).show()
    }

    private fun setEditing(on: Boolean) {
        if (on == editing) return
        if (on) {
            savedX = binding.vkCard.translationX
            savedY = binding.vkCard.translationY
            savedWidth = binding.vkCard.width
            savedWStep = wStep
            savedHStep = hStep
            committed = false
        } else if (!committed) {
            binding.vkCard.translationX = savedX
            binding.vkCard.translationY = savedY
            if (savedWidth > 0) setCardWidth(savedWidth)
            if (savedWStep != wStep || savedHStep != hStep) {
                wStep = savedWStep
                hStep = savedHStep
                rowHeight = heightFor(hStep)
                buildKeys()
                refreshSizeLabel()
            }
        }
        editing = on
        binding.vkEditBar.visibility = if (on) View.VISIBLE else View.GONE
        binding.vkEdit.isSelected = on
    }

    private fun cancelEdit() {
        setEditing(false)
    }

    /**
     * Width and height each walk five steps either way from 0, the size the card opens
     * with. One step is a small nudge, so the fifth is still a keyboard and not a wall.
     */
    private fun stepWidth(delta: Int) {
        val next = (wStep + delta).coerceIn(-STEP_LIMIT, STEP_LIMIT)
        if (next == wStep) return
        wStep = next
        applyWidth()
        keepInside()
        refreshSizeLabel()
        feedback(binding.vkBigger)
    }

    private fun stepHeight(delta: Int) {
        val next = (hStep + delta).coerceIn(-STEP_LIMIT, STEP_LIMIT)
        if (next == hStep) return
        hStep = next
        rowHeight = heightFor(hStep)
        buildKeys()
        refreshSizeLabel()
        feedback(binding.vkHeightUp)
    }

    private fun heightFor(step: Int): Int =
        (BASE_ROW_H + step * HEIGHT_STEP_DP).coerceAtLeast(MIN_ROW_H)

    private fun keepInside() {
        val (maxX, maxY) = freeSpace()
        binding.vkCard.translationX = binding.vkCard.translationX.coerceIn(0f, maxX)
        binding.vkCard.translationY = binding.vkCard.translationY.coerceIn(0f, maxY)
    }

    /** "2 · -1" on the edit bar, so a press that changed nothing still answers. */
    private fun refreshSizeLabel() {
        binding.vkSizeLabel.text =
            context.getString(R.string.virtual_keyboard_size_label, wStep, hStep)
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
                    // In edit mode the spot only sticks after Save.
                    if (dragging && !editing) {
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
        rows().forEachIndexed { index, keys ->
            val row = buildRow(keys)
            // Rows keep a gap too, so the keys never touch across the row line.
            (row.layoutParams as LinearLayout.LayoutParams).topMargin =
                if (index == 0) 0 else dp(KEY_GAP_DP)
            binding.vkKeyRows.addView(row)
        }
    }

    private fun letter(c: String): String = if (shift || capsLock) c.uppercase() else c

    private fun rows(): List<List<Key>> {
        val deleteKey = Key("⌫", 1.4f, "DEL")
        val enterKey = Key("⏎", 1.4f, "ENTER")
        val spaceKey = Key(" ", 4f, "TEXT: ")
        fun keys(source: String) = source.map { Key("$it", 1f, "TEXT:$it") }

        if (pageIndex == 0) {
            fun letters(source: String) = source.map { c ->
                val text = letter(c.toString())
                Key(text, 1f, "TEXT:$text")
            }
            return listOf(
                "1234567890".map { Key("$it", 1f, "TEXT:$it") },
                letters("qwertyuiop"),
                letters("asdfghjkl"),
                listOf(Key(if (capsLock) "⇪" else "⇧", 1.4f, "SHIFT")) +
                    letters("zxcvbnm") + listOf(deleteKey),
                listOf(
                    Key("?123", 1.4f, "PAGE"), Key(",", 1f, "TEXT:,"),
                    spaceKey, Key(".", 1f, "TEXT:."), enterKey
                )
            )
        }

        // Symbol pages, in the same order as the phone keyboard's two pages.
        val abc = Key("abc", 1.4f, "ABC")
        // Shows the page in view, not the other one, so "1/2" always means page one.
        val pageKey = Key(if (pageIndex == 1) "1/2" else "2/2", 1.4f, "PAGE")
        // Codepoints, so no escape sequence in this file can be quoted wrong.
        val backtick = 0x60.toChar().toString()
        val backslash = 0x5C.toChar().toString()
        val dollar = 0x24.toChar().toString()
        val quote = 0x22.toChar().toString()
        val numbers = "1234567890".map { Key("$it", 1f, "TEXT:$it") }
        val bottom = listOf(abc, Key(",", 1f, "TEXT:,"), spaceKey, Key(".", 1f, "TEXT:."))
        return if (pageIndex == 1) listOf(
            numbers,
            keys("+×÷=/_<>[]"),
            keys("!@#₫%^&*()"),
            listOf(pageKey) + keys("-'" + quote + ":;,?") + listOf(deleteKey),
            bottom
        ) else listOf(
            numbers,
            keys(backtick + "~" + backslash + "|{}€£¥" + dollar),
            keys("°•○●□■♤♡◇♧"),
            listOf(pageKey) + keys("☆▪¤《》¡¿") + listOf(deleteKey),
            bottom
        )
    }

    private fun buildRow(keys: List<Key>): LinearLayout {
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(rowHeight)
        )
        keys.forEachIndexed { index, key ->
            val view = TextView(context)
            view.text = key.label
            view.gravity = Gravity.CENTER
            // The label grows with the key, so a taller key is a bigger key.
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, rowHeight * 0.36f)
            view.setTextColor(ContextCompat.getColor(context, R.color.turtle_primary_text))
            view.background = ContextCompat.getDrawable(context, R.drawable.background_grid_card)
            view.isClickable = true
            view.isFocusable = true
            view.contentDescription = key.label
            val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, key.weight)
            params.marginStart = if (index == 0) 0 else dp(KEY_GAP_DP)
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
                typeText(action.removePrefix("TEXT:"))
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
            action == "ENTER" -> {
                sender.sendEnter()
                resetTelex()
            }
            action == "PAGE" -> {
                pageIndex = if (pageIndex == 1) 2 else 1
                shift = false
                buildKeys()
            }
            action == "ABC" -> {
                pageIndex = 0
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

    /** Types into the game itself: the chat box sees these chars like the system IME's. */
    private fun send(text: String) {
        resetTelex()
        sendChars(text)
    }

    private fun sendChars(text: String) {
        text.forEach { c -> if (c == '\n') sender.sendEnter() else sender.sendChar(c) }
    }

    private fun backspace() {
        if (!telex || telexRaw.isEmpty()) {
            sender.sendBackspace()
            return
        }
        // Undo the last letter typed, not the last letter on screen ("cá" came from "cas").
        repeat(telexShown.length) { sender.sendBackspace() }
        telexRaw.deleteCharAt(telexRaw.length - 1)
        telexShown = if (telexRaw.isEmpty()) "" else telexWord(telexRaw.toString())
        sendChars(telexShown)
    }

    // ---------------------------------------------------------------- telex

    /** English letters go straight out; Vietnamese mode turns them into Telex words. */
    private fun typeText(text: String) {
        if (!telex) {
            send(text)
            return
        }
        text.forEach { c -> if (c.isLetter()) typeTelex(c) else send(c.toString()) }
    }

    private fun typeTelex(c: Char) {
        telexRaw.append(c)
        val word = telexWord(telexRaw.toString())
        // The same keys put a new word on screen ("cas" -> "cá"), so the old one is erased.
        if (word.length == telexShown.length + 1 && word.startsWith(telexShown)) {
            sender.sendChar(word.last())
        } else {
            repeat(telexShown.length) { sender.sendBackspace() }
            sendChars(word)
        }
        telexShown = word
    }

    private fun resetTelex() {
        telexRaw.setLength(0)
        telexShown = ""
    }

    private fun toggleTelex() {
        telex = !telex
        resetTelex()
        prefs.edit().putBoolean(KEY_TELEX, telex).apply()
        refreshTelexButton()
        feedback(binding.vkTelex)
    }

    private fun refreshTelexButton() {
        binding.vkTelex.text = if (telex) "VI" else "EN"
    }

    /** Telex: "cas" -> "cá", "ddoongf" -> "đồng", "aw" -> "ă". */
    private fun telexWord(raw: String): String {
        if (raw.isEmpty()) return raw
        var word = raw.lowercase()
        var tone = 0
        val mark = TONE_MARKS[word.last()]
        if (mark != null) {
            val stripped = shapes(word.dropLast(1))
            // "ts" has no vowel: the s stays a letter.
            if (stripped.any { it in VOWELS }) {
                tone = mark
                word = stripped
            } else {
                word = shapes(word)
            }
        } else {
            word = shapes(word)
        }
        val out = if (tone > 0) applyTone(word, tone) else word
        return if (raw.first().isUpperCase()) out.replaceFirstChar { it.uppercase() } else out
    }

    private fun shapes(source: String): String = source
        .replace("dd", "đ")
        .replace("aa", "â").replace("ee", "ê").replace("oo", "ô")
        .replace("uow", "ươ").replace("uoiw", "ươi")
        .replace("aw", "ă").replace("ow", "ơ").replace("uw", "ư")
        .replace("oiw", "ơi")
        .replace("w", "ư")

    private fun applyTone(word: String, tone: Int): String {
        val index = toneIndex(word) ?: return word
        val forms = TONED_VOWELS[word[index]] ?: return word
        return word.substring(0, index) + forms[tone - 1] + word.substring(index + 1)
    }

    /** The mark sits on a shaped vowel, else the second vowel of a closed word, else the first. */
    private fun toneIndex(word: String): Int? {
        val vowels = word.indices.filter { word[it] in VOWELS }
        if (vowels.isEmpty()) return null
        if (vowels.size == 1) return vowels[0]
        val shaped = vowels.filter { word[it] in SHAPED_VOWELS }
        if (shaped.isNotEmpty()) return shaped.last()
        // qu and gi spend their u/i on the consonant.
        val skip = if (word.startsWith("qu") || word.startsWith("gi")) 1 else 0
        val rest = vowels.filter { it != skip }
        if (rest.isEmpty()) return vowels[0]
        val closed = word.last() !in VOWELS
        return if (rest.size >= 3 || (rest.size >= 2 && closed)) rest[1] else rest[0]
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
                    send(glyph)
                    feedback(it)
                }
            }
            panel.addView(row)
        }
    }

    private fun buildClipboardActions() {
        val row = binding.vkClipActions
        row.removeAllViews()
        val view = TextView(context)
        view.setText(R.string.virtual_keyboard_paste)
        view.gravity = Gravity.CENTER
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        view.setTextColor(ContextCompat.getColor(context, R.color.turtle_primary_text))
        view.background = ContextCompat.getDrawable(context, R.drawable.background_grid_card)
        row.addView(view, LinearLayout.LayoutParams(0, dp(40), 1f))
        view.setOnClickListener {
            send(clipboardText())
            feedback(it)
        }
    }

    private fun showSettings() {
        val items = arrayOf(
            context.getString(R.string.virtual_keyboard_vibrate),
            context.getString(R.string.virtual_keyboard_sound)
        )
        val checked = booleanArrayOf(
            prefs.getBoolean(KEY_VIBRATE, true),
            prefs.getBoolean(KEY_SOUND, true)
        )
        AlertDialog.Builder(context)
            .setTitle(R.string.virtual_keyboard_settings)
            .setMultiChoiceItems(items, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(R.string.generic_confirm) { _, _ ->
                prefs.edit()
                    .putBoolean(KEY_VIBRATE, checked[0])
                    .putBoolean(KEY_SOUND, checked[1])
                    .apply()
            }
            .setNegativeButton(R.string.generic_close, null)
            .show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val PREFS = "virtual_keyboard"
        private const val KEY_X = "card_x"
        private const val KEY_Y = "card_y"
        private const val KEY_W_STEP = "width_step"
        private const val KEY_H_STEP = "height_step"
        private const val KEY_VIBRATE = "vibrate"
        private const val KEY_SOUND = "sound"
        private const val KEY_TELEX = "telex"
        // Five steps either way from the default size; width and height count separately.
        private const val STEP_LIMIT = 5
        private const val WIDTH_STEP = 0.06f
        private const val BASE_ROW_H = 42
        private const val HEIGHT_STEP_DP = 5
        private const val MIN_ROW_H = 24
        private const val KEY_GAP_DP = 5
        private const val VOWELS = "aăâeêioôơuưy"
        private const val SHAPED_VOWELS = "ăâêôơư"
        // s sắc, f huyền, r hỏi, x ngã, j nặng, z bỏ dấu.
        private val TONE_MARKS = mapOf('s' to 1, 'f' to 2, 'r' to 3, 'x' to 4, 'j' to 5, 'z' to 0)
        private val TONED_VOWELS = mapOf(
            'a' to "áàảãạ", 'ă' to "ắằẳẵặ", 'â' to "ấầẩẫậ",
            'e' to "éèẻẽẹ", 'ê' to "ếềểễệ",
            'i' to "íìỉĩị",
            'o' to "óòỏõọ", 'ô' to "ốồổỗộ", 'ơ' to "ớờởỡợ",
            'u' to "úùủũụ", 'ư' to "ứừửữự",
            'y' to "ýỳỷỹỵ"
        )
    }
}
