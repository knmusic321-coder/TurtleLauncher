package com.endiq.turtlelauncher.utils.anim

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.fragment.app.FragmentActivity
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.feature.background.BackgroundManager
import com.endiq.turtlelauncher.feature.background.BackgroundType
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.utils.image.ImageUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Liquid glass, drawn by the WebGL library in `assets/liquid_glass`.
 *
 * The library (dashersw/liquid-glass-js, MIT) is a set of plain scripts: a `Container` is a
 * canvas whose shader samples the page behind it and refracts the pixels near its edges, adds
 * the rim light, the corner boost and the ripple. That is what the native pane cannot do - it
 * can only paint a gradient.
 *
 * The page therefore owns one full-screen [WebView] that paints the wallpaper and one pane per
 * launcher surface. It is inserted between the wallpaper and the launcher's screens, so the
 * cards, the buttons and every touch stay native and on top; the page only shows through the
 * translucent surfaces and around their edges.
 *
 * It is attached only when Settings -> Liquid glass is on and no background *video* is
 * playing: a clip is a TextureView the page cannot sample, so a video keeps the native panes
 * instead of being covered by a still wallpaper.
 */
object LiquidGlassWeb {
    private const val PAGE = "file:///android_asset/liquid_glass/launcher.html"
    private const val WALLPAPER_WIDTH = 720

    /** Surfaces that get a pane, with the corner radius the native glass uses (in dp). */
    private val PANES: Map<Int, Float> = linkedMapOf(
        R.id.play_layout to 24f,
        R.id.home_top_bar to 32f,
        R.id.quick_actions_rail to 27f,
        R.id.version to 14f,
        R.id.manager_profile_button to 14f,
        R.id.play_button to 27f
    )

    private var web: WebView? = null
    private var host: ConstraintLayout? = null
    private var wallpaperView: ImageView? = null
    private var pageLoaded = false
    /** The scene already drawn: a resume with the same wallpaper and layout re-sends nothing. */
    private var lastScene: String? = null
    /** Wallpaper not decoded yet: the scene is retried for a few seconds, then left alone. */
    private var sceneAttempts = 0

    /**
     * Applies the current setting to [root]: attaches the page, refreshes it, or removes it.
     * Called from LauncherActivity right after the wallpaper is loaded and on resume, so
     * flipping the switch or changing a shader value shows up without a restart.
     */
    @JvmStatic
    fun apply(activity: FragmentActivity?, root: ConstraintLayout?, wallpaper: ImageView?) {
        if (activity == null || root == null) return
        val on = AllSettings.liquidGlass.getValue() &&
            !BackgroundManager.hasBackgroundVideo(BackgroundType.MAIN_MENU)
        if (!on) {
            detach()
            return
        }
        if (web == null) attach(activity, root, wallpaper) else sendScene()
    }

    /** Sends the current parameters to the page without rebuilding the panes. */
    @JvmStatic
    fun refreshParams() {
        val page = web ?: return
        val call = "window.launcherGlass.controls(" + JSONObject.quote(paramsJson()) + ")"
        runCatching { page.evaluateJavascript(call, null) }
    }

