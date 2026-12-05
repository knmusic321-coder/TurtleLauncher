package com.endiq.turtlelauncher.ui.fragment.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.endiq.anim.AnimPlayer
import com.endiq.anim.animations.Animations
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.SettingsFragmentLauncherBinding
import com.endiq.turtlelauncher.event.single.PageOpacityChangeEvent
import com.endiq.turtlelauncher.feature.network.DualChannelNetwork
import com.endiq.turtlelauncher.feature.update.NewFeatures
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
import com.endiq.turtlelauncher.utils.CleanUpCache.Companion.start
import com.endiq.turtlelauncher.utils.ZHTools
import net.endiq.launcher.LauncherActivity
import org.greenrobot.eventbus.EventBus
import com.endiq.turtlelauncher.utils.anim.TurtleTransitions


class LauncherSettingsFragment() : AbstractSettingsFragment(R.layout.settings_fragment_launcher, SettingCategory.LAUNCHER) {
    companion object {
        const val TAG: String = "LauncherSettingsFragment"
    }

    private lateinit var binding: SettingsFragmentLauncherBinding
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

        // One switch for the whole custom skin. It is read while the process attaches, before a
        // single screen inflates, so recreating the Activity was not enough: the new screens still
        // read the colour scheme the process resolved at startup. Saving it and closing the
        // launcher (the reboot tip's confirm kills the process) is what makes the next start read
        // the new value from the first frame - and flipping the switch is also what clears the
        // row's "NEW" tag, because the user has now seen what it does.
        SwitchSettingsWrapper(
            context,
            AllSettings.customInterface,
            binding.customInterfaceLayout,
            binding.customInterface
        ).apply {
            setRequiresReboot()
            setOnCheckedChangeListener { _, _, save ->
                save.onSave()
                NewFeatures.markSeen("custom_interface")
            }
        }
        NewFeatures.bind(binding.customInterfaceBadge, "custom_interface")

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

        // Frosted glass: applies live, no application restart needed.
        SwitchSettingsWrapper(
            context,
            AllSettings.glassEffect,
            binding.glassEffectLayout,
            binding.glassEffect
        ).setOnCheckedChangeListener { _, _, save ->
            save.onSave()
            EventBus.getDefault().post(
                com.endiq.turtlelauncher.event.value.GlassEffectChangeEvent()
            )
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