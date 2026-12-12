package com.endiq.turtlelauncher.ui.view

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * Makes any view a free-floating tile: drag it anywhere inside its parent, and a tap
 * (a touch that never left the slop circle) runs [onClick]. The last spot is stored as a
 * fraction of the free space, so it survives rotation and the next launch.
 *
 * Shortcut: the tile is positioned with translations from its layout constraints, so it
 * must stay a direct child of the view that defines its bounds.
 */
object DraggableIcon {

    @JvmStatic
    @SuppressLint("ClickableViewAccessibility")
    fun attach(view: View, prefsName: String, onClick: Runnable) {
        val prefs = view.context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

        fun freeSpace(): Pair<Float, Float> {
            val parent = view.parent as? View ?: return 0f to 0f
            val width = (parent.width - view.width).coerceAtLeast(0).toFloat()
            val height = (parent.height - view.height).coerceAtLeast(0).toFloat()
            return width to height
        }

        fun place() {
            val (width, height) = freeSpace()
            // y counts from the bottom, which is where the tile is constrained to.
            view.translationX = prefs.getFloat("x", 0.04f) * width
            view.translationY = -prefs.getFloat("y", 0.30f) * height
        }

        // The parent has no size until the first layout pass, so wait for it.
        view.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(
                v: View,
                left: Int,
                top: Int,
                right: Int,
                bottom: Int,
                oldLeft: Int,
                oldTop: Int,
                oldRight: Int,
                oldBottom: Int
            ) {
                val parentWidth = (view.parent as? View)?.width ?: 0
                if (view.width == 0 || parentWidth == 0) return
                view.removeOnLayoutChangeListener(this)
                place()
            }
        })

        val slop = ViewConfiguration.get(view.context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0f
        var startY = 0f
        var moved = false

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = view.translationX
                    startY = view.translationY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) moved = true
                    if (moved) {
                        val (width, height) = freeSpace()
                        view.translationX = (startX + dx).coerceIn(0f, width)
                        view.translationY = (startY + dy).coerceIn(-height, 0f)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        val (width, height) = freeSpace()
                        prefs.edit()
                            .putFloat("x", if (width > 0f) view.translationX / width else 0f)
                            .putFloat("y", if (height > 0f) -view.translationY / height else 0f)
                            .apply()
                    } else {
                        onClick.run()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }
}
