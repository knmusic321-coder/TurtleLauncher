package com.endiq.turtlelauncher.ui.fragment.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.SettingsFragmentLiquidGlassBinding
import com.endiq.turtlelauncher.feature.update.NewFeatures
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.setting.unit.IntSettingUnit
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.SwitchSettingsWrapper
import com.endiq.turtlelauncher.utils.ZHTools
import com.endiq.turtlelauncher.utils.anim.LiquidGlass
import java.util.Locale

/** Toggle and tune the shared Liquid Glass renderer using the reference's six controls. */
class LiquidGlassSettingsFragment : AbstractSettingsFragment(
    R.layout.settings_fragment_liquid_glass, SettingCategory.LIQUID_GLASS
) {
    companion object {
        const val TAG: String = "LiquidGlassSettingsFragment"
        private const val SAVE_DELAY_MS = 250L
    }

    private lateinit var binding: SettingsFragmentLiquidGlassBinding
    private data class PendingSave(val seekBar: SeekBar, val setting: IntSettingUnit, val action: Runnable)
    private val pendingSaves = mutableListOf<PendingSave>()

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

        bindSlider(
            AllSettings.liquidGlassBlur,
            binding.liquidGlassBlur,
            binding.liquidGlassBlurValue,
            max = 150,
            formatter = { String.format(Locale.US, "%.1f", it / 10.0) }
        )
        bindSlider(
            AllSettings.liquidGlassSaturation,
            binding.liquidGlassSaturation,
            binding.liquidGlassSaturationValue,
            max = 200,
            formatter = { it.toString() }
        )
        bindSlider(
            AllSettings.liquidGlassRefraction,
            binding.liquidGlassRefraction,
            binding.liquidGlassRefractionValue,
            max = 120,
            formatter = { it.toString() }
        )
        bindSlider(
            AllSettings.liquidGlassCornerRadius,
            binding.liquidGlassCornerRadius,
            binding.liquidGlassCornerRadiusValue,
            max = 120,
            formatter = { it.toString() }
        )
        bindSlider(
            AllSettings.liquidGlassTint,
            binding.liquidGlassTint,
            binding.liquidGlassTintValue,
            max = 50,
            formatter = { String.format(Locale.US, "%.2f", it / 100.0) }
        )
        bindSlider(
            AllSettings.liquidGlassRim,
            binding.liquidGlassRim,
            binding.liquidGlassRimValue,
            max = 100,
            formatter = { String.format(Locale.US, "%.1f", it / 100.0) }
        )
    }

    private fun bindSlider(
        setting: IntSettingUnit,
        seekBar: SeekBar,
        valueView: TextView,
        max: Int,
        formatter: (Int) -> String
    ) {
        seekBar.max = max
        seekBar.progress = setting.getValue().coerceIn(seekBar.min, max)
        valueView.text = formatter(seekBar.progress)

        val save = Runnable {
            setting.put(seekBar.progress).save()
            view?.rootView?.let(LiquidGlass::refresh)
        }
        pendingSaves += PendingSave(seekBar, setting, save)

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                valueView.text = formatter(progress)
                if (fromUser) {
                    seekBar.removeCallbacks(save)
                    seekBar.postDelayed(save, SAVE_DELAY_MS)
                }
            }

            override fun onStartTrackingTouch(bar: SeekBar?) = Unit

            override fun onStopTrackingTouch(bar: SeekBar?) {
                seekBar.removeCallbacks(save)
                save.run()
            }
        })
    }

    override fun onDestroyView() {
        pendingSaves.forEach { pending ->
            pending.seekBar.removeCallbacks(pending.action)
            val currentValue = pending.seekBar.progress
            if (currentValue != pending.setting.getValue()) {
                pending.setting.put(currentValue).save()
            }
        }
        pendingSaves.clear()
        super.onDestroyView()
    }

}
