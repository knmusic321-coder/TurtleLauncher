package com.endiq.turtlelauncher.ui.fragment.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.SettingsFragmentLayoutTuningBinding
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.BaseSettingsWrapper
import com.endiq.turtlelauncher.utils.ZHTools
import com.endiq.turtlelauncher.utils.anim.LayoutTuning

/**
 * Settings group 16 - Layout tuning.
 *
 * There are no sliders here: the layout is arranged on the screen itself. Both rows hand over to
 * [LayoutTuning], which binds drag / pinch / hold-to-hide to the live views, and this page only
 * explains that and keeps the reset.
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
            (activity as? FragmentActivity)?.let { LayoutTuning.requestHome(it) }
        }
        BaseSettingsWrapper(context, binding.layoutTuningGameLayout) {
            (activity as? FragmentActivity)?.let { LayoutTuning.requestGame(it) }
        }
        BaseSettingsWrapper(context, binding.layoutTuningResetLayout) {
            LayoutTuning.reset(context)
            binding.layoutTuningValue.text = LayoutTuning.summary(context)
        }
        binding.layoutTuningValue.text = LayoutTuning.summary(context)
    }
}
