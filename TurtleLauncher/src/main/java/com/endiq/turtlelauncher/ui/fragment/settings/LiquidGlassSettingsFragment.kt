package com.endiq.turtlelauncher.ui.fragment.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.SettingsFragmentLiquidGlassBinding
import com.endiq.turtlelauncher.feature.update.NewFeatures
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.SeekBarSettingsWrapper
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.SwitchSettingsWrapper
import com.endiq.turtlelauncher.utils.ZHTools
import com.endiq.turtlelauncher.utils.anim.LiquidGlass

/** Settings for the global frosted-glass switch and its single blur-strength control. */
class LiquidGlassSettingsFragment : AbstractSettingsFragment(
    R.layout.settings_fragment_liquid_glass, SettingCategory.LIQUID_GLASS
) {
    companion object {
        const val TAG: String = "LiquidGlassSettingsFragment"
    }

    private lateinit var binding: SettingsFragmentLiquidGlassBinding
    private val refreshGlassAfterBlurSave = Runnable {
        view?.rootView?.let { LiquidGlass.refresh(it) }
    }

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

        SeekBarSettingsWrapper(
            context,
            AllSettings.liquidGlassBlur,
            binding.liquidGlassBlurLayout,
            binding.liquidGlassBlurTitle,
            binding.liquidGlassBlurSummary,
            binding.liquidGlassBlurValue,
            binding.liquidGlassBlur,
            "%"
        ).setOnSeekBarProgressChangeListener {
            // The wrapper persists after the drag settles; refresh shortly after that save so
            // every page and recycled list row picks up the same blur amount together.
            binding.liquidGlassBlur.removeCallbacks(refreshGlassAfterBlurSave)
            binding.liquidGlassBlur.postDelayed(refreshGlassAfterBlurSave, 450L)
        }
    }

    override fun onDestroyView() {
        if (::binding.isInitialized) binding.liquidGlassBlur.removeCallbacks(refreshGlassAfterBlurSave)
        super.onDestroyView()
    }
}
