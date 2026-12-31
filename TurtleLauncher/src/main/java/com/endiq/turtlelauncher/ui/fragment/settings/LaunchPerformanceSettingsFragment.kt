package com.endiq.turtlelauncher.ui.fragment.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.endiq.anim.AnimPlayer
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.SettingsFragmentLaunchPerformanceBinding
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.SwitchSettingsWrapper
import com.endiq.turtlelauncher.utils.ZHTools
import com.endiq.turtlelauncher.utils.anim.TurtleTransitions

/** A focused home for launch-time optimizations that already have safe runtime implementations. */
class LaunchPerformanceSettingsFragment :
    AbstractSettingsFragment(R.layout.settings_fragment_launch_performance, SettingCategory.LAUNCH_PERFORMANCE) {

    companion object {
        const val TAG = "LaunchPerformanceSettingsFragment"
    }

    private lateinit var binding: SettingsFragmentLaunchPerformanceBinding

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = SettingsFragmentLaunchPerformanceBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val context = requireContext()
        binding.subSettingsBackButton.setOnClickListener { ZHTools.onBackPressed(requireActivity()) }

        SwitchSettingsWrapper(context, AllSettings.fastBoot, binding.fastBootLayout, binding.fastBoot)
        SwitchSettingsWrapper(context, AllSettings.verifyManifest, binding.verifyManifestLayout, binding.verifyManifest)
        SwitchSettingsWrapper(context, AllSettings.checkLibraries, binding.checkLibrariesLayout, binding.checkLibraries)
        SwitchSettingsWrapper(context, AllSettings.smartWarmStart, binding.smartWarmStartLayout, binding.smartWarmStart)
        SwitchSettingsWrapper(context, AllSettings.parallelModWarmup, binding.parallelModWarmupLayout, binding.parallelModWarmup)
        SwitchSettingsWrapper(context, AllSettings.showLaunchElapsedOverlay, binding.showLaunchElapsedOverlayLayout, binding.showLaunchElapsedOverlay)
        SwitchSettingsWrapper(context, AllSettings.preloadJavaLibraries, binding.preloadJavaLibrariesLayout, binding.preloadJavaLibraries)
        SwitchSettingsWrapper(context, AllSettings.jitWarmupEnabled, binding.jitWarmupLayout, binding.jitWarmup)
        SwitchSettingsWrapper(context, AllSettings.modScanCacheEnabled, binding.modScanCacheLayout, binding.modScanCache)
        SwitchSettingsWrapper(context, AllSettings.rustModFingerprintEnabled, binding.rustModFingerprintLayout, binding.rustModFingerprint)
    }

    override fun onChange() {
        super.onChange()
        if (!::binding.isInitialized || !isAdded) return
        binding.fastBoot.isChecked = AllSettings.fastBoot.getValue()
        binding.verifyManifest.isChecked = AllSettings.verifyManifest.getValue()
        binding.checkLibraries.isChecked = AllSettings.checkLibraries.getValue()
        binding.smartWarmStart.isChecked = AllSettings.smartWarmStart.getValue()
        binding.parallelModWarmup.isChecked = AllSettings.parallelModWarmup.getValue()
        binding.showLaunchElapsedOverlay.isChecked = AllSettings.showLaunchElapsedOverlay.getValue()
        binding.preloadJavaLibraries.isChecked = AllSettings.preloadJavaLibraries.getValue()
        binding.jitWarmup.isChecked = AllSettings.jitWarmupEnabled.getValue()
        binding.modScanCache.isChecked = AllSettings.modScanCacheEnabled.getValue()
        binding.rustModFingerprint.isChecked = AllSettings.rustModFingerprintEnabled.getValue()
    }

    override fun slideIn(animPlayer: AnimPlayer) {
        animPlayer.apply(AnimPlayer.Entry(binding.root, TurtleTransitions.enter()))
    }
}
