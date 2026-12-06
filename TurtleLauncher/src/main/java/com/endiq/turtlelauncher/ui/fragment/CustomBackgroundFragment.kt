package com.endiq.turtlelauncher.ui.fragment
import com.endiq.turtlelauncher.utils.anim.TurtleTransitions

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.DrawableImageViewTarget
import com.getkeepsafe.taptargetview.TapTargetSequence
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayout.OnTabSelectedListener
import com.endiq.anim.AnimPlayer
import com.endiq.anim.animations.Animations
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.databinding.FragmentCustomBackgroundBinding
import com.endiq.turtlelauncher.event.single.MainBackgroundChangeEvent
import com.endiq.turtlelauncher.feature.background.BackgroundManager
import com.endiq.turtlelauncher.feature.background.BackgroundManager.NULL
import com.endiq.turtlelauncher.feature.background.BackgroundType
import com.endiq.turtlelauncher.task.Task
import com.endiq.turtlelauncher.task.TaskExecutors
import com.endiq.turtlelauncher.ui.dialog.FilesDialog
import com.endiq.turtlelauncher.ui.dialog.FilesDialog.FilesButton
import com.endiq.turtlelauncher.ui.subassembly.filelist.FileIcon
import com.endiq.turtlelauncher.ui.subassembly.filelist.FileSelectedListener
import com.endiq.turtlelauncher.utils.NewbieGuideUtils
import com.endiq.turtlelauncher.utils.path.PathManager
import com.endiq.turtlelauncher.utils.ZHTools
import com.endiq.turtlelauncher.utils.anim.AnimUtils.Companion.setVisibilityAnim
import com.endiq.turtlelauncher.utils.file.FileTools
import com.endiq.turtlelauncher.utils.file.FileTools.Companion.mkdirs
import com.endiq.turtlelauncher.utils.image.ImageUtils.Companion.isImage
import com.endiq.turtlelauncher.utils.stringutils.StringUtils
import net.endiq.launcher.Tools
import org.greenrobot.eventbus.EventBus
import java.io.File
import java.util.EnumMap

class CustomBackgroundFragment : FragmentWithAnim(R.layout.fragment_custom_background) {
    companion object {
        const val TAG: String = "CustomBackgroundFragment"
    }

