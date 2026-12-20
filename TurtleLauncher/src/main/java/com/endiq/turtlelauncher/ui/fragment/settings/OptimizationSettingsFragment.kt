package com.endiq.turtlelauncher.ui.fragment.settings

import com.endiq.turtlelauncher.utils.anim.MotionGovernor
import com.endiq.turtlelauncher.utils.anim.TurtleTransitions
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.endiq.anim.AnimPlayer
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.SettingsFragmentOptimizationBinding
import com.endiq.turtlelauncher.feature.benchmark.BenchmarkRow
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.SwitchSettingsWrapper
import com.endiq.turtlelauncher.utils.ZHTools


class OptimizationSettingsFragment : AbstractSettingsFragment(R.layout.settings_fragment_optimization, SettingCategory.OPTIMIZATION) {
    companion object {
        const val TAG: String = "OptimizationSettingsFragment"
    }

    private lateinit var binding: SettingsFragmentOptimizationBinding

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = SettingsFragmentOptimizationBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val context = requireContext()
        binding.subSettingsBackButton.setOnClickListener { ZHTools.onBackPressed(requireActivity()) }

        SwitchSettingsWrapper(context, AllSettings.unlimitedFps,
            binding.unlimitedFpsLayout, binding.unlimitedFps)

        SwitchSettingsWrapper(context, AllSettings.lowLatencyRendering,
            binding.lowLatencyRenderingLayout, binding.lowLatencyRendering)

        SwitchSettingsWrapper(context, AllSettings.framePacing,
            binding.framePacingLayout, binding.framePacing)

        SwitchSettingsWrapper(context, AllSettings.framePacingController,
            binding.framePacingControllerLayout, binding.framePacingController)

        SwitchSettingsWrapper(context, AllSettings.frameSkipping,
            binding.frameSkippingLayout, binding.frameSkipping)

        SwitchSettingsWrapper(context, AllSettings.adaptiveFrameTiming,
            binding.adaptiveFrameTimingLayout, binding.adaptiveFrameTiming)

        SwitchSettingsWrapper(context, AllSettings.autoMemoryCleanup,
            binding.autoMemoryCleanupLayout, binding.autoMemoryCleanup)

        // Adaptive motion: when the launcher itself is dropping frames, its own animations
        // get shorter instead of stuttering. Applied immediately - no relaunch needed.
        SwitchSettingsWrapper(context, AllSettings.adaptiveMotion,
            binding.adaptiveMotionLayout, binding.adaptiveMotion)
            .setOnCheckedChangeListener { _, _, save ->
                save.onSave()
                MotionGovernor.refresh()
            }

        // Game Mode API (12+): reads the mode picked in the system game dashboard at launch.
        SwitchSettingsWrapper(context, AllSettings.gameModeApi,
            binding.gameModeApiLayout, binding.gameModeApi)

        SwitchSettingsWrapper(context, AllSettings.rendererShaderCacheEnabled,
            binding.rendererShaderCacheLayout, binding.rendererShaderCache)

        SwitchSettingsWrapper(context, AllSettings.rendererDebugLogging,
            binding.rendererDebugLoggingLayout, binding.rendererDebugLogging)

        // Optimization-scoped benchmark: measures frame-pacing jitter and turns only the
        // toggles on this page - it no longer shares the graphics score or rewrites
        // renderer/resolution settings.
        BenchmarkRow.bind(
            this, BenchmarkRow.Scope.OPTIMIZATION,
            binding.graphicsBenchmarkLayout, binding.graphicsBenchmarkValue
        )
    }

    /**
     * The Optimization benchmark writes these switches directly, so the page has to read
     * them back - otherwise the cards would still show the pre-benchmark state.
     */
    override fun onChange() {
        super.onChange()
        if (!::binding.isInitialized || !isAdded) return
        binding.unlimitedFps.isChecked = AllSettings.unlimitedFps.getValue()
        binding.lowLatencyRendering.isChecked = AllSettings.lowLatencyRendering.getValue()
        binding.framePacing.isChecked = AllSettings.framePacing.getValue()
        binding.framePacingController.isChecked = AllSettings.framePacingController.getValue()
        binding.frameSkipping.isChecked = AllSettings.frameSkipping.getValue()
        binding.adaptiveFrameTiming.isChecked = AllSettings.adaptiveFrameTiming.getValue()
        binding.autoMemoryCleanup.isChecked = AllSettings.autoMemoryCleanup.getValue()
        binding.gameModeApi.isChecked = AllSettings.gameModeApi.getValue()
        binding.adaptiveMotion.isChecked = AllSettings.adaptiveMotion.getValue()
        binding.rendererShaderCache.isChecked = AllSettings.rendererShaderCacheEnabled.getValue()
        binding.rendererDebugLogging.isChecked = AllSettings.rendererDebugLogging.getValue()
    }

    override fun slideIn(animPlayer: AnimPlayer) {
        animPlayer.apply(AnimPlayer.Entry(binding.root, TurtleTransitions.enter()))
    }
}
