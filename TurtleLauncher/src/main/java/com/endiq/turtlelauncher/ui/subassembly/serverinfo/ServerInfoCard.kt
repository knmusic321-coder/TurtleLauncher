package com.endiq.turtlelauncher.ui.subassembly.serverinfo

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.feature.serverinfo.MinecraftServerPing
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.task.TaskExecutors

/**
 * Home screen card: type a server address, read its status. The address is saved, so the card
 * pings again the next time the launcher opens. Self-contained - the home fragment only places it.
 */
class ServerInfoCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val input: EditText
    private val motdView: TextView
    private val factsView: TextView

    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(R.layout.view_server_info_card, this, true)
        input = findViewById(R.id.server_info_input)
        motdView = findViewById(R.id.server_info_motd)
        factsView = findViewById(R.id.server_info_facts)

        input.setText(AllSettings.serverInfoAddress.getValue())
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                input.clearFocus()
                refresh()
                true
            } else {
                false
            }
        }
        findViewById<View>(R.id.server_info_refresh).setOnClickListener { refresh() }
        findViewById<View>(R.id.server_info_clear).setOnClickListener {
            input.setText("")
            AllSettings.serverInfoAddress.put("").save()
            motdView.visibility = GONE
            factsView.visibility = GONE
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (input.text.isNotBlank()) refresh()
    }

    private fun refresh() {
        val address = input.text.toString().trim()
        if (address.isEmpty()) {
            motdView.visibility = GONE
            factsView.visibility = GONE
            return
        }
        AllSettings.serverInfoAddress.put(address).save()
        motdView.visibility = GONE
        factsView.text = context.getString(R.string.server_info_pinging)
        factsView.visibility = VISIBLE

        TaskExecutors.getDefault().execute {
            val status = MinecraftServerPing.ping(address, PING_TIMEOUT_MS)
            TaskExecutors.runInUIThread {
                // A newer address typed in the meantime wins over this answer.
                if (isAttachedToWindow && address == input.text.toString().trim()) show(status)
            }
        }
    }

    private fun show(status: MinecraftServerPing.Status) {
        if (status.error != null) {
            motdView.visibility = GONE
            factsView.text = context.getString(R.string.server_info_offline, status.error)
            factsView.visibility = VISIBLE
            return
        }
        motdView.text = status.motd
        motdView.visibility = if (status.motd.isEmpty()) GONE else VISIBLE

        val players = status.online.toString() + "/" + status.max
        val version = status.version.ifEmpty { "?" }
        factsView.text = context.getString(R.string.server_info_facts, players, version, status.latencyMs)

        val extra = ArrayList<String>()
        if (status.sample.isNotEmpty()) extra.add(context.getString(R.string.server_info_sample, status.sample))
        if (status.modType.isNotEmpty()) extra.add(status.modType)
        if (status.secureChat) extra.add(context.getString(R.string.server_info_secure_chat))
        if (extra.isNotEmpty()) factsView.append("\n" + extra.joinToString(" · "))
        factsView.visibility = VISIBLE
    }

    companion object {
        private const val PING_TIMEOUT_MS = 4000
    }
}