    private lateinit var binding: FragmentCustomBackgroundBinding
    private val backgroundMap: MutableMap<BackgroundType, String> = EnumMap(BackgroundType::class.java)
    private var openDocumentLauncher: ActivityResultLauncher<Array<String>>? = null
    private var backgroundType: BackgroundType = BackgroundType.MAIN_MENU
    private var videoPicker: ActivityResultLauncher<String>? = null
    private var panelVideoPicker: ActivityResultLauncher<String>? = null
    /** Guards the loop switch while its value is being loaded from storage. */
    private var updatingVideoUi = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registerVideoPicker()
        registerPanelVideoPicker()
        openDocumentLauncher = registerForActivityResult<Array<String>, Uri>(ActivityResultContracts.OpenDocument()) { result: Uri? ->
            result?.let { uri ->
                val dialog = ZHTools.showTaskRunningDialog(requireContext())
                val appContext = requireContext().applicationContext
                val destPath = binding.fileRecyclerView.fullPath.absolutePath
                Task.runTask {
                    FileTools.copyFileInBackground(appContext, uri, destPath)
                }.ended(TaskExecutors.getAndroidUI()) {
                    if (!isAdded) return@ended
                    Toast.makeText(requireActivity(), getString(R.string.file_added), Toast.LENGTH_SHORT).show()
                    binding.fileRecyclerView.listFileAt(backgroundPath())
                }.onThrowable { e ->
                    Tools.showErrorRemote(e)
                }.finallyTask(TaskExecutors.getAndroidUI()) {
                    dialog.dismiss()
                }.execute()
            }
        }
    }

    private fun registerVideoPicker() {
        videoPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let { importVideo(it) }
        }
    }

    private fun registerPanelVideoPicker() {
        panelVideoPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let { importPanelVideo(it) }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentCustomBackgroundBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        initViews()
        initBackgroundMap()
        bindTabs()

        binding.apply {
            fileRecyclerView.apply {
                setShowFiles(true)
                setShowFolders(false)

                setFileSelectedListener(object : FileSelectedListener() {
                    override fun onFileSelected(file: File?, path: String?) {
                        val fileName = file?.name ?: return

                        val image = isImage(file)
                        // A clip can be picked from the list too, but only for the main menu:
                        // it is the one surface that plays video.
                        val video = backgroundType == BackgroundType.MAIN_MENU && BackgroundManager.isVideo(file)
                        val filesButton = FilesButton()
                        filesButton.setButtonVisibility(false, false, true, true, true, image || video)
                        // The default virtual mouse cannot be shared, renamed or deleted
                        val message = if (image || video) {
                            getString(R.string.custom_background_dialog_message, currentStatusName)
                        } else {
                            getString(R.string.file_message)
                        }

                        filesButton.setMessageText(message)
                        filesButton.setMoreButtonText(getString(R.string.generic_select))

                        val filesDialog = FilesDialog(requireActivity(), filesButton,
                            Task.runTask(TaskExecutors.getAndroidUI()) {
                                refreshPath()
                            },
                            backgroundPath(), file)
                        filesDialog.setMoreButtonClick {
                            if (video) {
                                BackgroundManager.setBackgroundVideo(backgroundType, fileName)
                            } else {
                                backgroundMap[backgroundType] = fileName
                                BackgroundManager.saveProperties(backgroundMap)
                                // An image replaces the clip; the two are never layered.
                                BackgroundManager.setBackgroundVideo(backgroundType, null)
                            }
                            refreshBackground()
                            refreshVideoUi()

                            val toast = if (video) getString(R.string.custom_background_video_selected, fileName)
                            else StringUtils.insertSpace(getString(R.string.custom_background_selected, currentStatusName), fileName)
                            Toast.makeText(requireActivity(), toast, Toast.LENGTH_SHORT).show()
                            filesDialog.dismiss()
                        }
                        filesDialog.show()
                    }

                    override fun onItemLongClick(file: File?, path: String?) {
                    }
                })

                setRefreshListener {
                    setVisibilityAnim(nothingText, isNoFile)
                }
            }

            tabLayout.addOnTabSelectedListener(object : OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab?) {
                    refreshType(tabLayout.selectedTabPosition)
                }

                override fun onTabUnselected(tab: TabLayout.Tab?) {
                }

                override fun onTabReselected(tab: TabLayout.Tab?) {
                }
            })

            builtInBackgroundButton.setOnClickListener {
                val keys = BackgroundManager.builtInBackgrounds.keys.toList()
                val labels = resources.getStringArray(R.array.built_in_background_names)
                val selected = keys.indexOf(backgroundMap[backgroundType])
                androidx.appcompat.app.AlertDialog.Builder(requireContext())
                    .setTitle(R.string.built_in_backgrounds)
                    .setSingleChoiceItems(labels, selected) { dialog, index ->
                        backgroundMap[backgroundType] = keys[index]
                        BackgroundManager.saveProperties(backgroundMap)
                        BackgroundManager.setBackgroundVideo(backgroundType, null)
                        refreshBackground()
                        refreshVideoUi()
                        dialog.dismiss()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }

            videoBackgroundButton.setOnClickListener { videoPicker?.launch("video/*") }
            videoBackgroundButton.setOnLongClickListener {
                removeVideo()
                true
            }
            videoLoopSwitch.setOnCheckedChangeListener { _, isChecked ->
                if (!updatingVideoUi) {
                    BackgroundManager.setVideoLoop(BackgroundType.MAIN_MENU, isChecked)
                }
            }
            videoMuteSwitch.setOnCheckedChangeListener { _, isChecked ->
                if (!updatingVideoUi) {
                    BackgroundManager.setVideoMuted(BackgroundType.MAIN_MENU, isChecked)
                    // The clip is already running: apply the new sound without restarting it.
                    EventBus.getDefault().post(com.endiq.turtlelauncher.event.value.VideoSoundChangeEvent())
                }
            }
            panelMediaMuteSwitch.setOnCheckedChangeListener { _, isChecked ->
                if (!updatingVideoUi) {
                    BackgroundManager.setPanelMediaMuted(isChecked)
                    EventBus.getDefault().post(com.endiq.turtlelauncher.event.value.VideoSoundChangeEvent())
                }
            }

            // Volume, not only mute: both clips can be turned down without silencing them.
            videoVolumeSeek.setOnSeekBarChangeListener(
                volumeWatcher(videoVolumeValue) { volume ->
                    BackgroundManager.setVideoVolume(BackgroundType.MAIN_MENU, volume)
                })
            panelVolumeSeek.setOnSeekBarChangeListener(
                volumeWatcher(panelVolumeValue) { volume ->
                    BackgroundManager.setPanelMediaVolume(volume)
                })

            // The panel clip is its own background video: separate file, own sound, own mute.
            panelVideoButton.setOnClickListener { panelVideoPicker?.launch("video/*") }
            panelVideoButton.setOnLongClickListener {
                if (BackgroundManager.getPanelMediaType() == BackgroundManager.PANEL_MEDIA_VIDEO) {
                    BackgroundManager.setPanelMedia(null, null)
                    EventBus.getDefault().post(MainBackgroundChangeEvent())
                    refreshPanelMediaText()
                }
                true
            }

            actionBar.apply {
                pasteButton.setOnClickListener { _: View? ->
                    backgroundMap[backgroundType] = NULL
                    BackgroundManager.saveProperties(backgroundMap)
                    BackgroundManager.setBackgroundVideo(backgroundType, null)
                    Toast.makeText(requireActivity(), getString(R.string.custom_background_reset, currentStatusName), Toast.LENGTH_SHORT).show()
                    refreshBackground()
                    refreshVideoUi()
                }

                returnButton.setOnClickListener { ZHTools.onBackPressed(requireActivity()) }
                addFileButton.setOnClickListener { openDocumentLauncher?.launch(arrayOf("image/*")) }
                refreshButton.setOnClickListener {
                    fileRecyclerView.listFileAt(backgroundPath())
                }
            }

            fileRecyclerView.lockAndListAt(backgroundPath(), backgroundPath())

            refreshType(tabLayout.selectedTabPosition)
        }

        startNewbieGuide()
    }

    private fun startNewbieGuide() {
        if (NewbieGuideUtils.showOnlyOne(TAG)) return
        binding.actionBar.apply {
            val fragmentActivity = requireActivity()
            TapTargetSequence(fragmentActivity)
                .targets(
                    NewbieGuideUtils.getSimpleTarget(fragmentActivity, refreshButton, getString(R.string.generic_refresh), getString(R.string.newbie_guide_general_refresh)),
                    NewbieGuideUtils.getSimpleTarget(fragmentActivity, pasteButton, getString(R.string.generic_reset), getString(R.string.newbie_guide_background_reset)),
                    NewbieGuideUtils.getSimpleTarget(fragmentActivity, addFileButton, getString(R.string.custom_background_add), getString(R.string.newbie_guide_background_import)),
                    NewbieGuideUtils.getSimpleTarget(fragmentActivity, returnButton, getString(R.string.generic_return), getString(R.string.newbie_guide_general_close)))
                .start()
        }
    }

    private fun initBackgroundMap() {
        BackgroundManager.apply {
            backgroundMap[BackgroundType.MAIN_MENU] = properties[BackgroundType.MAIN_MENU.name] as String? ?: NULL
            backgroundMap[BackgroundType.CUSTOM_CONTROLS] = properties[BackgroundType.CUSTOM_CONTROLS.name] as String? ?: NULL
            backgroundMap[BackgroundType.IN_GAME] = properties[BackgroundType.IN_GAME.name] as String? ?: NULL
        }
    }

    private fun backgroundPath(): File {
        val dirBackground = PathManager.DIR_BACKGROUND
        if (!dirBackground.exists()) mkdirs(dirBackground)
        return dirBackground
    }

    private fun refreshBackground() {
        if (backgroundType == BackgroundType.MAIN_MENU) EventBus.getDefault().post(
            MainBackgroundChangeEvent())
        refreshBackgroundPreview()
    }

    private val currentStatusName: String
        get() = when (this.backgroundType) {
            BackgroundType.MAIN_MENU -> getString(R.string.custom_background_main_menu)
            BackgroundType.CUSTOM_CONTROLS -> getString(R.string.option_edit_controls)
            BackgroundType.IN_GAME -> getString(R.string.custom_background_in_game)
        }

    private fun refreshType(index: Int) {
        when (index) {
            1 -> this.backgroundType = BackgroundType.CUSTOM_CONTROLS
            2 -> this.backgroundType = BackgroundType.IN_GAME
            0 -> this.backgroundType = BackgroundType.MAIN_MENU
            else -> this.backgroundType = BackgroundType.MAIN_MENU
        }

        refreshBackgroundPreview()
        refreshVideoUi()
    }

    /**
     * Copies the picked clip into the background folder and makes it the looping main-menu
     * background. Only the main menu plays video - the in-game surface stays a still image
     * so decoding a second video never competes with the game for GPU time.
     */
    private fun importVideo(uri: Uri) {
        val context = requireContext()
        val appContext = context.applicationContext
        val destination = backgroundPath().absolutePath
        val dialog = ZHTools.showTaskRunningDialog(context)
        Task.runTask {
            val copied = FileTools.copyFileInBackground(appContext, uri, destination)
            if (!BackgroundManager.isVideo(copied)) {
                copied.delete()
                throw IllegalArgumentException(appContext.getString(R.string.custom_background_video_unsupported))
            }
            copied
        }.ended(TaskExecutors.getAndroidUI()) { file ->
            if (!isAdded || file == null) return@ended
            BackgroundManager.setBackgroundVideo(BackgroundType.MAIN_MENU, file.name)
            EventBus.getDefault().post(MainBackgroundChangeEvent())
            refreshBackgroundPreview()
            refreshVideoUi()
            Toast.makeText(requireActivity(), getString(R.string.custom_background_video_selected, file.name), Toast.LENGTH_LONG).show()
        }.onThrowable { error ->
            if (!isAdded) return@onThrowable
            Toast.makeText(
                requireActivity(),
                getString(R.string.custom_background_video_failed, error.message ?: ""),
                Toast.LENGTH_LONG
            ).show()
        }.finallyTask(TaskExecutors.getAndroidUI()) {
            dialog.dismiss()
        }.execute()
    }

    /**
     * The seek listener shared by both clips: it shows the level in [value], stores it and
     * lets the playing player pick it up without restarting the clip.
     */
    private fun volumeWatcher(
        value: TextView,
        save: (Int) -> Unit
    ): SeekBar.OnSeekBarChangeListener = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            if (!fromUser || updatingVideoUi) return
            value.text = "$progress%"
            save(progress)
            EventBus.getDefault().post(
                com.endiq.turtlelauncher.event.value.VideoSoundChangeEvent()
            )
        }

        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
    }

    /** Copies the picked clip and makes it the launch panel's own background video. */
    private fun importPanelVideo(uri: Uri) {
        val context = requireContext()
        val appContext = context.applicationContext
        val dialog = ZHTools.showTaskRunningDialog(context)
        Task.runTask {
            BackgroundManager.importPanelMedia(appContext, uri, true)
        }.ended(TaskExecutors.getAndroidUI()) {
            if (!isAdded) return@ended
            EventBus.getDefault().post(MainBackgroundChangeEvent())
            EventBus.getDefault().post(com.endiq.turtlelauncher.event.value.VideoSoundChangeEvent())
            refreshPanelMediaText()
            Toast.makeText(
                requireActivity(),
                getString(R.string.custom_background_panel_video_selected,
                    BackgroundManager.getPanelMedia()?.name ?: ""),
                Toast.LENGTH_LONG
            ).show()
        }.onThrowable { error ->
            if (!isAdded) return@onThrowable
            Toast.makeText(
                requireActivity(),
                getString(R.string.custom_background_video_failed, error.message ?: ""),
                Toast.LENGTH_LONG
            ).show()
        }.finallyTask(TaskExecutors.getAndroidUI()) {
            dialog.dismiss()
        }.execute()
    }

    /** Says which clip the launch panel is playing right now. */
    private fun refreshPanelMediaText() {
        val media = BackgroundManager.getPanelMedia()
        binding.panelMediaStatusText.text = if (media != null) {
            getString(R.string.custom_background_panel_selected, media.name)
        } else {
            getString(R.string.custom_background_panel_none)
        }
    }

    private fun removeVideo() {
        val hadVideo = BackgroundManager.hasBackgroundVideo(BackgroundType.MAIN_MENU)
        BackgroundManager.setBackgroundVideo(BackgroundType.MAIN_MENU, null)
        refreshVideoUi()
        if (!hadVideo) return
        EventBus.getDefault().post(MainBackgroundChangeEvent())
        Toast.makeText(requireActivity(), R.string.custom_background_video_removed, Toast.LENGTH_SHORT).show()
    }

    private fun refreshVideoUi() {
        val isMainMenu = backgroundType == BackgroundType.MAIN_MENU
        val visibility = if (isMainMenu) View.VISIBLE else View.GONE
        binding.videoBackgroundButton.visibility = visibility
        binding.videoLoopRow.visibility = visibility
        binding.videoMuteRow.visibility = visibility
        binding.videoVolumeRow.visibility = visibility
        binding.panelMediaMuteRow.visibility = visibility
        binding.panelVolumeRow.visibility = visibility
        binding.panelVideoButton.visibility = visibility
        binding.panelMediaStatusText.visibility = visibility
        binding.videoStatusText.visibility = visibility
        if (!isMainMenu) return

        val video = BackgroundManager.getBackgroundVideo(BackgroundType.MAIN_MENU)
        updatingVideoUi = true
        binding.videoLoopSwitch.isChecked = BackgroundManager.isVideoLoopEnabled(BackgroundType.MAIN_MENU)
        binding.videoMuteSwitch.isChecked = BackgroundManager.isVideoMuted(BackgroundType.MAIN_MENU)
        binding.panelMediaMuteSwitch.isChecked = BackgroundManager.isPanelMediaMuted()
        val wallpaperVolume = BackgroundManager.getVideoVolume(BackgroundType.MAIN_MENU)
        binding.videoVolumeSeek.progress = wallpaperVolume
        binding.videoVolumeValue.text = "$wallpaperVolume%"
        val panelVolume = BackgroundManager.getPanelMediaVolume()
        binding.panelVolumeSeek.progress = panelVolume
        binding.panelVolumeValue.text = "$panelVolume%"
        updatingVideoUi = false
        refreshPanelMediaText()
        binding.videoStatusText.text = if (video != null) {
            getString(R.string.custom_background_video_selected, video.name)
        } else {
            getString(R.string.custom_background_video_none)
        }
    }

    private fun refreshBackgroundPreview() {
        val model = BackgroundManager.getBackgroundModel(backgroundType)
        Glide.with(binding.preview).clear(binding.preview)
        if (model != null) {
            Glide.with(binding.preview).load(model).fitCenter().into(binding.preview)
        } else binding.preview.setImageDrawable(null)
    }

    private fun initViews() {
        binding.fileRecyclerView.setFileIcon(FileIcon.FILE)

        binding.actionBar.apply {
            createFolderButton.visibility = View.GONE
            searchButton.visibility = View.GONE

            pasteButton.setContentDescription(getString(R.string.generic_reset))
            addFileButton.setContentDescription(getString(R.string.custom_background_add))
            pasteButton.setImageDrawable(ContextCompat.getDrawable(requireActivity(), R.drawable.ic_reset))

            ZHTools.setTooltipText(
                returnButton,
                addFileButton,
                pasteButton,
                refreshButton
            )
        }
    }

    private fun bindTabs() {
        binding.tabLayout.apply {
            val mainMenu = newTab()
            val controls = newTab()
            val inGame = newTab()

            mainMenu.setText(resources.getText(R.string.custom_background_main_menu))
            controls.setText(resources.getText(R.string.option_edit_controls))
            inGame.setText(resources.getText(R.string.custom_background_in_game))

            addTab(mainMenu)
            addTab(controls)
            addTab(inGame)

            selectTab(mainMenu)
        }
    }

    override fun slideIn(animPlayer: AnimPlayer) {
        binding.apply {
            animPlayer.apply(AnimPlayer.Entry(backgroundLayout, TurtleTransitions.enter()))
                .apply(AnimPlayer.Entry(operateLayout, TurtleTransitions.enter()))
        }
    }

    override fun slideOut(animPlayer: AnimPlayer) {
        binding.apply {
            animPlayer.apply(AnimPlayer.Entry(backgroundLayout, TurtleTransitions.exit()))
                .apply(AnimPlayer.Entry(operateLayout, TurtleTransitions.exit()))
        }
    }
}
