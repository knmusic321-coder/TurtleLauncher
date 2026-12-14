package com.endiq.turtlelauncher.ui.subassembly.serverinfo

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.transition.ChangeBounds
import androidx.transition.Fade
import androidx.transition.TransitionManager
import androidx.transition.TransitionSet
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.feature.serverinfo.MinecraftServerPing
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.task.TaskExecutors
import com.endiq.turtlelauncher.utils.anim.MotionSpec
import com.endiq.turtlelauncher.utils.anim.TurtleTransitions

/**
 * Home screen card: type a server address, read its status. Every address is one row inside
 * the card, so pressing + never pushes an input outside the frame. The addresses are saved
 * newline-separated, so the card pings them again the next time the launcher opens.
 * Self-contained - the home fragment only places it.
 */
class ServerInfoCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val rows: LinearLayout
    private val body: View
    private val toggle: View
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var collapsed = false
    // The width the layout gave the card; collapsing gives it back to the chevron alone.
    private var expandedWidth = 0

    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(R.layout.view_server_info_card, this, true)
        rows = findViewById(R.id.server_info_rows)
        body = findViewById(R.id.server_info_body)
        toggle = findViewById(R.id.server_info_toggle)
        // The width is only known once the card is placed, so a saved fold waits for that.
        collapsed = prefs.getBoolean(KEY_COLLAPSED, false)
        body.visibility = if (collapsed) View.GONE else View.VISIBLE
        toggle.rotation = if (collapsed) 0f else 180f
        toggle.setOnClickListener { setCollapsed(!collapsed) }
        findViewById<View>(R.id.server_info_add).setOnClickListener {
            addRow("").requestFocus()
        }

        val saved = AllSettings.serverInfoAddress.getValue()
        val addresses = if (saved.isBlank()) emptyList() else saved.split("\n")
        if (addresses.isEmpty()) {
            addRow("", animate = false)
        } else {
            addresses.forEach { addRow(it.trim(), animate = false) }
        }
    }

    /**
     * Folds the card into its chevron and back. Same idea as the home island: one continuous
     * shape change on the card's own frame, so nothing else on the screen moves with it.
     */
    private fun setCollapsed(on: Boolean) {
        if (on == collapsed) return
        collapsed = on
        prefs.edit().putBoolean(KEY_COLLAPSED, on).apply()
        applyCollapsed(on, animate = true)
        toggle.animate()
            .rotation(if (on) 0f else 180f)
            .setDuration(MotionSpec.ms(MotionSpec.MORPH_MS))
            .setInterpolator(MotionSpec.EASE_IN_OUT)
            .start()
    }

    private fun applyCollapsed(on: Boolean, animate: Boolean) {
        val params = layoutParams ?: return
        val host = parent as? ViewGroup
        if (on) expandedWidth = params.width
        if (animate && host != null && TurtleTransitions.isEnabled()) {
            val fade = Fade(Fade.IN or Fade.OUT).apply { addTarget(R.id.server_info_body) }
            val morph = TransitionSet()
                .addTransition(ChangeBounds())
                .addTransition(fade)
            morph.ordering = TransitionSet.ORDERING_TOGETHER
            morph.duration = MotionSpec.ms(MotionSpec.MORPH_MS)
            morph.interpolator = if (on) MotionSpec.EASE_IN else MotionSpec.EASE_OUT
            TransitionManager.beginDelayedTransition(host, morph)
        }
        body.visibility = if (on) View.GONE else View.VISIBLE
        params.width = if (on) ViewGroup.LayoutParams.WRAP_CONTENT else expandedWidth
        layoutParams = params
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // A fold saved last time is applied now, when the card finally has its width.
        if (collapsed && expandedWidth <= 0) applyCollapsed(true, animate = false)
        for (index in 0 until rows.childCount) {
            val row = rows.getChildAt(index)
            if (row.findViewById<EditText>(R.id.server_info_input).text.isNotBlank()) refresh(row)
        }
    }

    /** Adds a row inside the card. The + button and the saved list both go through here. */
    private fun addRow(address: String, animate: Boolean = true): View {
        val row = LayoutInflater.from(context).inflate(R.layout.view_server_info_row, rows, false)
        val input = row.findViewById<EditText>(R.id.server_info_input)
        val motd = row.findViewById<TextView>(R.id.server_info_motd)
        val facts = row.findViewById<TextView>(R.id.server_info_facts)
        val params = row.layoutParams as LinearLayout.LayoutParams
        params.topMargin = if (rows.childCount > 0) dp(10f).toInt() else 0
        row.layoutParams = params

        input.setText(address)
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                input.clearFocus()
                refresh(row)
                true
            } else {
                false
            }
        }
        row.findViewById<View>(R.id.server_info_refresh).setOnClickListener { refresh(row) }
        row.findViewById<View>(R.id.server_info_clear).setOnClickListener {
            if (rows.childCount > 1) {
                // More than one shape on screen: the X folds this one away, frame stays.
                rows.removeView(row)
                saveAddresses()
            } else {
                input.setText("")
                motd.visibility = GONE
                facts.visibility = GONE
                saveAddresses()
            }
        }

        rows.addView(row)
        if (animate) animateIn(row)
        return row
    }

    /** A new row arrives with the enter curve: starts moving at once, lands softly. */
    private fun animateIn(row: View) {
        if (!TurtleTransitions.isEnabled()) return
        row.alpha = 0f
        row.translationY = dp(8f)
        row.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(MotionSpec.ms(ROW_IN_MS))
            .setInterpolator(MotionSpec.EASE_OUT)
            .start()
    }

    private fun refresh(row: View) {
        val input = row.findViewById<EditText>(R.id.server_info_input)
        val motd = row.findViewById<TextView>(R.id.server_info_motd)
        val facts = row.findViewById<TextView>(R.id.server_info_facts)
        val address = input.text.toString().trim()
        if (address.isEmpty()) {
            motd.visibility = GONE
            facts.visibility = GONE
            saveAddresses()
            return
        }
        saveAddresses()
        motd.visibility = GONE
        facts.text = context.getString(R.string.server_info_pinging)
        facts.visibility = VISIBLE

        TaskExecutors.getDefault().execute {
            val status = MinecraftServerPing.ping(address, PING_TIMEOUT_MS)
            TaskExecutors.runInUIThread {
                // A newer address typed in the meantime wins over this answer.
                if (row.isAttachedToWindow && address == input.text.toString().trim()) {
                    show(motd, facts, status)
                }
            }
        }
    }

    private fun show(motd: TextView, facts: TextView, status: MinecraftServerPing.Status) {
        if (status.error != null) {
            motd.visibility = GONE
            facts.text = context.getString(R.string.server_info_offline, status.error)
            facts.visibility = VISIBLE
            return
        }
        motd.text = status.motd
        motd.visibility = if (status.motd.isEmpty()) GONE else VISIBLE

        val players = status.online.toString() + "/" + status.max
        val version = status.version.ifEmpty { "?" }
        facts.text = context.getString(R.string.server_info_facts, players, version, status.latencyMs)

        val extra = ArrayList<String>()
        if (status.sample.isNotEmpty()) extra.add(context.getString(R.string.server_info_sample, status.sample))
        if (status.modType.isNotEmpty()) extra.add(status.modType)
        if (status.secureChat) extra.add(context.getString(R.string.server_info_secure_chat))
        if (extra.isNotEmpty()) facts.append("\n" + extra.joinToString(" · "))
        facts.visibility = VISIBLE

        // Secondary motion: the follower line settles a beat after the main block.
        if (TurtleTransitions.isEnabled() && facts.isAttachedToWindow) {
            facts.alpha = 0f
            facts.animate()
                .alpha(1f)
                .setStartDelay(MotionSpec.ms(ROW_IN_MS / 2))
                .setDuration(MotionSpec.ms(MotionSpec.FADE_MS))
                .setInterpolator(MotionSpec.EASE_OUT)
                .start()
        }
    }

    /** The rows are the only copy of the addresses; this is what gets written to settings. */
    private fun saveAddresses() {
        val joined = (0 until rows.childCount)
            .mapNotNull { index ->
                rows.getChildAt(index).findViewById<EditText>(R.id.server_info_input)
                    .text.toString().trim().ifEmpty { null }
            }
            .joinToString("\n")
        if (joined != AllSettings.serverInfoAddress.getValue()) {
            AllSettings.serverInfoAddress.put(joined).save()
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    companion object {
        private const val PING_TIMEOUT_MS = 4000
        private const val ROW_IN_MS = 240L
        private const val PREFS = "server_card"
        private const val KEY_COLLAPSED = "collapsed"
    }
}
