package com.endiq.turtlelauncher.ui.fragment.settings

import com.endiq.turtlelauncher.utils.anim.TurtleTransitions
import android.content.res.Configuration
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.widget.Toast
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.ActivityResultLauncher
import com.endiq.anim.AnimPlayer
import com.endiq.anim.animations.Animations
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.SettingsFragmentVideoBinding
import com.endiq.turtlelauncher.event.single.LauncherIgnoreNotchEvent
import com.endiq.turtlelauncher.feature.log.Logging
import com.endiq.turtlelauncher.plugins.driver.DriverPluginManager
import com.endiq.turtlelauncher.plugins.renderer.RendererPluginManager
import com.endiq.turtlelauncher.renderer.Renderers
import com.endiq.turtlelauncher.renderer.renderers.HolyGL4ESRenderer
import com.endiq.turtlelauncher.renderer.renderers.MobileGluesRenderer
import com.endiq.turtlelauncher.renderer.renderers.ZinkRenderer
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.setting.AllStaticSettings
import com.endiq.turtlelauncher.task.Task
import com.endiq.turtlelauncher.task.TaskExecutors
import com.endiq.turtlelauncher.ui.dialog.LocalRendererPluginDialog
import com.endiq.turtlelauncher.ui.dialog.TipDialog
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.BaseSettingsWrapper
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.ListSettingsWrapper
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.SeekBarSettingsWrapper
import com.endiq.turtlelauncher.ui.fragment.settings.wrapper.SwitchSettingsWrapper
import com.endiq.turtlelauncher.utils.ZHTools
import com.endiq.turtlelauncher.utils.file.FileTools
import com.endiq.turtlelauncher.utils.path.PathManager
import com.endiq.turtlelauncher.utils.path.UrlManager
import net.endiq.launcher.Tools
import net.endiq.launcher.contracts.OpenDocumentWithExtension
import org.apache.commons.io.FileUtils
import org.greenrobot.eventbus.EventBus
import java.io.File

