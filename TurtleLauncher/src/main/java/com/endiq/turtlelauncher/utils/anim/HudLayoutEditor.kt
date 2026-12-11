package com.endiq.turtlelauncher.utils.anim

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.endiq.turtlelauncher.R
import com.petterp.floatingx.assist.FxDisplayMode
import com.petterp.floatingx.assist.FxGravity
import com.petterp.floatingx.assist.helper.FxScopeHelper
import com.petterp.floatingx.listener.control.IFxScopeControl
import kotlin.math.abs

/**
 * The in-game half of "Adjust in the game menu": drag each module on the running game.
 *
 * The panel's preview approximates the screen with rectangles. This is the other half - every
 * HUD module is its own floating window ([HudModuleWindows]), and while the editor is open each
 * one can be dragged on its own, over the real game, at its real size. What is arranged here is
 * what gets stored, so there is no second layout that can drift away from it.
 *
 * Touch is the whole risk in a HUD over a game, and it is handled in two layers:
 *
 *  - the modules are plain views in the activity's content view, not floating windows, so they
 *    do not sit in a clickable container that would swallow the game's touches;
 *  - only the edited module's own view carries the drag listener, and the listener is removed
 *    when the editor closes.
 *
 * A tap (as opposed to a drag) on a module ends editing, which is the escape hatch when the
 * buttons are hard to reach with a game running underneath.
 */
object HudLayoutEditor {

    private var session: Session? = null

    /** True while the user is arranging modules, so a settings refresh does not fight the drag. */
    @JvmStatic
    val isActive: Boolean
        get() = session != null

    @JvmStatic
    fun open(
        context: Context,
        windows: HudWindowHost,
        onFinished: (dirty: Boolean) -> Unit = {}
    ) {
        if (session != null) return
        val activity = context as? android.app.Activity ?: return
        session = Session(activity.applicationContext, activity, windows, onFinished).also { it.start() }
    }

    /** Closes the editor, keeping and saving whatever was dragged. */
    @JvmStatic
    fun close() {
        session?.finish(save = true)
        session = null
    }

    /** Closes the editor and discards the drag. */
    @JvmStatic
    fun cancel() {
        session?.finish(save = false)
        session = null
    }

    /** Called when the game window goes away mid-edit, so a drag is not silently lost. */
    @JvmStatic
    fun closeIfActive() {
        if (session != null) close()
    }

    /**
     * What the editor needs from the renderer: the live module views, and a way to put the result
     * back. Kept as an interface so the editor does not reach into `GameMenuViewWrapper`.
     */
    interface HudWindowHost {
        /** Every module currently on screen, keyed the same way [MenuTuningModel] keys them. */
        fun editorPieces(): List<Piece>

        /**
         * Stores the dragged positions as fractions and rebuilds the HUD from them, so the screen
         * and the settings file cannot disagree.
         */
        fun applyEditorLayout(positions: Map<String, MenuTuningModel.Placement>)

        class Piece(
            val key: String,
            val view: View,
            val window: HudModuleHandle,
            val originX: Float,
            val originY: Float
        )
    }

