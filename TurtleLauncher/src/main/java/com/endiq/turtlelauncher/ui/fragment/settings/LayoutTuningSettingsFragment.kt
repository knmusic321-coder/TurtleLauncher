package com.endiq.turtlelauncher.ui.fragment.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.SettingsFragmentLayoutTuningBinding
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.BaseSettingsWrapper
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.SwitchSettingsWrapper
import com.endiq.turtlelauncher.utils.ZHTools
import com.endiq.turtlelauncher.utils.anim.LayoutTuning

/**
 * Settings group 16 - Layout tuning.
 *
 * The first row is the master switch: off stops the editor and the hold-to-tune listener, so
 * the layout is locked. The other rows hand over to [LayoutTuning]: the home screen is arranged
 * on the screen itself, and the in-game menu opens the tuning panel right here - that panel reads
 * the stored values, so no game has to be started to use it.
 */
class LayoutTuningSettingsFragment : AbstractSettingsFragment(
    R.layout.settings_fragment_layout_tuning, SettingCategory.LAYOUT_TUNING
) {
    companion object {
        const val TAG: String = "LayoutTuningSettingsFragment"
    }

    private lateinit var binding: SettingsFragmentLayoutTuningBinding

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = SettingsFragmentLayoutTuningBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val context = requireContext()
        binding.subSettingsBackButton.setOnClickListener {
            ZHTools.onBackPressed(requireActivity())
        }

        SwitchSettingsWrapper(
            context,
            AllSettings.directLayoutEditing,
            binding.layoutTuningEnableLayout,
            binding.layoutTuningEnableSwitch
        ).setOnCheckedChangeListener { _, isChecked, listener ->
            listener.onSave()
            if (!isChecked) LayoutTuning.stop()
        }
        BaseSettingsWrapper(context, binding.layoutTuningHomeLayout) {
            (activity as? FragmentActivity)?.let { LayoutTuning.requestHome(it) }
        }
        BaseSettingsWrapper(context, binding.layoutTuningGameLayout) {
            LayoutTuning.openGameMenu(requireActivity())
        }
        BaseSettingsWrapper(context, binding.layoutTuningResetLayout) {
            LayoutTuning.reset(context)
            binding.layoutTuningValue.text = LayoutTuning.summary(context)
        }
        binding.layoutTuningValue.text = LayoutTuning.summary(context)
    }
}
