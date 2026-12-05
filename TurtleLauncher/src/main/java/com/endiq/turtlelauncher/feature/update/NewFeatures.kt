package com.endiq.turtlelauncher.feature.update

import android.view.View
import android.widget.TextView
import com.endiq.turtlelauncher.BuildConfig
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings

/**
 * The "NEW" tag next to a feature shipped in the current launcher version.
 *
 * The record is per version on purpose: bumping the version name in gradle.properties tags the
 * feature again, so a release only has to list what it added. A tag clears itself the first time
 * the user opens the row it points at, not when the launcher starts, so it cannot disappear
 * before anybody saw it.
 */
object NewFeatures {
    /** Features shipped in this version, keyed by the settings row that opens them. */
    private val CURRENT = setOf("custom_interface")

    @JvmStatic
    fun isNew(key: String): Boolean {
        if (key !in CURRENT) return false
        val tag = "${BuildConfig.VERSION_NAME}:$key"
        return seen().none { it == tag }
    }

    @JvmStatic
    fun markSeen(key: String) {
        if (!isNew(key)) return
        val tag = "${BuildConfig.VERSION_NAME}:$key"
        AllSettings.newFeaturesSeen.put((seen() + tag).joinToString(",")).save()
    }

    /** Shows [badge] while [key] is new, and keeps it out of the row once it is not. */
    @JvmStatic
    fun bind(badge: TextView, key: String) {
        badge.text = badge.context.getString(R.string.new_badge_label)
        badge.visibility = if (isNew(key)) View.VISIBLE else View.GONE
    }

    private fun seen(): List<String> =
        AllSettings.newFeaturesSeen.getValue().split(",").filter { it.isNotBlank() }
}