class VideoSettingsFragment : AbstractSettingsFragment(R.layout.settings_fragment_video, SettingCategory.VIDEO) {
    private lateinit var binding: SettingsFragmentVideoBinding
    private lateinit var openDocumentLauncher: ActivityResultLauncher<Any>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openDocumentLauncher = registerForActivityResult(OpenDocumentWithExtension("zip", true)) { uris: List<Uri>? ->
            uris?.let { uriList ->
                val dialog = ZHTools.showTaskRunningDialog(requireActivity())
                Task.runTask {
                    val pluginFiles = mutableListOf<File>()
                    uriList.forEach { uri ->
                        val file = FileTools.copyFileInBackground(requireActivity(), uri, PathManager.DIR_CACHE.absolutePath)
                        pluginFiles.add(file)
                    }
                    pluginFiles.takeIf { it.isNotEmpty() }
                }.beforeStart(TaskExecutors.getAndroidUI()) {
                    dialog.show()
                }.ended { pluginFiles ->
                    pluginFiles?.let { files ->
                        var importedAny = false
                        files.forEach { pluginFile ->
                            val info = if (RendererPluginManager.importLocalRendererPlugin(pluginFile)) {
                                importedAny = true
                                "The renderer plugin has been successfully imported!"
                            } else {
                                "The renderer plugin import failed!"
                            }
                            Logging.i("VideoSettings", info)
                            FileUtils.deleteQuietly(pluginFile)
                        }
                        TaskExecutors.runInUIThread {
                            if (importedAny) {
                                runCatching {
                                    com.endiq.turtlelauncher.plugins.PluginLoader.loadAllPlugins(
                                        requireContext().applicationContext, force = true
                                    )
                                }.onFailure { e ->
                                    Logging.e("VideoSettings", "Plugin re-scan after import failed", e)
                                }
                                TipDialog.Builder(requireActivity())
                                    .setTitle(R.string.generic_tip)
                                    .setMessage(R.string.setting_renderer_local_import_restart)
                                    .showDialog()
                            } else {
                                TipDialog.Builder(requireActivity())
                                    .setTitle(R.string.generic_tip)
                                    .setMessage(R.string.setting_renderer_local_import_failed)
                                    .showDialog()
                            }
                        }
                    }
                }.onThrowable { e ->
                    Tools.showErrorRemote(e)
                }.finallyTask(TaskExecutors.getAndroidUI()) {
                    dialog.dismiss()
                }.execute()
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = SettingsFragmentVideoBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val context = requireActivity()
        binding.subSettingsBackButton.setOnClickListener { com.endiq.turtlelauncher.utils.ZHTools.onBackPressed(requireActivity()) }

        binding.mobilegluesSettings.setOnClickListener {
            com.endiq.turtlelauncher.renderer.mobileglues.MobileGluesSettings.show(context)
        }
        // ── Renderer & Driver ─────────────────────────────────────────────────
        val compatibleRenderers = Renderers.getCompatibleRenderers(context)
        val renderers = compatibleRenderers.first
        val rendererInstances = compatibleRenderers.second
        ListSettingsWrapper(
            context, AllSettings.renderer,
            binding.rendererLayout, binding.rendererTitle, binding.rendererValue,
            renderers.rendererNames.toTypedArray(),
            renderers.rendererIdentifier.toTypedArray()
        )
        binding.rendererDownload.setOnClickListener { ZHTools.openLink(context, UrlManager.URL_FCL_RENDERER_PLUGIN) }
        binding.rendererManagerButton.setOnClickListener {
            ZHTools.swapFragmentWithAnim(this, com.endiq.turtlelauncher.ui.fragment.settings.RendererManagerFragment::class.java, com.endiq.turtlelauncher.ui.fragment.settings.RendererManagerFragment.TAG, null)
        }

        val openglRendererId = rendererInstances.find { it.getRendererId() == MobileGluesRenderer.ID }?.getUniqueIdentifier()
            ?: rendererInstances.find { it.getRendererId() == HolyGL4ESRenderer.ID }?.getUniqueIdentifier()
        val vulkanRendererId = rendererInstances.find { it.getRendererId() == ZinkRenderer.ID }?.getUniqueIdentifier()
        fun applyBackend(rendererId: String?) {
            if (rendererId == null) return
            AllSettings.renderer.put(rendererId).save()
            val index = renderers.rendererIdentifier.indexOf(rendererId)
            if (index >= 0) binding.rendererValue.text = renderers.rendererNames[index]
        }
        val currentRendererId = AllSettings.renderer.getValue()
        AllSettings.preferOpenGLBackend.put(currentRendererId != vulkanRendererId).save()
        SwitchSettingsWrapper(context, AllSettings.preferOpenGLBackend, binding.graphicsBackendLayout, binding.graphicsBackendSwitch)
            .setOnCheckedChangeListener { _, isChecked, listener ->
                listener.onSave()
                applyBackend(if (isChecked) openglRendererId else vulkanRendererId)
            }
        if (vulkanRendererId == null) {
            // Device has no Vulkan support at all - disable the switch rather than letting
            // the user toggle to a backend that isn't actually available.
            binding.graphicsBackendSwitch.isEnabled = false
            binding.graphicsBackendLayout.alpha = 0.5f
        }

        BaseSettingsWrapper(context, binding.rendererLocalImportLayout) {
            openDocumentLauncher.launch("zip")
        }
        binding.rendererLocalImportManage.setOnClickListener {
            if (RendererPluginManager.getAllLocalRendererList().isNotEmpty()) {
                LocalRendererPluginDialog(requireActivity()).show()
            }
        }

        val driverNames = DriverPluginManager.getDriverNameList().toTypedArray()
        ListSettingsWrapper(
            context, AllSettings.driver,
            binding.driverLayout, binding.driverTitle, binding.driverValue,
            driverNames, driverNames
        )
        binding.driverDownload.setOnClickListener { ZHTools.openLink(context, UrlManager.URL_FCL_DRIVER_PLUGIN) }

        // Benchmark lives next to the renderer and driver choice it is meant to evaluate.
        // Its scope is graphics only: it never touches phone or optimization settings.
        com.endiq.turtlelauncher.feature.benchmark.BenchmarkRow.bind(
            this,
            com.endiq.turtlelauncher.feature.benchmark.BenchmarkRow.Scope.GRAPHICS,
            binding.graphicsBenchmarkLayout,
            binding.graphicsBenchmarkValue
        )

        // ── Notch ─────────────────────────────────────────────────────────────
        val ignoreNotch = SwitchSettingsWrapper(
            context, AllSettings.ignoreNotch,
            binding.ignoreNotchLayout, binding.ignoreNotch
        )
        val ignoreNotchLauncher = SwitchSettingsWrapper(
            context, AllSettings.ignoreNotchLauncher,
            binding.ignoreNotchLauncherLayout, binding.ignoreNotchLauncher
        ).setOnCheckedChangeListener { _, _, listener ->
            listener.onSave()
            EventBus.getDefault().post(LauncherIgnoreNotchEvent())
        }
        if (!(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && AllStaticSettings.notchSize > 0)) {
            ignoreNotch.setGone()
            ignoreNotchLauncher.setGone()
        }

        // ── Resolution ────────────────────────────────────────────────────────
        SeekBarSettingsWrapper(
            context, AllSettings.resolutionRatio,
            binding.resolutionRatioLayout,
            binding.resolutionRatioTitle, binding.resolutionRatioSummary,
            binding.resolutionRatioValue, binding.resolutionRatio, "%"
        ).setOnSeekBarProgressChangeListener { progress ->
            changeResolutionRatioPreview(progress)
        }

        // TurtleLauncher v10: quick resolution presets + auto-detect
        fun applyResolutionPreset(percent: Int) {
            AllSettings.resolutionRatio.put(percent).save()
            binding.resolutionRatio.progress = percent
            changeResolutionRatioPreview(percent)
        }
        binding.resolutionPreset100.setOnClickListener { applyResolutionPreset(100) }
        binding.resolutionPreset75.setOnClickListener { applyResolutionPreset(75) }
        binding.resolutionPreset50.setOnClickListener { applyResolutionPreset(50) }
        binding.resolutionAutoDetectButton.setOnClickListener {
            com.endiq.turtlelauncher.launch.AutoSettingsOptimizer.apply(context)
            binding.resolutionRatio.progress = AllSettings.resolutionRatio.getValue()
            changeResolutionRatioPreview(AllSettings.resolutionRatio.getValue())
            Toast.makeText(context, getString(R.string.setting_resolution_auto_detect), Toast.LENGTH_SHORT).show()
        }

        // ── Video Switches ────────────────────────────────────────────────────
        SwitchSettingsWrapper(context, AllSettings.sustainedPerformance,
            binding.sustainedPerformanceLayout, binding.sustainedPerformance)

        SwitchSettingsWrapper(context, AllSettings.alternateSurface,
            binding.alternateSurfaceLayout, binding.alternateSurface)
        com.endiq.turtlelauncher.utils.WarningTooltip.attach(
            binding.alternateSurfaceWarning, getString(R.string.setting_warning_surface_view))

        SwitchSettingsWrapper(context, AllSettings.forceVsync,
            binding.forceVsyncLayout, binding.forceVsync)

        SwitchSettingsWrapper(context, AllSettings.vsyncInZink,
            binding.vsyncInZinkLayout, binding.vsyncInZink)

        SwitchSettingsWrapper(context, AllSettings.adaptiveVsync,
            binding.adaptiveVsyncLayout, binding.adaptiveVsync)

        SwitchSettingsWrapper(context, AllSettings.lowLatencyFrontBuffer,
            binding.lowLatencyFrontBufferLayout, binding.lowLatencyFrontBuffer)

        val zinkPreferSystemDriver = SwitchSettingsWrapper(
            context, AllSettings.zinkPreferSystemDriver,
            binding.zinkPreferSystemDriverLayout, binding.zinkPreferSystemDriver
        )
        if (!Tools.checkVulkanSupport(context.packageManager)) {
            zinkPreferSystemDriver.setGone()
        } else {
            zinkPreferSystemDriver.setOnCheckedChangeListener { buttonView, isChecked, listener ->
                if (isChecked && ZHTools.isAdrenoGPU()) {
                    TipDialog.Builder(requireActivity())
                        .setTitle(R.string.generic_warning)
                        .setMessage(R.string.setting_zink_driver_adreno)
                        .setWarning()
                        .setCancelable(false)
                        .setConfirmClickListener { listener.onSave() }
                        .setCancelClickListener { buttonView.isChecked = false }
                        .showDialog()
                } else {
                    listener.onSave()
                }
            }
        }

        // ── Dynamic Resolution Scaling + Thermal Throttle Detector ───────────
        SwitchSettingsWrapper(context, AllSettings.dynamicResolutionScaling,
            binding.dynamicResolutionScalingLayout, binding.dynamicResolutionScaling)
            .setOnCheckedChangeListener { _, _, save ->
                save.onSave()
                updateGpuSettingsVisibility()
            }
        ListSettingsWrapper(
            context, AllSettings.dynamicResolutionTargetFps,
            binding.dynamicResolutionTargetFpsLayout, binding.dynamicResolutionTargetFpsTitle,
            binding.dynamicResolutionTargetFpsValue,
            R.array.drs_target_fps_names, R.array.drs_target_fps_values
        )
        SwitchSettingsWrapper(context, AllSettings.thermalThrottleDetector,
            binding.thermalThrottleDetectorLayout, binding.thermalThrottleDetector)

        // ── GPU settings (adapts to this device's GPU and renderer) ──────────
        bindGpuSettings(context)

        // ── Auto Settings Optimizer ──────────────────────────────────────────
        SwitchSettingsWrapper(context, AllSettings.autoSettingsOptimizer,
            binding.autoSettingsOptimizerLayout, binding.autoSettingsOptimizer)

        changeResolutionRatioPreview(AllSettings.resolutionRatio.getValue())
        computeVisibility()
    }

    private fun bindGpuSettings(context: android.content.Context) {
        val gpuName = com.endiq.turtlelauncher.launch.AutoSettingsOptimizer.detectGpu()
        val family = com.endiq.turtlelauncher.launch.GraphicsTuning.gpuFamily(gpuName)
        val label = when (family) {
            com.endiq.turtlelauncher.launch.GraphicsTuning.GpuFamily.ADRENO -> "Adreno"
            com.endiq.turtlelauncher.launch.GraphicsTuning.GpuFamily.MALI -> "Mali"
            com.endiq.turtlelauncher.launch.GraphicsTuning.GpuFamily.POWERVR -> "PowerVR"
            else -> context.getString(R.string.setting_gpu_family_generic)
        }
        binding.gpuSettingsTitle.text = context.getString(R.string.setting_gpu_settings_title, label)
        binding.gpuSettingsSubtitle.text = context.getString(
            R.string.setting_gpu_settings_subtitle, gpuName.ifBlank { "-" }, label
        )

        val gpuToggles = listOf(
            AllSettings.glCallOverheadOptimizer to binding.glCallOverhead,
            AllSettings.mesaGlThread to binding.mesaGlThread,
            AllSettings.unlimitedFps to binding.gpuUncapFps,
            AllSettings.lighterGraphicsPreset to binding.lighterGraphicsPreset,
            AllSettings.biggerShaderCache to binding.biggerShaderCache,
            AllSettings.zinkLazyDescriptors to binding.zinkLazyDescriptors,
            AllSettings.bigCoreAffinity to binding.gpuBigCoreAffinity,
            AllSettings.gpuSustainedMaxRefresh to binding.gpuSustainedMaxRefresh
        )
        SwitchSettingsWrapper(context, AllSettings.gpuFpsBoost, binding.gpuFpsBoostLayout, binding.gpuFpsBoost)
            .setOnCheckedChangeListener { _, isChecked, save ->
                save.onSave()
                gpuToggles.forEach { (unit, switchView) ->
                    unit.put(isChecked).save()
                    switchView.isChecked = isChecked
                }
                updateGpuSettingsVisibility()
            }
        SwitchSettingsWrapper(context, AllSettings.glCallOverheadOptimizer, binding.glCallOverheadLayout, binding.glCallOverhead)
        SwitchSettingsWrapper(context, AllSettings.mesaGlThread, binding.mesaGlThreadLayout, binding.mesaGlThread)
        SwitchSettingsWrapper(context, AllSettings.unlimitedFps, binding.gpuUncapFpsLayout, binding.gpuUncapFps)
        SwitchSettingsWrapper(context, AllSettings.lighterGraphicsPreset, binding.lighterGraphicsPresetLayout, binding.lighterGraphicsPreset)
        SwitchSettingsWrapper(context, AllSettings.biggerShaderCache, binding.biggerShaderCacheLayout, binding.biggerShaderCache)
        SwitchSettingsWrapper(context, AllSettings.zinkLazyDescriptors, binding.zinkLazyDescriptorsLayout, binding.zinkLazyDescriptors)
        SwitchSettingsWrapper(context, AllSettings.bigCoreAffinity, binding.gpuBigCoreAffinityLayout, binding.gpuBigCoreAffinity)
        SwitchSettingsWrapper(context, AllSettings.gpuSustainedMaxRefresh, binding.gpuSustainedMaxRefreshLayout, binding.gpuSustainedMaxRefresh)
        updateGpuSettingsVisibility()
    }

    /** Shows only the GPU optimizations the selected renderer/GPU can actually use. */
    private fun updateGpuSettingsVisibility() {
        if (!::binding.isInitialized) return
        val ctx = context ?: return
        val rendererId = com.endiq.turtlelauncher.launch.GraphicsTuning.rendererIdOf(AllSettings.renderer.getValue())
        val isGl4es = rendererId == com.endiq.turtlelauncher.renderer.renderers.HolyGL4ESRenderer.ID
        val isZink = rendererId == com.endiq.turtlelauncher.renderer.renderers.ZinkRenderer.ID
        val isMesa = isZink ||
            rendererId == com.endiq.turtlelauncher.renderer.renderers.VirGLRenderer.ID ||
            rendererId == com.endiq.turtlelauncher.renderer.renderers.FreedrenoRenderer.ID ||
            rendererId == com.endiq.turtlelauncher.renderer.renderers.VGPURenderer.ID
        val hasVulkan = Tools.checkVulkanSupport(ctx.packageManager)
        binding.glCallOverheadLayout.visibility = if (isGl4es) View.VISIBLE else View.GONE
        binding.mesaGlThreadLayout.visibility = if (isMesa) View.VISIBLE else View.GONE
        binding.biggerShaderCacheLayout.visibility = if (isMesa) View.VISIBLE else View.GONE
        binding.zinkLazyDescriptorsLayout.visibility = if (isZink && hasVulkan) View.VISIBLE else View.GONE

        binding.dynamicResolutionScaling.isChecked = AllSettings.dynamicResolutionScaling.getValue()
        binding.thermalThrottleDetector.isChecked = AllSettings.thermalThrottleDetector.getValue()
        binding.gpuFpsBoost.isChecked = AllSettings.gpuFpsBoost.getValue()
        binding.glCallOverhead.isChecked = AllSettings.glCallOverheadOptimizer.getValue()
        binding.mesaGlThread.isChecked = AllSettings.mesaGlThread.getValue()
        binding.gpuUncapFps.isChecked = AllSettings.unlimitedFps.getValue()
        binding.lighterGraphicsPreset.isChecked = AllSettings.lighterGraphicsPreset.getValue()
        binding.biggerShaderCache.isChecked = AllSettings.biggerShaderCache.getValue()
        binding.zinkLazyDescriptors.isChecked = AllSettings.zinkLazyDescriptors.getValue()
        binding.gpuBigCoreAffinity.isChecked = AllSettings.bigCoreAffinity.getValue()
        binding.gpuSustainedMaxRefresh.isChecked = AllSettings.gpuSustainedMaxRefresh.getValue()
    }

    private fun changeResolutionRatioPreview(progress: Int) {
        binding.resolutionRatioPreview.text = getResolutionRatioPreview(resources, progress)
    }

    override fun onChange() {
        super.onChange()
        computeVisibility()
        updateGpuSettingsVisibility()
    }

    private fun computeVisibility() {
        binding.forceVsyncLayout.visibility =
            if (AllSettings.alternateSurface.getValue()) View.VISIBLE else View.GONE
    }

    override fun slideIn(animPlayer: AnimPlayer) {
        animPlayer.apply(AnimPlayer.Entry(binding.root, TurtleTransitions.enter()))
    }

    companion object {
        const val TAG: String = "VideoSettingsFragment"

        @JvmStatic
        fun getResolutionRatioPreview(resources: Resources, progress: Int): String {
            val metrics = Tools.currentDisplayMetrics
            val width = metrics.widthPixels
            val height = metrics.heightPixels
            val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE || width > height
            val progressFloat = progress.toFloat() / 100F
            val previewWidth  = Tools.getDisplayFriendlyRes(if (isLandscape) width  else height, progressFloat)
            val previewHeight = Tools.getDisplayFriendlyRes(if (isLandscape) height else width,  progressFloat)
            return "$previewWidth x $previewHeight"
        }
    }
}
