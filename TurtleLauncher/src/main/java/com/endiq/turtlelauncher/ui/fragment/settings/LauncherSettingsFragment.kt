package com.endiq.turtlelauncher.ui.fragment.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.view.doOnLayout
import com.endiq.anim.AnimPlayer
import com.endiq.anim.animations.Animations
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.SettingsFragmentLauncherBinding
import com.endiq.turtlelauncher.event.single.PageOpacityChangeEvent
import com.endiq.turtlelauncher.feature.network.DualChannelNetwork
import com.endiq.turtlelauncher.feature.update.UpdateUtils
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.ui.dialog.AppearanceDialog
import com.endiq.turtlelauncher.ui.dialog.ThemeStudioDialog
import com.endiq.turtlelauncher.ui.fragment.CustomBackgroundFragment
import com.endiq.turtlelauncher.ui.fragment.FragmentWithAnim
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.BaseSettingsWrapper
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.ListSettingsWrapper
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.SeekBarSettingsWrapper
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.SwitchSettingsWrapper
import com.endiq.turtlelauncher.ui.liquidglass.GlassBackdropSnapshot
import com.endiq.turtlelauncher.ui.liquidglass.GlassPerformanceManager
import com.endiq.turtlelauncher.ui.liquidglass.LiquidGlassSettingsPanel
import com.endiq.turtlelauncher.ui.liquidglass.createPreblurredGlassBitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.endiq.turtlelauncher.utils.CleanUpCache.Companion.start
import com.endiq.turtlelauncher.utils.ZHTools
import net.endiq.launcher.LauncherActivity
import org.greenrobot.eventbus.EventBus
import com.endiq.turtlelauncher.utils.anim.TurtleTransitions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch


class LauncherSettingsFragment() : AbstractSettingsFragment(R.layout.settings_fragment_launcher, SettingCategory.LAUNCHER) {
    companion object {
        const val TAG: String = "LauncherSettingsFragment"
    }

    private lateinit var binding: SettingsFragmentLauncherBinding
    private var glassPerformanceManager: GlassPerformanceManager? = null
    private val glassBackdrop = mutableStateOf<GlassBackdropSnapshot?>(null)
    private var backdropScrollListener: ViewTreeObserver.OnScrollChangedListener? = null
    private var backdropJob: Job? = null
    private var parentFragment: FragmentWithAnim? = null