    /** Drops the page and gives the wallpaper back to the launcher. */
    @JvmStatic
    fun detach() {
        val page = web
        val paper = wallpaperView
        web = null
        pageLoaded = false
        if (page != null) {
            runCatching { (page.parent as? ViewGroup)?.removeView(page) }
            runCatching { page.destroy() }
        }
        paper?.let { it.visibility = View.VISIBLE }
        host = null
        wallpaperView = null
        lastScene = null
        sceneAttempts = 0
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun attach(activity: FragmentActivity, root: ConstraintLayout, wallpaper: ImageView?) {
        val page = runCatching { WebView(activity) }.getOrNull() ?: return
        web = page
        host = root
        wallpaperView = wallpaper
        pageLoaded = false
        lastScene = null
        sceneAttempts = 0

        page.setBackgroundColor(Color.TRANSPARENT)
        page.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        page.isVerticalScrollBarEnabled = false
        page.isHorizontalScrollBarEnabled = false
        page.isClickable = false
        page.isFocusable = false
        // The page sits under the launcher's screens: it must never take a tap from them.
        page.setOnTouchListener { _, _ -> true }
        page.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
        }
        page.addJavascriptInterface(Bridge { onPageReady() }, "launcherGlassBridge")
        page.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                pageLoaded = true
                sendScene()
            }
        }

        val params = ConstraintLayout.LayoutParams(0, 0)
        params.startToStart = ConstraintLayout.LayoutParams.PARENT_ID
        params.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
        params.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
        params.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID

        val veil = root.findViewById<View>(R.id.glass_veil)
        val index = if (veil == null) root.childCount else root.indexOfChild(veil) + 1
        root.addView(page, index.coerceIn(0, root.childCount), params)

        runCatching { page.loadUrl(PAGE) }
    }

    /**
     * Hands the page the wallpaper and the rectangle of every pane.
     *
     * The native wallpaper stays visible (and the page transparent) until the page reports
     * that its own copy is drawn, so a slow first frame never leaves an empty screen; and it
     * comes back while a new scene is prepared, so a new wallpaper is not drawn old.
     */
    private fun sendScene() {
        val page = web ?: return
        val root = host ?: return
        if (!pageLoaded) return
        root.post {
            if (web !== page) return@post
            val paper = wallpaperView ?: return@post
            val bitmap = ImageUtils.getBitmapFromImageView(paper)
            if (bitmap == null) {
                // Glide loads the wallpaper asynchronously with a cross-fade, so the first
                // attempt usually runs before the drawable exists. Keep asking for a few
                // seconds instead of leaving the native panes up until the next resume.
                if (sceneAttempts++ < 20) {
                    root.postDelayed({ if (web === page) sendScene() }, 250L)
                }
                return@post
            }
            sceneAttempts = 0

            val panels = panelsJson(root)
            val scene = System.identityHashCode(bitmap).toString() + "|" + panels
            if (scene == lastScene) return@post

            paper.visibility = View.VISIBLE
            page.alpha = 0f

            Thread {
                val encoded = encode(bitmap) ?: return@Thread
                page.post {
                    if (web !== page) return@post
                    lastScene = scene
                    val call = "window.launcherGlass.ready(" +
                        JSONObject.quote(payload(encoded, panels)) + ")"
                    runCatching { page.evaluateJavascript(call, null) }
                }
            }.start()
        }
    }

    /**
     * Every pane in CSS pixels. The page uses one CSS pixel per dp (viewport
     * `initial-scale=1`), so the window coordinates are divided by the display density,
     * while the radius is already in dp.
     */
    private fun panelsJson(root: ConstraintLayout): String {
        val density = root.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
        val origin = IntArray(2).also { root.getLocationInWindow(it) }
        val panels = JSONArray()
        PANES.forEach { (id, radius) ->
            val surface = root.findViewById<View>(id) ?: return@forEach
            if (surface.visibility != View.VISIBLE) return@forEach
            if (surface.width <= 0 || surface.height <= 0) return@forEach
            val location = IntArray(2).also { surface.getLocationInWindow(it) }
            panels.put(
                JSONObject()
                    .put("x", (location[0] - origin[0]) / density.toDouble())
                    .put("y", (location[1] - origin[1]) / density.toDouble())
                    .put("w", surface.width / density.toDouble())
                    .put("h", surface.height / density.toDouble())
                    .put("r", radius.toDouble())
            )
        }
        return panels.toString()
    }

    private fun payload(wallpaperData: String, panels: String): String = JSONObject()
        .put("wallpaper", wallpaperData)
        .put("panels", JSONArray(panels))
        .put("params", JSONObject(paramsJson()))
        .toString()

    /** The parameters of Settings -> Liquid glass, as the shader reads them. */
    @JvmStatic
    fun paramsJson(): String = JSONObject()
        .put("edgeIntensity", AllSettings.liquidGlassEdgeIntensity.getValue().toDouble())
        .put("rimIntensity", AllSettings.liquidGlassRimIntensity.getValue().toDouble())
        .put("baseIntensity", AllSettings.liquidGlassBaseIntensity.getValue().toDouble())
        .put("edgeDistance", AllSettings.liquidGlassEdgeDistance.getValue().toDouble())
        .put("rimDistance", AllSettings.liquidGlassRimDistance.getValue().toDouble())
        .put("baseDistance", AllSettings.liquidGlassBaseDistance.getValue().toDouble())
        .put("cornerBoost", AllSettings.liquidGlassCornerBoost.getValue().toDouble())
        .put("rippleEffect", AllSettings.liquidGlassRipple.getValue().toDouble())
        .put("blurRadius", AllSettings.liquidGlassBlurRadius.getValue().toDouble())
        .put("tintOpacity", AllSettings.liquidGlassTintOpacity.getValue().toDouble())
        .toString()

    /** Shrinks the wallpaper so the pane can sample it: the page only refracts it anyway. */
    private fun encode(bitmap: Bitmap): String? = runCatching {
        val scale = (WALLPAPER_WIDTH.toFloat() / bitmap.width).coerceAtMost(1f)
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
        val stream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, stream)
        "data:image/jpeg;base64," + Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()

    /** The page signals that the wallpaper and every pane are on screen. */
    private fun onPageReady() {
        val paper = wallpaperView ?: return
        if (web == null) return
        paper.post {
            val page = web ?: return@post
            if (pageLoaded) {
                // The page paints the same wallpaper underneath the panes; hide the native one
                // so the picture is not drawn twice.
                paper.visibility = View.GONE
                page.alpha = 1f
            }
        }
    }

    private class Bridge(private val ready: () -> Unit) {
        @JavascriptInterface
        fun onReady() = ready()
    }
}
