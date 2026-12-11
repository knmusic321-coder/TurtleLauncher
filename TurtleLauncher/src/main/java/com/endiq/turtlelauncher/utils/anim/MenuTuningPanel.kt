package com.endiq.turtlelauncher.utils.anim

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.ui.miuix.MiuixSlider
import com.endiq.turtlelauncher.ui.miuix.MiuixSwitch
import com.endiq.turtlelauncher.ui.miuix.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * "Adjust in the game menu", rebuilt as direct manipulation.
 *
 * The previous panel put a list of pieces next to four sliders per piece ("horizontal offset
 * -32 dp"), which asked the user to edit numbers for a screen they could not see. This panel
 * draws that screen instead: the menu and its HUD are rendered in a preview, and a piece is
 * moved by dragging it and resized by pinching it, exactly where it will appear in game.
 *
 * Structure, mirroring the reference layout:
 *
 *   ┌ tab chips ─────────────────────────────────────────────┐
 *   │ HUD Modules (12)      Game menu (6)                    │
 *   ├──────────────────────────┬─────────────────────────────┤
 *   │ preview (drag / pinch)   │ title + X% · Y%             │
 *   │                          │ Scale  ──────●─────         │
 *   │                          │ Opacity ─────●──────        │
 *   │                          │ ── piece rows ──            │
 *   │                          │ FPS Counter        [ ON ]   │
 *   │                          │ CPS Counter        [OFF]    │
 *   └──────────────────────────┴─────────────────────────────┘
 *
 * Deliberately not added: per-module colour. The in-game HUD paints its own palette from the
 * theme (`GameMenuViewWrapper`), so a colour chosen here would need the renderer changed too,
 * and this change stays inside the panel. The layout values themselves are already understood
 * by the model, so adding colour later is a model change, not a rewrite.
 *
 * The preview is a plain [View] that draws each piece itself rather than inflating the real
 * menu layout twice: the real layout expects a live game window, and inflating it here would
 * bind listeners that belong to a running session.
 */
object MenuTuningPanel {

    /**
     * Opens the panel. Works with or without a running game: the preview always shows the stored
     * layout, which is the whole point of being able to arrange it from Settings.
     */
    /**
     * @param onOpenInGame offered as a row when the panel was opened from a running game, so the
     * user can switch from the approximation to the real thing. Null from Settings, where there
     * is no game to drag over.
     */
    @JvmStatic
    @JvmOverloads
    fun show(context: Context, onOpenInGame: (() -> Unit)? = null) {
        val activity = context as? android.app.Activity ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        val colors = MiuixTheme.colors(activity)
        val dialog = Dialog(activity, R.style.CustomAlertDialogTheme)

        var tab = MenuTuningModel.Tab.HUD
        var selected: String = MenuTuningModel.HUD_PIECES.first().key
        // Declared before the views that use it: a local variable must exist above its first
        // reference, and the three renderers below are mutually recursive.
        var renderAll: () -> Unit = {}
        var stored: MutableMap<String, MenuTuningModel.Placement> =
            MenuTuningModel.load().toMutableMap()

        // Set while the detail column is built, so a drag in the preview can move the same X/Y
        // readout a slider moves - without rebuilding the column and stealing the gesture.
        var onPreviewDragged: (String, MenuTuningModel.Placement) -> Unit = { _, _ -> }
        val preview = PreviewView(activity, colors) { key, placement ->
            stored[key] = placement
            MenuTuningModel.store(key, placement)
            onPreviewDragged(key, placement)
        }

        val tabChips = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            background = activity.getDrawable(R.drawable.background_liquid_island)
            setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4))
        }
        val detailColumn = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10))
        }
        val chipRow = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = activity.getDrawable(R.drawable.background_liquid_chip)
            setPadding(dp(activity, 10), dp(activity, 6), dp(activity, 10), dp(activity, 6))
        }

        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 10), dp(activity, 8))
        }
        val previewHolder = FrameLayout(activity)
        previewHolder.addView(
            preview,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        body.addView(
            previewHolder,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.05f)
                .apply { marginEnd = dp(activity, 10) }
        )
        body.addView(
            ScrollView(activity).apply {
                isVerticalScrollBarEnabled = false
                addView(
                    LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(detailColumn)
                        addView(chipRow)
                    }
                )
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        )

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = activity.getDrawable(R.drawable.background_liquid_panel)
            addView(
                LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), 0)
                    addView(
                        label(
                            activity,
                            activity.getString(R.string.menu_tuning_title),
                            colors.onSurface,
                            MiuixTheme.TypeScale.TITLE.sizeSp,
                            true
                        )
                    )
                    addView(
                        label(
                            activity,
                            activity.getString(R.string.menu_tuning_desc),
                            colors.onSurfaceVariantSummary,
                            MiuixTheme.TypeScale.CAPTION.sizeSp,
                            false
                        )
                    )
                }
            )
            addView(
                tabChips,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(activity, 10)
                    marginStart = dp(activity, 10)
                    marginEnd = dp(activity, 10)
                }
            )
            addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            // The preview is an approximation on purpose - it draws each module as a band, at a
            // size this dialog picked. The editor below is the exact half: the real widgets, at
            // their real size, over the running game, dragged one at a time. Both are offered
            // because the panel can be opened from Settings with no game running, where the
            // in-game editor has nothing to drag.
            if (onOpenInGame != null) {
                addView(
                    LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        background = activity.getDrawable(R.drawable.background_liquid_chip)
                        setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10))
                        addView(
                            label(
                                activity,
                                activity.getString(R.string.menu_tuning_drag_in_game),
                                colors.onSurface, MiuixTheme.TypeScale.BODY.sizeSp, true
                            )
                        )
                        addView(
                            label(
                                activity,
                                activity.getString(R.string.menu_tuning_drag_in_game_desc),
                                colors.onSurfaceVariantSummary,
                                MiuixTheme.TypeScale.CAPTION.sizeSp, false
                            )
                        )
                        setOnClickListener {
                            dialog.dismiss()
                            onOpenInGame.invoke()
                        }
                    },
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginStart = dp(activity, 10)
                        marginEnd = dp(activity, 10)
                        topMargin = dp(activity, 6)
                    }
                )
            }
            addView(
                LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                    setPadding(dp(activity, 16), dp(activity, 6), dp(activity, 16), dp(activity, 12))
                    addView(
                        action(
                            activity,
                            activity.getString(R.string.menu_tuning_reset_all),
                            colors.onSurfaceVariantSummary
                        ) {
                            MenuTuningModel.resetAll()
                            stored.clear()
                            preview.refresh()
                            renderAll()
                            toast(activity, R.string.menu_tuning_saved)
                        }
                    )
                    addView(
                        action(activity, activity.getString(R.string.menu_tuning_done), colors.primary) {
                            dialog.dismiss()
                        }
                    )
                }
            )
        }

        // ── Rendering ────────────────────────────────────────────────────────
        //
        // The three renderers call each other (switching tab rebuilds both halves, and a switch
        // inside a row redraws the detail column), which is why `renderAll` is the variable
        // declared above rather than a local fun.

        fun renderTabs() {
            tabChips.removeAllViews()
            for (candidate in MenuTuningModel.Tab.entries) {
                val active = candidate == tab
                val chip = TextView(activity).apply {
                    text = activity.getString(
                        if (candidate == MenuTuningModel.Tab.HUD) R.string.menu_tuning_tab_hud
                        else R.string.menu_tuning_tab_menu,
                        MenuTuningModel.countOf(candidate)
                    )
                    textSize = MiuixTheme.TypeScale.BODY.sizeSp
                    setTextColor(if (active) colors.onPrimary else colors.onSurface)
                    gravity = Gravity.CENTER
                    setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8))
                    setTypeface(typeface, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                    if (active) setBackgroundColor(colors.primary)
                    setOnClickListener {
                        if (tab == candidate) return@setOnClickListener
                        tab = candidate
                        selected = MenuTuningModel.piecesOf(candidate).first().key
                        preview.select(selected, tab)
                        renderAll()
                        it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    }
                }
                tabChips.addView(
                    chip,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginEnd = dp(activity, 2) }
                )
            }
        }

        fun renderDetail() {
            detailColumn.removeAllViews()
            val pieces = MenuTuningModel.piecesOf(tab)
            val piece = MenuTuningModel.piece(selected) ?: pieces.first()
            val index = pieces.indexOfFirst { it.key == piece.key }.coerceAtLeast(0)
            val placement = MenuTuningModel.placementOf(piece.key, stored, index, pieces.size)

            detailColumn.addView(
                label(
                    activity,
                    activity.getString(piece.labelRes),
                    colors.onSurface,
                    MiuixTheme.TypeScale.HEADLINE.sizeSp,
                    true
                )
            )
            detailColumn.addView(
                label(
                    activity,
                    activity.getString(
                        R.string.menu_tuning_position,
                        MenuTuningModel.percent(placement.x),
                        MenuTuningModel.percent(placement.y)
                    ),
                    colors.onSurfaceVariantSummary,
                    MiuixTheme.TypeScale.CAPTION.sizeSp,
                    false
                )
            )

            val positionLabel = detailColumn.getChildAt(1) as TextView
            fun showPosition(p: MenuTuningModel.Placement) {
                positionLabel.text = activity.getString(
                    R.string.menu_tuning_position,
                    MenuTuningModel.percent(p.x),
                    MenuTuningModel.percent(p.y)
                )
            }
            onPreviewDragged = { key, dragged ->
                if (key == piece.key) showPosition(dragged)
            }

            /**
             * Applies a change to the preview and the readout immediately, but writes it to the
             * settings file only when the gesture ends. Persisting every progress step meant a
             * full rewrite of the launcher settings JSON per slider tick - dozens of file
             * writes per drag - which is both janky and a needless way to risk a corrupt file.
             */
            fun apply(updated: MenuTuningModel.Placement) {
                val clean = MenuTuningModel.sanitize(updated)
                stored[piece.key] = clean
                preview.updatePlacement(piece.key, clean)
                showPosition(clean)
            }

            fun persist() {
                MenuTuningModel.store(
                    piece.key,
                    MenuTuningModel.placementOf(piece.key, stored, index, pieces.size)
                )
            }

            // Only the value label and the preview follow a slider as it moves. Rebuilding the
            // whole detail column here would throw away the SeekBar under the user's finger.
            fun currentPlacement() = MenuTuningModel.placementOf(piece.key, stored, index, pieces.size)
            val scalePercent = { value: Float -> "${(value * 100).roundToInt()}%" }
            detailColumn.addView(
                sliderRow(
                    activity, colors,
                    activity.getString(R.string.menu_tuning_scale),
                    MenuTuningModel.MIN_SCALE, MenuTuningModel.MAX_SCALE,
                    currentPlacement().scale,
                    scalePercent,
                    onValue = { value -> apply(currentPlacement().copy(scale = value)) },
                    onReleased = { persist() }
                ).first
            )
            detailColumn.addView(
                sliderRow(
                    activity, colors,
                    activity.getString(R.string.menu_tuning_opacity),
                    MenuTuningModel.MIN_ALPHA, MenuTuningModel.MAX_ALPHA,
                    currentPlacement().alpha,
                    scalePercent,
                    onValue = { value -> apply(currentPlacement().copy(alpha = value)) },
                    onReleased = { persist() }
                ).first
            )

            detailColumn.addView(
                action(activity, activity.getString(R.string.menu_tuning_reset_piece), colors.onSurfaceVariantSummary) {
                    MenuTuningModel.forget(piece.key)
                    stored.remove(piece.key)
                    preview.refresh()
                    renderAll()
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(activity, 4) }
            )
        }

        fun renderChips() {
            chipRow.removeAllViews()
            for (piece in MenuTuningModel.piecesOf(tab)) {
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(activity, 4), dp(activity, 5), dp(activity, 4), dp(activity, 5))
                }
                row.addView(
                    label(
                        activity,
                        activity.getString(piece.labelRes),
                        if (piece.key == selected) colors.primary else colors.onSurface,
                        MiuixTheme.TypeScale.BODY.sizeSp,
                        piece.key == selected
                    ),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                if (MenuTuningModel.hasSwitch(piece.key)) {
                    row.addView(MiuixSwitch(activity).apply {
                        isChecked = MenuTuningModel.isVisible(piece.key)
                        setOnCheckedChangeListener { _, on ->
                            MenuTuningModel.setVisible(piece.key, on)
                            preview.refresh()
                            if (piece.key == selected) renderDetail()
                        }
                    })
                }
                row.setOnClickListener {
                    selected = piece.key
                    preview.select(piece.key, tab)
                    renderDetail()
                    renderChips()
                }
                chipRow.addView(row)
            }
        }

        renderAll = {
            renderTabs()
            renderDetail()
            renderChips()
        }

        // Picking a piece up in the preview also selects it in the list, so the two halves of
        // the panel never show different pieces.
        preview.onSelected = { key ->
            selected = key
            renderDetail()
            renderChips()
        }

        preview.select(selected, tab)
        preview.refresh()
        renderAll()

        dialog.setContentView(root)
        dialog.show()
        val metrics = activity.resources.displayMetrics
        dialog.window?.setLayout(
            (metrics.widthPixels * 0.96f).roundToInt(),
            (metrics.heightPixels * 0.90f).roundToInt()
        )
    }

    // ── The preview ──────────────────────────────────────────────────────────

    /**
     * Draws the menu surface and its HUD pieces at their stored fractions, and lets the selected
     * piece be dragged and pinched directly.
     *
     * Coordinates are fractions of this view (0..1), not pixels, so a layout arranged on a phone
     * is still correct on a tablet or after a rotation.
     */
    private class PreviewView(
        context: Context,
        private val colors: com.endiq.turtlelauncher.ui.miuix.MiuixColorScheme,
        private val onChanged: (String, MenuTuningModel.Placement) -> Unit
    ) : View(context) {

        // Set by the panel, so tapping a piece in the preview also selects it in the list.
        var onSelected: (String) -> Unit = {}

        private var tab = MenuTuningModel.Tab.HUD
        private var selected: String = MenuTuningModel.HUD_PIECES.first().key
        private var placements: MutableMap<String, MenuTuningModel.Placement> = mutableMapOf()

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * resources.displayMetrics.density
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10f * resources.displayMetrics.scaledDensity
            isSubpixelText = true
        }

        init {
            background = context.getDrawable(R.drawable.background_liquid_chip)
            isClickable = true
        }

        fun select(key: String, nextTab: MenuTuningModel.Tab) {
            selected = key
            tab = nextTab
            invalidate()
        }

        fun refresh() {
            placements = MenuTuningModel.load().toMutableMap()
            invalidate()
        }

        fun updatePlacement(key: String, placement: MenuTuningModel.Placement) {
            placements[key] = placement
            invalidate()
        }

        private fun pieces(): List<MenuTuningModel.Piece> = MenuTuningModel.piecesOf(tab)

        private fun placementOf(piece: MenuTuningModel.Piece): MenuTuningModel.Placement {
            val list = pieces()
            return MenuTuningModel.placementOf(
                piece.key, placements, list.indexOfFirst { it.key == piece.key }, list.size
            )
        }

        /**
         * The module, drawn at the size the game will draw it.
         *
         * The preview used to draw each piece as a rectangle whose size was guessed
         * (`usableH * 0.045f` and so on) and then multiplied that guess by the user's scale, while
         * the game drew the real view scaled by a separate mechanism. Two independent geometries
         * cannot agree, which is why a module looked one size here and another in game - and why
         * modules disagreed with each other.
         *
         * Now the size is `measured x scale`, the same formula the game applies, drawn through one
         * factor: how much this preview is smaller than the screen. Only everything is smaller,
         * together - never a different shape.
         */
        /**
         * The rectangle of this view that stands for the game screen.
         *
         * The preview is letterboxed to the screen's aspect ratio instead of filling whatever
         * box the dialog gives it. Only then is `position = fraction x (screen - module)` the
         * same fraction in both places: a preview of another shape drew the right X next to the
         * wrong width, which is why the size and the position disagreed with the game.
         */
        private fun screenBox(): RectF {
            val screen = HudModules.screenMetrics(context)
            val sw = screen.widthPixels.toFloat()
            val sh = screen.heightPixels.toFloat()
            if (width <= 0 || height <= 0 || sw <= 0f || sh <= 0f) {
                return RectF(0f, 0f, width.toFloat(), height.toFloat())
            }
            val ratio = minOf(width / sw, height / sh)
            val w = sw * ratio
            val h = sh * ratio
            val left = (width - w) / 2f
            val top = (height - h) / 2f
            return RectF(left, top, left + w, top + h)
        }

        /** How much smaller the preview is than the screen - one factor for both axes. */
        private fun previewScale(): Float {
            val screen = HudModules.screenMetrics(context)
            if (screen.widthPixels <= 0) return 1f
            return screenBox().width() / screen.widthPixels.toFloat()
        }

        /** The Settings "module size" percent; the game multiplies every module by it. */
        private fun globalScale(): Float =
            (AllSettings.hudModuleScale.getValue() / 100f).takeIf { it > 0f } ?: 1f

        /**
         * Where a piece is drawn.
         *
         * A stored placement is a fraction of the *free travel* - the screen minus the module's
         * own size - which is exactly what the game computes in HudModules.position. Using the
         * same convention here is what makes a module land in the same spot in both places.
         */
        private fun bandRect(piece: MenuTuningModel.Piece, placement: MenuTuningModel.Placement): RectF {
            val scale = (placement.scale * globalScale())
                .coerceIn(MenuTuningModel.MIN_SCALE, MenuTuningModel.MAX_SCALE)
            val ratio = previewScale()
            val box = screenBox()
            val widthPx = (moduleWidth(piece) * scale * ratio).coerceAtLeast(8f)
            val heightPx = (moduleHeight(piece) * scale * ratio).coerceAtLeast(8f)
            val left = box.left + placement.x * (box.width() - widthPx)
            val top = box.top + placement.y * (box.height() - heightPx)
            return RectF(left, top, left + widthPx, top + heightPx)
        }

        /**
         * Which piece is under the finger - the drawn box only.
         *
         * The whole preview used to start a drag of the selected piece, so anywhere you put your
         * finger moved it and the box looked like it had no hit area of its own. A small pad keeps
         * a one-line readout grabbable without inventing a hitbox the user cannot see.
         */
        private fun hitTest(x: Float, y: Float): MenuTuningModel.Piece? {
            val box = screenBox()
            if (!box.contains(x, y)) return null
            val pad = 6f * resources.displayMetrics.density
            for (piece in pieces().asReversed()) {
                if (!MenuTuningModel.isVisible(piece.key)) continue
                val rect = bandRect(piece, placementOf(piece))
                rect.inset(-pad, -pad)
                if (rect.contains(x, y)) return piece
            }
            return null
        }

        /**
         * The module's real size in screen pixels, measured from the layout the game inflates.
         *
         * Measured rather than guessed, so editing `hud_module_fps.xml` shows up in the preview
         * without this panel knowing what any module looks like.
         */
        private fun moduleWidth(piece: MenuTuningModel.Piece): Float =
            measured(piece).first.toFloat()

        private fun moduleHeight(piece: MenuTuningModel.Piece): Float =
            measured(piece).second.toFloat()

        /** Measured sizes, cached: inflating a layout on every frame of a drag is not free. */
        private val measureCache = HashMap<String, Pair<Int, Int>>()

        private fun measured(piece: MenuTuningModel.Piece): Pair<Int, Int> =
            measureCache.getOrPut(piece.key) {
                val layoutId = com.endiq.turtlelauncher.utils.anim.HudModules.layoutOf(piece.key)
                if (layoutId == null) {
                    120 to 28
                } else {
                    val view = android.view.LayoutInflater.from(context)
                        .inflate(layoutId, null, false)
                    val spec = android.view.View.MeasureSpec.makeMeasureSpec(
                        0, android.view.View.MeasureSpec.UNSPECIFIED
                    )
                    view.measure(spec, spec)
                    view.measuredWidth to view.measuredHeight
                }
            }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (width == 0 || height == 0) return
            // Faint guides, so a piece can be aimed at without guessing.
            stroke.color = colors.onSurfaceVariantSummary
            stroke.alpha = 26
            for (step in 1..2) {
                val x = width * step / 3f
                val y = height * step / 3f
                canvas.drawLine(x, 0f, x, height.toFloat(), stroke)
                canvas.drawLine(0f, y, width.toFloat(), y, stroke)
            }

            var drawn = 0
            for (piece in pieces()) {
                if (!MenuTuningModel.isVisible(piece.key)) continue
                drawn++
                val placement = placementOf(piece)
                val rect = bandRect(piece, placement)
                val isSelected = piece.key == selected

                fill.color = colors.primary
                fill.alpha = ((if (isSelected) 70 else 30) * placement.alpha).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(rect, 4f * resources.displayMetrics.density, 4f * resources.displayMetrics.density, fill)

                stroke.color = if (isSelected) colors.primary else colors.onSurfaceVariantSummary
                stroke.alpha = if (isSelected) 220 else 90
                canvas.drawRoundRect(rect, 4f * resources.displayMetrics.density, 4f * resources.displayMetrics.density, stroke)

                textPaint.color = colors.onSurface
                textPaint.alpha = (255 * placement.alpha).toInt().coerceIn(40, 255)
                val name = context.getString(piece.labelRes)
                val room = ((rect.width() - 6f) / textPaint.measureText("M")).toInt().coerceAtLeast(1)
                val shown = if (name.length > room) name.take(room.coerceAtLeast(3)) + "…" else name
                canvas.drawText(
                    shown,
                    rect.left + 4f * resources.displayMetrics.density,
                    rect.centerY() + textPaint.textSize / 3f,
                    textPaint
                )
            }
            if (drawn == 0) {
                textPaint.color = colors.onSurfaceVariantSummary
                textPaint.alpha = 200
                val empty = context.getString(R.string.menu_tuning_preview_empty)
                canvas.drawText(
                    empty,
                    (width - textPaint.measureText(empty)) / 2f,
                    height / 2f,
                    textPaint
                )
            }
        }

        // ── Drag and pinch on the piece under the finger ──────────────────────

        private var dragging = false
        /** Set by the scale detector: ACTION_UP arrives after the pinch has already ended. */
        private var pinched = false
        /** The piece the gesture started on; null when the finger missed every piece. */
        private var active: MenuTuningModel.Piece? = null
        private var downX = 0f
        private var downY = 0f
        private var startX = 0f
        private var startY = 0f
        private var startScale = 1f
        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop

        private val scaleDetector = ScaleGestureDetector(context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val piece = active ?: return false
                    val current = placementOf(piece)
                    val next = MenuTuningModel.sanitize(
                        current.copy(scale = (startScale * detector.scaleFactor)
                            .coerceIn(MenuTuningModel.MIN_SCALE, MenuTuningModel.MAX_SCALE))
                    )
                    // Growing a module near an edge would push it outside; the same clamp as a
                    // drag is applied here so a resize can never leave the allowed area either.
                    placements[piece.key] = next.copy(
                        x = next.x.coerceIn(0f, 1f),
                        y = next.y.coerceIn(0f, 1f)
                    )
                    pinched = true
                    invalidate()
                    return true
                }
            })

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (active != null) scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val hit = hitTest(event.x, event.y)
                    active = hit
                    parent?.requestDisallowInterceptTouchEvent(hit != null)
                    if (hit == null) return true
                    if (hit.key != selected) {
                        selected = hit.key
                        onSelected(hit.key)
                    }
                    val current = placementOf(hit)
                    downX = event.x
                    downY = event.y
                    startX = current.x
                    startY = current.y
                    startScale = current.scale
                    dragging = false
                    pinched = false
                }

                MotionEvent.ACTION_POINTER_DOWN -> if (active != null) dragging = true

                MotionEvent.ACTION_MOVE -> {
                    val piece = active ?: return true
                    if (event.pointerCount > 1) return true
                    if (!dragging &&
                        (abs(event.x - downX) > slop || abs(event.y - downY) > slop)
                    ) dragging = true
                    if (!dragging || width == 0 || height == 0) return true
                    val current = placementOf(piece)
                    val box = screenBox()
                    val rect = bandRect(piece, current)
                    // The fraction is of the free travel, not of the whole box: dividing by the
                    // box width made the piece run ahead of the finger and end past the edge.
                    val travelX = (box.width() - rect.width()).coerceAtLeast(1f)
                    val travelY = (box.height() - rect.height()).coerceAtLeast(1f)
                    val next = MenuTuningModel.sanitize(
                        current.copy(
                            x = (startX + (event.x - downX) / travelX).coerceIn(0f, 1f),
                            y = (startY + (event.y - downY) / travelY).coerceIn(0f, 1f)
                        )
                    )
                    placements[piece.key] = next
                    invalidate()
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    val piece = active
                    if (piece != null && (dragging || pinched)) {
                        val final = MenuTuningModel.sanitize(
                            placements[piece.key] ?: placementOf(piece)
                        )
                        placements[piece.key] = final
                        onChanged(piece.key, final)
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    }
                    active = null
                    dragging = false
                }
            }
            return true
        }
    }

    // ── Small builders ───────────────────────────────────────────────────────

    private fun sliderRow(
        context: Context,
        colors: com.endiq.turtlelauncher.ui.miuix.MiuixColorScheme,
        labelText: String,
        min: Float,
        max: Float,
        current: Float,
        format: (Float) -> String,
        onValue: (Float) -> Unit,
        onReleased: () -> Unit
    ): Pair<LinearLayout, MiuixSlider> {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(context, 10), 0, 0)
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            label(context, labelText, colors.onSurface, MiuixTheme.TypeScale.BODY.sizeSp, false),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(
            label(context, format(current), colors.primary, MiuixTheme.TypeScale.CAPTION.sizeSp, true)
        )
        val range = max - min
        val seek = MiuixSlider(context).apply {
            this.max = 100
            progress = (((current - min) / range) * 100f).roundToInt().coerceIn(0, 100)
        }
        // The value label is the second child of the header and is updated in place: recreating
        // the row on every progress step (the first version did) disposed the SeekBar mid-drag,
        // so the thumb jumped back and the slider could not be dragged at all.
        val valueLabel = header.getChildAt(1) as TextView
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                val next = min + range * (progress / 100f)
                valueLabel.text = format(next)
                if (!fromUser) return
                onValue(next)
            }

            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = onReleased()
        })
        row.addView(header)
        row.addView(
            seek,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        return row to seek
    }

    private fun label(
        context: Context,
        value: String,
        color: Int,
        size: Float,
        bold: Boolean
    ): TextView = TextView(context).apply {
        text = value
        setTextColor(color)
        textSize = size
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun action(
        context: Context,
        label: String,
        color: Int,
        run: () -> Unit
    ): TextView = label(context, label, color, MiuixTheme.TypeScale.BODY.sizeSp, true).apply {
        setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8))
        setOnClickListener { run() }
    }

    private fun toast(context: Context, res: Int) {
        android.widget.Toast.makeText(context, res, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
