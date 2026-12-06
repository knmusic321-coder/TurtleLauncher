package com.endiq.turtlelauncher.ui.fragment.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.SettingsFragmentLiquidGlassBinding
import com.endiq.turtlelauncher.feature.update.NewFeatures
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.ui.dialog.LiquidGlassDialog
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.BaseSettingsWrapper
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.SwitchSettingsWrapper
import com.endiq.turtlelauncher.utils.ZHTools

/**
 * Liquid glass: the WebGL pane from `assets/liquid_glass` and its shader parameters.
 *
 * The switch is read while the process attaches, like the rest of the home chrome, so turning it
 * on or off closes the launcher (the reboot tip's confirm) and the next start builds the page.
 * The parameters are live: the sheet hands them to the running page, so a slider moves the glass
 * without a restart.
 */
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
        ).apply {
            setRequiresReboot()
            setOnCheckedChangeListener { _, _, save ->
                save.onSave()
                NewFeatures.markSeen("liquid_glass")
            }
        }
        NewFeatures.bind(binding.liquidGlassBadge, "liquid_glass")

        BaseSettingsWrapper(context, binding.liquidGlassAdvancedLayout) {
            (activity as? FragmentActivity)?.let { host -> LiquidGlassDialog.show(host) }
        }
        binding.liquidGlassAdvancedValue.text = LiquidGlassDialog.summary(context)

        BaseSettingsWrapper(context, binding.liquidGlassResetLayout) {
            LiquidGlassDialog.reset()
            binding.liquidGlassAdvancedValue.text = LiquidGlassDialog.summary(context)
        }
    }
}
