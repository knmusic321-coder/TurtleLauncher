package com.endiq.turtlelauncher.ui.fragment.settings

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

/** Settings for enabling or disabling the launcher's Liquid Glass surfaces. */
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
        binding.subSettingsBackButton.setOnClickListener {
            ZHTools.onBackPressed(requireActivity())
        }

        SwitchSettingsWrapper(
            requireContext(),
            AllSettings.liquidGlass,
            binding.liquidGlassLayout,
            binding.liquidGlass
        ).setOnCheckedChangeListener { _, _, save ->
            save.onSave()
            NewFeatures.markSeen("liquid_glass")
        }
        NewFeatures.bind(binding.liquidGlassBadge, "liquid_glass")
    }
}
