package com.endiq.turtlelauncher.ui.fragment.settings

import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.SettingsFragmentLiquidGlassBinding
import com.endiq.turtlelauncher.feature.update.NewFeatures
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.SwitchSettingsWrapper
import com.endiq.turtlelauncher.utils.ZHTools
import com.endiq.turtlelauncher.utils.anim.LiquidGlass

/** Controls the native shared glass treatment and its opt-in Android 13+ GPU path. */
class LiquidGlassSettingsFragment : AbstractSettingsFragment(
    R.layout.settings_fragment_liquid_glass, SettingCategory.LIQUID_GLASS
) {
    companion object {
        const val TAG: String = "LiquidGlassSettingsFragment"
    }

    private lateinit var binding: SettingsFragmentLiquidGlassBinding

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = SettingsFragmentLiquidGlassBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val context = requireContext()
        binding.subSettingsBackButton.setOnClickListener {
            ZHTools.onBackPressed(requireActivity())
        }

        SwitchSettingsWrapper(
            context,
            AllSettings.liquidGlass,
            binding.liquidGlassLayout,
            binding.liquidGlass
        ).setOnCheckedChangeListener { _, _, save ->
            save.onSave()
            NewFeatures.markSeen("liquid_glass")
            LiquidGlass.refresh(requireActivity().window.decorView)
        }
        NewFeatures.bind(binding.liquidGlassBadge, "liquid_glass")

        SwitchSettingsWrapper(
            context,
            AllSettings.liquidGlassGpu,
            binding.liquidGlassGpuLayout,
            binding.liquidGlassGpu
        ).setOnCheckedChangeListener { _, _, save ->
            save.onSave()
            LiquidGlass.refresh(requireActivity().window.decorView)
        }

        if (Build.VERSION.SDK_INT < 33) {
            binding.liquidGlassGpu.isEnabled = false
            binding.liquidGlassGpuLayout.isEnabled = false
            binding.liquidGlassGpuLayout.isClickable = false
            binding.liquidGlassGpuLayout.alpha = 0.48f
            binding.liquidGlassGpuSummary.setText(R.string.setting_liquid_glass_gpu_requires_api33)
        } else {
            binding.liquidGlassGpuSummary.setText(R.string.setting_liquid_glass_gpu_desc)
        }
    }
}