    private class Session(
        private val context: Context,
        private val activity: android.app.Activity,
        private val host: HudWindowHost,
        private val onFinished: (Boolean) -> Unit
    ) {
        private var dirty = false
        private var closed = false
        private var bar: IFxScopeControl? = null
        private val pieces = mutableListOf<Draggable>()

        private class Draggable(
            val piece: HudWindowHost.Piece,
            var x: Float,
            var y: Float
        )

        fun start() {
            for (piece in host.editorPieces()) {
                val draggable = Draggable(piece, piece.originX, piece.originY)
                // The module's own view takes the gesture; the container does not intercept, so
                // nothing else is consumed.
                attachDrag(draggable)
                pieces.add(draggable)
            }
            showBar()
            if (pieces.isEmpty()) finish(save = false)
        }

        @SuppressLint("ClickableViewAccessibility")
        private fun attachDrag(draggable: Draggable) {
            val view = draggable.piece.view
            var grabX = 0f
            var grabY = 0f
            var downX = 0f
            var downY = 0f
            var dragging = false
            val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop

            view.setOnTouchListener { touched, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        grabX = draggable.x
                        grabY = draggable.y
                        downX = event.rawX
                        downY = event.rawY
                        dragging = false
                        true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downX
                        val dy = event.rawY - downY
                        if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                            dragging = true
                            touched.performHapticFeedback(
                                android.view.HapticFeedbackConstants.KEYBOARD_TAP
                            )
                        }
                        if (dragging) {
                            val screen = screenSize()
                            // The drawn size, not the measured one: the game scales the module
                            // with a top-left pivot, so the finger sees width x scale.
                            val kept = HudModules.fitOnScreen(
                                grabX + dx, grabY + dy,
                                touched.width * touched.scaleX,
                                touched.height * touched.scaleY,
                                screen.first, screen.second
                            )
                            draggable.x = kept.first
                            draggable.y = kept.second
                            // The module is a plain view, so assigning its position is all it
                            // takes; fitOnScreen above has already kept it on screen.
                            draggable.piece.window.moveTo(draggable.x, draggable.y)
                        }
                        true
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (dragging) {
                            dirty = true
                            draggable.piece.window.moveTo(draggable.x, draggable.y)
                        } else {
                            finish(save = true)
                        }
                        true
                    }

                    else -> false
                }
            }
        }

        /**
         * The display the game renders into, asked the same way the renderer asks.
         *
         * `resources.displayMetrics` is the launcher window, which is not that rectangle once a
         * game is running; the two disagreed and a drop landed somewhere else in game.
         */
        private fun screenSize(): Pair<Float, Float> {
            val metrics = HudModules.screenMetrics(activity)
            return metrics.widthPixels.toFloat() to metrics.heightPixels.toFloat()
        }

        private fun showBar() {
            val density = context.resources.displayMetrics.density
            fun action(text: String, color: Int, run: () -> Unit): TextView =
                TextView(context).apply {
                    this.text = text
                    setTextColor(color)
                    textSize = 13f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(density, 18), dp(density, 10), dp(density, 18), dp(density, 10))
                    setOnClickListener { run() }
                }

            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(density, 8), dp(density, 8), dp(density, 8), dp(density, 8))
                addView(
                    action(context.getString(R.string.hud_editor_cancel), 0xFFFF8A80.toInt()) {
                        cancel()
                    },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginEnd = dp(density, 8) }
                )
                addView(
                    action(context.getString(R.string.hud_editor_done), 0xFF9CCF93.toInt()) {
                        close()
                    },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                )
            }
            val hint = TextView(context).apply {
                text = context.getString(R.string.hud_editor_hint)
                setTextColor(0xE6FFFFFF.toInt())
                textSize = 11f
                gravity = Gravity.CENTER
                setPadding(dp(density, 12), dp(density, 8), dp(density, 12), 0)
            }
            val barView = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = context.getDrawable(R.drawable.background_liquid_island)
                addView(hint)
                addView(row)
            }

            // DisplayOnly: the bar must not block the game or the modules around it.
            val scope = FxScopeHelper.Builder().apply {
                setLayoutView(barView)
                setGravity(FxGravity.BOTTOM_OR_CENTER)
                setEnableEdgeAdsorption(false)
                setEnableAnimation(false)
                setDisplayMode(FxDisplayMode.DisplayOnly)
            }.build().toControl(activity)
            scope.show()
            bar = scope
        }

        fun finish(save: Boolean) {
            if (closed) return
            closed = true
            bar?.cancel()
            bar = null
            for (draggable in pieces) {
                // The listener is what makes a module swallow touches; it must not survive the
                // editor, or the HUD would keep eating taps aimed at the game.
                draggable.piece.view.setOnTouchListener(null)
            }
            if (save && dirty) {
                val metrics = HudModules.screenMetrics(activity)
                val positions = pieces.associate { draggable ->
                    val size = draggable.piece.view
                    // The drawn size (width x scale): the fraction is of the free travel the
                    // module really occupies, which is what the renderer turns back into a
                    // position. Using the unscaled width made a scaled module drift on reopen.
                    val fx = HudModules.fraction(
                        draggable.x, size.width * size.scaleX, metrics.widthPixels.toFloat()
                    )
                    val fy = HudModules.fraction(
                        draggable.y, size.height * size.scaleY, metrics.heightPixels.toFloat()
                    )
                    // Scale and opacity are the panel's business; the editor keeps them.
                    val current = MenuTuningModel.load()[draggable.piece.key]
                        ?: MenuTuningModel.Placement()
                    draggable.piece.key to current.copy(x = fx, y = fy)
                }
                host.applyEditorLayout(positions)
            }
            pieces.clear()
            onFinished(save && dirty)
        }

        private fun dp(density: Float, value: Int): Int = (value * density).toInt()
    }

}
