package com.endiq.turtlelauncher.ui.fragment.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.SettingsFragmentLayoutTuningBinding
import com.endiq.turtlelauncher.ui.dialog.LayoutTuningDialog
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.BaseSettingsWrapper
import com.endiq.turtlelauncher.utils.ZHTools

/**
 * Settings group 16 - Layout tuning.
 *
 * The home screen and the in-game menu are built from constraint layouts, so the tuning is
 * applied as transforms by LayoutTuning when either screen is refreshed; this page only holds
 * the values and the sheets that edit them.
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

        BaseSettingsWrapper(context, binding.layoutTuningHomeLayout) {
            (activity as? FragmentActivity)?.let { LayoutTuningDialog.showHome(it) }
        }
        BaseSettingsWrapper(context, binding.layoutTuningGameLayout) {
            (activity as? FragmentActivity)?.let { LayoutTuningDialog.showGame(it) }
        }
        BaseSettingsWrapper(context, binding.layoutTuningResetLayout) {
            LayoutTuningDialog.reset()
            binding.layoutTuningValue.text = LayoutTuningDialog.summary(context)
        }
        binding.layoutTuningValue.text = LayoutTuningDialog.summary(context)
    }
}