    constructor(parentFragment: FragmentWithAnim?) : this() {
        this.parentFragment = parentFragment
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = SettingsFragmentLauncherBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val context = requireContext()
        binding.subSettingsBackButton.setOnClickListener { com.endiq.turtlelauncher.utils.ZHTools.onBackPressed(requireActivity()) }

        val glassManager = GlassPerformanceManager(context)
        glassPerformanceManager = glassManager
        glassManager.bindLifecycle(viewLifecycleOwner)
        glassManager.setGlassEnabled(AllSettings.liquidGlassEnabled.getValue())
        binding.liquidGlassPanel.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        binding.liquidGlassPanel.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                LiquidGlassSettingsPanel(
                    manager = glassManager,
                    initiallyEnabled = AllSettings.liquidGlassEnabled.getValue(),
                    backdrop = glassBackdrop.value
                ) { enabled ->
                    AllSettings.liquidGlassEnabled.put(enabled).save()
                }
            }
        }
        val scrollListener = ViewTreeObserver.OnScrollChangedListener { refreshGlassBackdropOffset() }
        backdropScrollListener = scrollListener
        binding.liquidGlassPanel.viewTreeObserver.addOnScrollChangedListener(scrollListener)
        binding.liquidGlassPanel.doOnLayout { captureGlassBackdrop() }

        SwitchSettingsWrapper(
            context,
            AllSettings.checkLibraries,
            binding.checkLibrariesLayout,
            binding.checkLibraries
        )

        SwitchSettingsWrapper(
            context,
            AllSettings.verifyManifest,
            binding.verifyManifestLayout,
            binding.verifyManifest
        )

        SwitchSettingsWrapper(
            context,
            AllSettings.resourceImageCache,
            binding.resourceImageCacheLayout,
            binding.resourceImageCache
        )

        SwitchSettingsWrapper(
            context,
            AllSettings.addFullResourceName,
            binding.addFullResourceNameLayout,
            binding.addFullResourceName
        )

        SwitchSettingsWrapper(
            context,
            AllSettings.aiAssistantEnabled,
            binding.aiAssistantEnabledLayout,
            binding.aiAssistantEnabled
        )

        SwitchSettingsWrapper(
            context,
            AllSettings.aiAssistantHistoryEnabled,
            binding.aiAssistantHistoryEnabledLayout,
            binding.aiAssistantHistoryEnabled
        )

        ListSettingsWrapper(
            context,
            AllSettings.downloadSource,
            binding.downloadSourceLayout,
            binding.downloadSourceTitle,
            binding.downloadSourceValue,
            R.array.download_source_names, R.array.download_source_values
        )

        ListSettingsWrapper(
            context,
            AllSettings.dnsServer,
            binding.dnsServerLayout,
            binding.dnsServerTitle,
            binding.dnsServerValue,
            R.array.dns_server_names, R.array.dns_server_values
        )

        // Dual channel: the switch drives DualChannelNetwork, and the row's value line shows which
        // links are live right now so the feature is not a mystery toggle.
        SwitchSettingsWrapper(
            context,
            AllSettings.dualChannelNetwork,
            binding.dualChannelNetworkLayout,
            binding.dualChannelNetwork
        ).setOnCheckedChangeListener { _, _, save ->
            save.onSave()
            runCatching { binding.dualChannelNetworkValue.text = DualChannelNetwork.describe(context) }
        }
        runCatching { binding.dualChannelNetworkValue.text = DualChannelNetwork.describe(context) }

        SeekBarSettingsWrapper(
            context,
            AllSettings.maxDownloadThreads,
            binding.maxDownloadThreadsLayout,
            binding.maxDownloadThreadsTitle,
            binding.maxDownloadThreadsSummary,
            binding.maxDownloadThreadsValue,
            binding.maxDownloadThreads,
            ""
        )

        // Only the languages the launcher actually has translations for
        // (values-* folders), plus "Follow System Language" first - see
        // res/values/launcher_languages.xml for why this is not the game's
        // ~130-language list anymore.
        ListSettingsWrapper(
            context,
            AllSettings.launcherLanguage,
            binding.launcherLanguageLayout,
            binding.launcherLanguageTitle,
            binding.launcherLanguageValue,
            R.array.launcher_language_names, R.array.launcher_language_values
        ).setOnItemChangedListener {
            // No reboot prompt: LocaleHelper is applied in attachBaseContext, so
            // recreating the activity re-reads the setting and rebuilds every
            // screen in the chosen language right away. Posted so the picker
            // dialog finishes dismissing against the old activity first.
            binding.root.post { activity?.recreate() }
        }

        // Theme studio: packs, accent colour, dark/light and icon treatment in one place. The
        // old three-item light/dark list could not express a palette, so the row now opens the
        // studio and shows the active pack's name instead of "Default".
        BaseSettingsWrapper(
            context,
            binding.launcherThemeLayout
        ) {
            (activity as? androidx.fragment.app.FragmentActivity)?.let { host ->
                ThemeStudioDialog.show(host)
            }
        }
        binding.launcherThemeValue.text = ThemeStudioDialog.currentPackLabel(context)

        // Advanced appearance: corner radius, spacing, type, surfaces, contrast and motion. Its
        // value line names the current rhythm and multipliers so the row is not a mystery door.
        BaseSettingsWrapper(
            context,
            binding.appearanceAdvancedLayout
        ) {
            (activity as? androidx.fragment.app.FragmentActivity)?.let { host ->
                AppearanceDialog.show(host)
            }
        }
        binding.appearanceAdvancedValue.text = AppearanceDialog.summary(context)

        BaseSettingsWrapper(
            context,
            binding.customBackgroundLayout
        ) {
            ZHTools.swapFragmentWithAnim(
                    this,
                    CustomBackgroundFragment::class.java,
                    CustomBackgroundFragment.TAG,
                    null
                )
        }

        SwitchSettingsWrapper(
            context,
            AllSettings.animation,
            binding.animationLayout,
            binding.animation
        )

        SwitchSettingsWrapper(
            context,
            AllSettings.matchedTransition,
            binding.matchedTransitionLayout,
            binding.matchedTransition
        )

        ListSettingsWrapper(
            context,
            AllSettings.animationEnter,
            binding.animationEnterLayout,
            binding.animationEnterTitle,
            binding.animationEnterValue,
            R.array.animation_enter_names, R.array.animation_enter_values
        )

        ListSettingsWrapper(
            context,
            AllSettings.animationExit,
            binding.animationExitLayout,
            binding.animationExitTitle,
            binding.animationExitValue,
            R.array.animation_exit_names, R.array.animation_exit_values
        )

        SeekBarSettingsWrapper(
            context,
            AllSettings.animationSpeed,
            binding.animationSpeedLayout,
            binding.animationSpeedTitle,
            binding.animationSpeedSummary,
            binding.animationSpeedValue,
            binding.animationSpeed,
            "ms"
        )

        SeekBarSettingsWrapper(
            context,
            AllSettings.pageOpacity,
            binding.pageOpacityLayout,
            binding.pageOpacityTitle,
            binding.pageOpacitySummary,
            binding.pageOpacityValue,
            binding.pageOpacity,
            "%"
        ).setOnSeekBarProgressChangeListener {
            EventBus.getDefault().post(PageOpacityChangeEvent(it))
        }

        SwitchSettingsWrapper(
            context,
            AllSettings.enableLogOutput,
            binding.enableLogOutputLayout,
            binding.enableLogOutput
        )

        SwitchSettingsWrapper(
            context,
            AllSettings.quitLauncher,
            binding.quitLauncherLayout,
            binding.quitLauncher
        )

        BaseSettingsWrapper(
            context,
            binding.cleanUpCacheLayout
        ) {
            start(context)
        }

        BaseSettingsWrapper(
            context,
            binding.checkUpdateLayout
        ) {
            UpdateUtils.checkDownloadedPackage(context, force = true, ignore = false)
        }

        SwitchSettingsWrapper(
            context,
            AllSettings.acceptPreReleaseUpdates,
            binding.acceptPreReleaseUpdatesLayout,
            binding.acceptPreReleaseUpdates
        )

        val notificationPermissionRequest = SwitchSettingsWrapper(
            context,
            AllSettings.notificationPermissionRequest,
            binding.notificationPermissionRequestLayout,
            binding.notificationPermissionRequest
        )
        setupNotificationRequestPreference(notificationPermissionRequest)
    }

    private fun captureGlassBackdrop() {
        if (!isAdded || !::binding.isInitialized) return
        val activity = requireActivity()
        val source = activity.findViewById<ImageView>(R.id.background_view) ?: return
        val video = activity.findViewById<View>(R.id.background_video)
        // SurfaceView/texture video frames cannot be reliably read through View.draw().
        if (video?.visibility == View.VISIBLE && video.alpha > 0.05f) return
        if (source.drawable == null || source.width <= 0 || source.height <= 0) return

        val scale = (1280f / maxOf(source.width, source.height)).coerceAtMost(1f)
        val bitmapWidth = (source.width * scale).toInt().coerceAtLeast(1)
        val bitmapHeight = (source.height * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(bitmapWidth / source.width.toFloat(), bitmapHeight / source.height.toFloat())
        source.draw(canvas)

        val snapshot = GlassBackdropSnapshot(
            bitmap = bitmap,
            rootSizePx = IntSize(source.width, source.height),
            frameId = System.nanoTime(),
            rootOffsetPx = backdropOffset(source)
        )
        glassBackdrop.value = snapshot
        backdropJob?.cancel()
        backdropJob = CoroutineScope(Dispatchers.Main.immediate).launch {
            val softened = runCatching {
                createPreblurredGlassBitmap(bitmap.asImageBitmap()).asAndroidBitmap()
            }.getOrNull()
            if (isAdded && glassBackdrop.value?.frameId == snapshot.frameId && softened != null) {
                glassBackdrop.value = glassBackdrop.value?.copy(lowQualityBitmap = softened)
            }
        }
    }

    private fun refreshGlassBackdropOffset() {
        val current = glassBackdrop.value ?: return
        val source = activity?.findViewById<ImageView>(R.id.background_view) ?: return
        val nextOffset = backdropOffset(source)
        if (current.rootOffsetPx != nextOffset) {
            glassBackdrop.value = current.copy(rootOffsetPx = nextOffset)
        }
    }

    private fun backdropOffset(source: View): IntOffset {
        val sourceLocation = IntArray(2)
        val hostLocation = IntArray(2)
        source.getLocationOnScreen(sourceLocation)
        binding.liquidGlassPanel.getLocationOnScreen(hostLocation)
        return IntOffset(hostLocation[0] - sourceLocation[0], hostLocation[1] - sourceLocation[1])
    }

    override fun onDestroyView() {
        backdropScrollListener?.let { listener ->
            val observer = binding.liquidGlassPanel.viewTreeObserver
            if (observer.isAlive) observer.removeOnScrollChangedListener(listener)
        }
        backdropScrollListener = null
        backdropJob?.cancel()
        backdropJob = null
        glassPerformanceManager?.close()
        glassPerformanceManager = null
        glassBackdrop.value?.bitmap?.recycle()
        glassBackdrop.value?.lowQualityBitmap?.recycle()
        glassBackdrop.value = null
        super.onDestroyView()
    }

    override fun slideIn(animPlayer: AnimPlayer) {
        animPlayer.apply(AnimPlayer.Entry(binding.root, TurtleTransitions.enter()))
    }

    private fun setupNotificationRequestPreference(notificationPermissionRequest: SwitchSettingsWrapper) {
        val activity = requireActivity()
        if (activity is LauncherActivity) {
            if (ZHTools.checkForNotificationPermission()) notificationPermissionRequest.setGone()
            notificationPermissionRequest.switchView.setOnCheckedChangeListener { _, _ ->
                activity.askForNotificationPermission {
                    notificationPermissionRequest.mainView.visibility = View.GONE
                }
            }
        } else {
            notificationPermissionRequest.mainView.visibility = View.GONE
        }
    }
}