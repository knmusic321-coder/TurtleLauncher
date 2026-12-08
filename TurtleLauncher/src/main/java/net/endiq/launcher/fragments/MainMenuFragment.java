package net.endiq.launcher.fragments;
import com.endiq.turtlelauncher.utils.anim.TurtleTransitions;

import static com.endiq.turtlelauncher.event.single.RefreshVersionsEvent.MODE.END;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.endiq.anim.AnimPlayer;
import com.endiq.anim.animations.Animations;
import com.endiq.turtlelauncher.R;
import com.endiq.turtlelauncher.databinding.FragmentLauncherBinding;
import com.endiq.turtlelauncher.event.single.AccountUpdateEvent;
import com.endiq.turtlelauncher.event.single.LaunchGameEvent;
import com.endiq.turtlelauncher.event.single.RefreshVersionsEvent;
import com.endiq.turtlelauncher.event.value.InstallLocalModpackEvent;
import com.endiq.turtlelauncher.feature.mod.modpack.install.InstallExtra;
import com.endiq.turtlelauncher.feature.version.Version;
import com.endiq.turtlelauncher.feature.version.utils.VersionIconUtils;
import com.endiq.turtlelauncher.feature.version.VersionInfo;
import com.endiq.turtlelauncher.feature.version.VersionsManager;
import com.endiq.turtlelauncher.task.Task;
import com.endiq.turtlelauncher.task.TaskExecutors;
import com.endiq.turtlelauncher.feature.background.BackgroundManager;
import com.endiq.turtlelauncher.ui.fragment.ControlButtonFragment;
import com.endiq.turtlelauncher.ui.fragment.FilesFragment;
import com.endiq.turtlelauncher.ui.fragment.FragmentWithAnim;
import com.endiq.turtlelauncher.ui.fragment.AccountFragment;
import com.endiq.turtlelauncher.ui.fragment.VersionsListFragment;
import com.endiq.turtlelauncher.ui.subassembly.version.VersionManagerDropdown;
import com.endiq.turtlelauncher.feature.accounts.AccountsManager;
import com.endiq.turtlelauncher.feature.log.Logging;
import com.endiq.turtlelauncher.utils.skin.SkinLoader;

import androidx.core.content.ContextCompat;

import net.endiq.launcher.value.MinecraftAccount;
import com.endiq.turtlelauncher.utils.file.FileTools;
import com.endiq.turtlelauncher.utils.path.PathManager;
import com.endiq.turtlelauncher.utils.ZHTools;
import com.endiq.turtlelauncher.utils.anim.ViewAnimUtils;

import net.endiq.launcher.Tools;
import net.endiq.launcher.contracts.OpenDocumentWithExtension;
import net.endiq.launcher.progresskeeper.ProgressKeeper;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.io.File;

public class MainMenuFragment extends FragmentWithAnim {
    public static final String TAG = "MainMenuFragment";
    private FragmentLauncherBinding binding;
    private ActivityResultLauncher<Object> modpackImportLauncher;
    private ActivityResultLauncher<String[]> panelImagePicker;
    private ActivityResultLauncher<String> panelVideoPicker;
    /** Whether the dynamic island at the top of the screen is currently opened. */
    private boolean islandExpanded;
    private int layoutEditorTries;
    private final net.endiq.launcher.progresskeeper.TaskCountListener tasksBadgeListener = this::updateTasksBadge;

    /**
     * Starts the direct layout editor only once this screen is the one on screen. The pop back
     * from Settings can resume the fragment before its view is attached, and binding there hit
     * the previous page - the editor then had nothing to move until the screen was reopened.
     */
    private final Runnable layoutEditorStarter = new Runnable() {
        @Override
        public void run() {
            if (binding == null || !isAdded() || !isResumed() || getActivity() == null) return;
            View root = binding.getRoot();
            boolean ready = root.isAttachedToWindow() && root.isShown()
                    && root.getWidth() > 0 && root.getHeight() > 0;
            if (!ready && layoutEditorTries++ < 20) {
                root.postDelayed(this, 100L);
                return;
            }
            layoutEditorTries = 0;
            if (ready) {
                com.endiq.turtlelauncher.utils.anim.LayoutTuning.edit(requireActivity(), root);
            }
        }
    };

    public MainMenuFragment() {
        super(R.layout.fragment_launcher);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        modpackImportLauncher = registerForActivityResult(new OpenDocumentWithExtension(null), uris -> {
            if (uris == null || uris.isEmpty()) return;
            importModpackFromUri(uris.get(0));
        });
        // The media slot above the version card: a still picture or a looping clip, both
        // taken from the device's own picker.
        panelImagePicker = registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
            if (uri != null) importPanelMedia(uri, false);
        });
        panelVideoPicker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) importPanelMedia(uri, true);
        });
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentLauncherBinding.inflate(getLayoutInflater());
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        binding.customControlButton.setOnClickListener(v -> ZHTools.swapFragmentWithAnim(this, ControlButtonFragment.class, ControlButtonFragment.TAG, null));
        binding.installJarButton.setOnClickListener(v -> runInstallerWithConfirmation(false));
        binding.installJarButton.setOnLongClickListener(v -> {
            runInstallerWithConfirmation(true);
            return true;
        });
        binding.friendsButton.setOnClickListener(v -> ZHTools.swapFragmentWithAnim(this,
                com.endiq.turtlelauncher.ui.fragment.friends.FriendsFragment.class,
                com.endiq.turtlelauncher.ui.fragment.friends.FriendsFragment.TAG, null));
        binding.modpackImportButton.setOnClickListener(v -> {
            if (ProgressKeeper.getTaskCount() == 0) {
                modpackImportLauncher.launch(null);
            } else {
                Toast.makeText(requireContext(), R.string.tasks_ongoing, Toast.LENGTH_LONG).show();
            }
        });
        // Footer: launcher name, version string, and GitHub link
        binding.footerAppName.setText(com.endiq.turtlelauncher.InfoDistributor.LAUNCHER_NAME);
        binding.footerVersionText.setText("v" + com.endiq.turtlelauncher.BuildConfig.VERSION_NAME);
        binding.footerGithubButton.setOnClickListener(v ->
            ZHTools.openLink(requireActivity(), com.endiq.turtlelauncher.utils.path.UrlManager.URL_HOME));

        binding.version.setOnClickListener(v -> {
            if (!isTaskRunning()) {
                ZHTools.swapFragmentWithAnim(this, VersionsListFragment.class, VersionsListFragment.TAG, null);
            } else {
                ViewAnimUtils.setViewAnim(binding.version, Animations.Shake);
                { android.content.Context toastContext = getContext(); if (toastContext != null) TaskExecutors.runInUIThread(() -> Toast.makeText(toastContext, R.string.version_manager_task_in_progress, Toast.LENGTH_SHORT).show()); }
            }
        });
        binding.managerProfileButton.setOnClickListener(v -> {
            if (!isTaskRunning()) {
                ViewAnimUtils.setViewAnim(binding.managerProfileButton, Animations.Pulse);
                new VersionManagerDropdown(this).show(binding.managerProfileButton);
            } else {
                ViewAnimUtils.setViewAnim(binding.managerProfileButton, Animations.Shake);
                { android.content.Context toastContext = getContext(); if (toastContext != null) TaskExecutors.runInUIThread(() -> Toast.makeText(toastContext, R.string.version_manager_task_in_progress, Toast.LENGTH_SHORT).show()); }
            }
        });

        binding.playButton.setOnClickListener(v -> EventBus.getDefault().post(new LaunchGameEvent()));

        binding.panelMediaPickButton.setOnClickListener(v -> showPanelMediaChooser());
        refreshPanelMedia();

        binding.versionName.setSelected(true);
        binding.versionInfo.setSelected(true);

        // Top app bar: title/subtitle + quick-action icon row
        binding.homeTopBarTitle.setText(com.endiq.turtlelauncher.InfoDistributor.LAUNCHER_NAME);
        binding.topBarAccountButton.setOnClickListener(v ->
            ZHTools.swapFragmentWithAnim(this, AccountFragment.class, AccountFragment.TAG, null));
        refreshAccountButton();
        binding.topBarStorageButton.setOnClickListener(v -> {
            Bundle bundle = new Bundle();
            bundle.putString(FilesFragment.BUNDLE_LIST_PATH, PathManager.DIR_GAME_HOME);
            ZHTools.swapFragmentWithAnim(this, FilesFragment.class, FilesFragment.TAG, bundle);
        });
        binding.topBarDownloadButton.setOnClickListener(v -> ZHTools.swapFragmentWithAnim(this,
            com.endiq.turtlelauncher.ui.fragment.DownloadFragment.class,
            com.endiq.turtlelauncher.ui.fragment.DownloadFragment.TAG, null));
        binding.topBarCursorButton.setOnClickListener(v -> ZHTools.swapFragmentWithAnim(this,
            com.endiq.turtlelauncher.ui.fragment.CustomMouseFragment.class,
            com.endiq.turtlelauncher.ui.fragment.CustomMouseFragment.TAG, null));
        binding.topBarMusicButton.setOnClickListener(v -> ZHTools.swapFragmentWithAnim(this,
            com.endiq.turtlelauncher.ui.fragment.MusicFragment.class,
            com.endiq.turtlelauncher.ui.fragment.MusicFragment.TAG, null));
        binding.topBarSettingsButton.setOnClickListener(v -> ZHTools.swapFragmentWithAnim(this,
            com.endiq.turtlelauncher.ui.fragment.settings.SettingsFragment.class,
            com.endiq.turtlelauncher.ui.fragment.settings.SettingsFragment.TAG, null));
        binding.topBarAiButton.setVisibility(
            com.endiq.turtlelauncher.setting.AllSettings.getAiAssistantEnabled().getValue()
                ? View.VISIBLE : View.GONE);
        binding.topBarAiButton.setOnClickListener(v -> ZHTools.swapFragmentWithAnim(this,
            com.endiq.turtlelauncher.ui.fragment.AiChatFragment.class,
            com.endiq.turtlelauncher.ui.fragment.AiChatFragment.TAG, null));
        binding.topBarTasksButton.setOnClickListener(v -> showRunningTasksDialog());
        updateTasksBadge(ProgressKeeper.getTaskCount());
        setupDynamicIsland();
        // Liquid glass: the island, the launch panel, the play button and the quick-action
        // tiles turn into translucent panes that catch the light. Turning the switch in
        // Settings -> Launcher off cross-fades every surface back to its original background.
        com.endiq.turtlelauncher.utils.anim.LiquidGlass.refresh(binding.getRoot());
        // The panels only get their size a frame after they are created, and a pane can only
        // sample the wallpaper behind its real bounds: ask once more when the layout is done.
        binding.getRoot().post(() -> {
            com.endiq.turtlelauncher.utils.anim.LiquidGlass.refresh(binding.getRoot());
            // Settings -> Layout tuning (group 16): the direct editor's offsets, sizes and
            // hidden pieces, applied once the folded layout knows its own bounds. Holding a
            // piece still opens its own advanced panel from here on.
            com.endiq.turtlelauncher.utils.anim.LayoutTuning.apply(binding.getRoot());
        });

        populateFeaturePlugins();
        refreshCurrentVersion();
    }

    /**
     * Dynamic island: the collapsed capsule shows the launcher name and a status lamp;
     * tapping it morphs the capsule into a wider slab holding every quick action, and
     * tapping again folds it back. ChangeBounds animates the capsule's own bounds, so the
     * morph reads as one continuous shape and the panels below slide out of the way
     * instead of being covered.
     */
    private void setupDynamicIsland() {
        // Group 16 entry point: holding the island opens the direct layout editor, so the home
        // screen is arranged by hand here instead of through sliders in Settings.
        binding.islandHeader.setOnLongClickListener(v -> {
            layoutEditorTries = 0;
            binding.getRoot().post(layoutEditorStarter);
            return true;
        });
        binding.islandHeader.setOnClickListener(v -> {
            islandExpanded = !islandExpanded;
            ViewGroup root = (ViewGroup) binding.homeTopBar.getParent();
            if (root != null) {
                // One continuous shape change with a standard Material easing curve: the
                // capsule grows, the quick-action grid fades and slides into place, and the
                // chevron turns - all on the same timeline, so the motion reads as a single
                // gesture instead of three separate animations.
                Fade fade = new Fade(Fade.IN | Fade.OUT);
                fade.setStartDelay(islandExpanded ? 40L : 0L);
                fade.addTarget(binding.islandExpanded);
                TransitionSet morph = new TransitionSet()
                        .addTransition(new ChangeBounds())
                        .addTransition(fade);
                morph.setOrdering(TransitionSet.ORDERING_TOGETHER);
                morph.setDuration(300L);
                morph.setInterpolator(new PathInterpolator(0.22f, 0f, 0f, 1f));
                TransitionManager.beginDelayedTransition(root, morph);
            }
            binding.islandExpanded.setVisibility(islandExpanded ? View.VISIBLE : View.GONE);
            binding.islandToggleIcon.animate()
                    .rotation(islandExpanded ? 180f : 0f)
                    .setDuration(300L)
                    .setInterpolator(new PathInterpolator(0.22f, 0f, 0f, 1f))
                    .start();
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        if (binding == null) return;
        populateFeaturePlugins();
        // The panel clip was paused when the user left the home screen; pick it up again
        // instead of restarting it from the first frame.
        binding.panelMediaVideo.resumePlayback();
        // The glass switch may have been flipped while this screen was in the background.
        com.endiq.turtlelauncher.utils.anim.LiquidGlass.refresh(binding.getRoot());
        com.endiq.turtlelauncher.utils.anim.LayoutTuning.apply(binding.getRoot());
        // Group 16 asked for the direct editor before walking back here: open it once this
        // fragment's own view is attached and laid out.
        if (com.endiq.turtlelauncher.utils.anim.LayoutTuning.takeHome()) {
            layoutEditorTries = 0;
            binding.getRoot().post(layoutEditorStarter);
        }
    }

    @Override
    public void onPause() {
        // A hint bar left on the window would float over the next screen. Only the editor is
        // stopped; the hold-to-open-panel listeners come back for the next resume.
        if (binding != null) binding.getRoot().removeCallbacks(layoutEditorStarter);
        layoutEditorTries = 0;
        com.endiq.turtlelauncher.utils.anim.LayoutTuning.stop();
        super.onPause();
    }

    /**
     * Offers the three things that can happen to the launch panel media slot: pick a picture,
     * pick a clip, or clear whatever is shown. Both pickers open the system file picker, so
     * the file can come from the gallery, a download or any installed file app.
     */
    private void showPanelMediaChooser() {
        java.util.List<String> labels = new java.util.ArrayList<>();
        labels.add(getString(R.string.panel_media_pick_image));
        labels.add(getString(R.string.panel_media_pick_video));
        boolean hasVideo = false;
        if (BackgroundManager.getPanelMedia() != null) {
            labels.add(getString(R.string.panel_media_remove));
            hasVideo = BackgroundManager.PANEL_MEDIA_VIDEO.equals(BackgroundManager.getPanelMediaType());
            if (hasVideo) {
                labels.add(getString(BackgroundManager.isPanelMediaMuted()
                        ? R.string.panel_media_unmute
                        : R.string.panel_media_mute));
            }
        }
        new AlertDialog.Builder(requireContext(), R.style.CustomAlertDialogTheme)
                .setTitle(R.string.panel_media_pick_title)
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    if (which == 0) {
                        panelImagePicker.launch(new String[]{"image/*"});
                    } else if (which == 1) {
                        panelVideoPicker.launch("video/*");
                    } else if (which == 2) {
                        BackgroundManager.setPanelMedia(null, null);
                        refreshPanelMedia();
                        Toast.makeText(requireContext(), R.string.panel_media_removed, Toast.LENGTH_SHORT).show();
                    } else {
                        boolean muted = !BackgroundManager.isPanelMediaMuted();
                        BackgroundManager.setPanelMediaMuted(muted);
                        refreshPanelMedia();
                        Toast.makeText(requireContext(),
                                muted ? R.string.panel_media_mute_done : R.string.panel_media_unmute_done,
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Copies the picked file into the background folder, then shows it in the panel. */
    private void importPanelMedia(Uri uri, boolean video) {
        // Snapshot the context: the fragment may be detached by the time the copy ends.
        android.content.Context appContext = requireContext().getApplicationContext();
        Task.runTask(() -> BackgroundManager.importPanelMedia(appContext, uri, video))
                .ended(TaskExecutors.getAndroidUI(), file -> {
                    if (file == null || !isAdded()) return;
                    refreshPanelMedia();
                    Toast.makeText(requireContext(), getString(
                            video ? R.string.panel_media_video_selected : R.string.panel_media_image_selected,
                            file.getName()), Toast.LENGTH_SHORT).show();
                })
                .onThrowable(TaskExecutors.getAndroidUI(), error -> {
                    if (!isAdded()) return;
                    Toast.makeText(requireContext(),
                            getString(R.string.panel_media_failed, String.valueOf(error.getMessage())),
                            Toast.LENGTH_LONG).show();
                })
                .execute();
    }

    /** Shows the stored picture or clip in the panel, or the empty-state outline. */
    private void refreshPanelMedia() {
        if (binding == null) return;
        binding.panelMediaVideo.stopPlayback();
        binding.panelMediaVideo.setVisibility(View.GONE);
        binding.panelMediaImage.setVisibility(View.GONE);

        java.io.File media = BackgroundManager.getPanelMedia();
        String type = BackgroundManager.getPanelMediaType();
        if (media == null || type == null) {
            binding.panelMediaEmpty.setVisibility(View.VISIBLE);
            return;
        }

        binding.panelMediaEmpty.setVisibility(View.GONE);
        if (BackgroundManager.PANEL_MEDIA_VIDEO.equals(type)) {
            binding.panelMediaVideo.setVisibility(View.VISIBLE);
            // The panel clip has its own mute flag: muting the wallpaper clip leaves this one alone.
            binding.panelMediaVideo.setMuted(BackgroundManager.isPanelMediaMuted());
            // The panel clip keeps its own soundtrack level, set in Custom background.
            binding.panelMediaVideo.setVolumePercent(BackgroundManager.getPanelMediaVolume());
            binding.panelMediaVideo.play(media, true);
        } else {
            binding.panelMediaImage.setVisibility(View.VISIBLE);
            com.bumptech.glide.Glide.with(this).load(media).centerCrop().into(binding.panelMediaImage);
        }
    }

    private void populateFeaturePlugins() {
        java.util.List<com.endiq.turtlelauncher.plugins.feature.FeaturePlugin> plugins =
                com.endiq.turtlelauncher.plugins.feature.FeaturePluginManager.getFeaturePluginList();
        binding.featurePluginsContainer.removeAllViews();
        if (plugins.isEmpty()) {
            binding.featurePluginsContainer.setVisibility(View.GONE);
            return;
        }
        binding.featurePluginsContainer.setVisibility(View.VISIBLE);
        android.content.pm.PackageManager packageManager = requireContext().getPackageManager();
        for (com.endiq.turtlelauncher.plugins.feature.FeaturePlugin plugin : plugins) {
            View row = getLayoutInflater().inflate(R.layout.item_feature_plugin, binding.featurePluginsContainer, false);
            android.widget.ImageView icon = row.findViewById(R.id.feature_plugin_icon);
            android.widget.TextView title = row.findViewById(R.id.feature_plugin_title);
            android.widget.TextView desc = row.findViewById(R.id.feature_plugin_desc);

            title.setText(plugin.getDisplayName());
            if (plugin.getDescription().isEmpty()) {
                desc.setVisibility(View.GONE);
            } else {
                desc.setText(plugin.getDescription());
            }
            try {
                icon.setImageDrawable(packageManager.getApplicationIcon(plugin.getApplicationInfo()));
            } catch (Exception ignored) {
                icon.setImageResource(R.drawable.ic_puzzle_piece);
            }

            row.setOnClickListener(v -> {
                Intent launchIntent = packageManager.getLaunchIntentForPackage(plugin.getPackageName());
                if (launchIntent != null) {
                    try {
                        startActivity(launchIntent);
                    } catch (Exception e) {
                        Toast.makeText(requireContext(), plugin.getPackageName(), Toast.LENGTH_LONG).show();
                    }
                }
            });

            binding.featurePluginsContainer.addView(row);
        }
    }

    private void refreshCurrentVersion() {
        // Reached via TaskExecutors.runInUIThread (a plain Handler post) from the
        // RefreshVersionsEvent subscriber below, so it can run after onStop()
        // unregistered EventBus - and even after the Activity was destroyed.
        // Touching the dead UI then crashes inside Glide ("You cannot start a
        // load for a destroyed activity" from VersionIconUtils). Note binding is
        // never nulled in this fragment, so a binding==null check is not enough.
        if (binding == null || !isAdded()) return;
        android.app.Activity activity = getActivity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        Version version = VersionsManager.INSTANCE.getCurrentVersion();

        int versionInfoVisibility;
        if (version != null) {
            binding.versionName.setText(version.getVersionName());
            VersionInfo versionInfo = version.getVersionInfo();
            if (versionInfo != null) {
                binding.versionInfo.setText(versionInfo.getInfoString());
                versionInfoVisibility = View.VISIBLE;
            } else versionInfoVisibility = View.GONE;

            new VersionIconUtils(version).start(binding.versionIcon);
            binding.managerProfileButton.setVisibility(View.VISIBLE);
        } else {
            binding.versionName.setText(R.string.version_no_versions);
            binding.managerProfileButton.setVisibility(View.GONE);
            versionInfoVisibility = View.GONE;
        }
        binding.versionInfo.setVisibility(versionInfoVisibility);
    }

    @Subscribe()
    public void event(RefreshVersionsEvent event) {
        if (event.getMode() == END) {
            TaskExecutors.runInUIThread(this::refreshCurrentVersion);
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void event(AccountUpdateEvent event) {
        refreshAccountButton();
    }

    /** Applies the panel clip's own mute flag to the player that is already running. */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void event(com.endiq.turtlelauncher.event.value.VideoSoundChangeEvent event) {
        if (binding == null) return;
        binding.panelMediaVideo.setMuted(BackgroundManager.isPanelMediaMuted());
        binding.panelMediaVideo.setVolumePercent(BackgroundManager.getPanelMediaVolume());
    }

    /**
     * Loads the current account's avatar into the top bar's account button, same source
     * (SkinLoader) and fallback (ic_add when no account is set yet) as the old view_account
     * card's AccountViewWrapper used, just without the name/type text an icon-only top-bar
     * button has no room for.
     */
    private void refreshAccountButton() {
        // Also dispatched from an EventBus subscriber; requireContext() below
        // would throw if the fragment is no longer attached.
        if (binding == null || !isAdded()) return;
        MinecraftAccount account = AccountsManager.INSTANCE.getCurrentAccount();
        if (account == null) {
            binding.topBarAccountButton.setImageTintList(
                ContextCompat.getColorStateList(requireContext(), R.color.turtle_text_secondary));
            binding.topBarAccountButton.setImageDrawable(ContextCompat.getDrawable(requireContext(), R.drawable.ic_add));
            return;
        }
        try {
            binding.topBarAccountButton.setImageTintList(null);
            binding.topBarAccountButton.setImageDrawable(
                SkinLoader.getAvatarDrawable(requireContext(), account, (int) Tools.dpToPx(22f))
            );
        } catch (Exception e) {
            Logging.e("MainMenuFragment", "Failed to load avatar.", e);
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        EventBus.getDefault().register(this);
        ProgressKeeper.addTaskCountListener(tasksBadgeListener);
    }

    @Override
    public void onStop() {
        super.onStop();
        EventBus.getDefault().unregister(this);
        ProgressKeeper.removeTaskCountListener(tasksBadgeListener);
        if (binding != null) binding.panelMediaVideo.pausePlayback();
    }

    private void updateTasksBadge(int taskCount) {
        TaskExecutors.runInUIThread(() -> {
            if (binding == null) return;
            android.widget.TextView badge = binding.topBarTasksBadge;
            if (taskCount > 0) {
                badge.setText(String.valueOf(taskCount));
                badge.setVisibility(View.VISIBLE);
            } else {
                badge.setVisibility(View.GONE);
            }
        });
    }

    /**
     * Shows every task ProgressKeeper currently knows about (downloads, login, mod
     * checking, JRE/runtime unpacking, etc - anything routed through ProgressKeeper.submitProgress,
     * regardless of which fixed key it uses) in a simple on-demand dialog, replacing the
     * old always-visible bottom ProgressLayout bar.
     */
    private void showRunningTasksDialog() {
        com.endiq.turtlelauncher.databinding.DialogRunningTasksBinding dialogBinding =
                com.endiq.turtlelauncher.databinding.DialogRunningTasksBinding.inflate(getLayoutInflater());

        java.util.Map<String, com.endiq.mcgui.TextProgressBar> rowsByKey = new java.util.HashMap<>();
        android.os.Handler refreshHandler = TaskExecutors.getUIHandler();
        Runnable[] refreshRunnableHolder = new Runnable[1];

        refreshRunnableHolder[0] = () -> {
            if (!isAdded()) return; // fragment detached - stop polling, dialog will be dismissed with it

            java.util.List<ProgressKeeper.Snapshot> snapshots = ProgressKeeper.getSnapshots();
            dialogBinding.tasksDialogEmpty.setVisibility(snapshots.isEmpty() ? View.VISIBLE : View.GONE);

            java.util.Set<String> stillRunning = new java.util.HashSet<>();
            for (ProgressKeeper.Snapshot snapshot : snapshots) {
                stillRunning.add(snapshot.progressKey);
                com.endiq.mcgui.TextProgressBar row = rowsByKey.get(snapshot.progressKey);
                if (row == null) {
                    row = new com.endiq.mcgui.TextProgressBar(requireContext());
                    row.setTextPadding(getResources().getDimensionPixelOffset(R.dimen._6sdp));
                    android.widget.LinearLayout.LayoutParams params = new android.widget.LinearLayout.LayoutParams(
                            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                            getResources().getDimensionPixelOffset(R.dimen._24sdp));
                    params.bottomMargin = getResources().getDimensionPixelOffset(R.dimen._6sdp);
                    dialogBinding.tasksDialogList.addView(row, params);
                    rowsByKey.put(snapshot.progressKey, row);
                }
                row.setProgress(Math.max(snapshot.progress, 0));
                row.setText(describeSnapshot(snapshot));
            }

            java.util.Iterator<java.util.Map.Entry<String, com.endiq.mcgui.TextProgressBar>> it = rowsByKey.entrySet().iterator();
            while (it.hasNext()) {
                java.util.Map.Entry<String, com.endiq.mcgui.TextProgressBar> entry = it.next();
                if (!stillRunning.contains(entry.getKey())) {
                    dialogBinding.tasksDialogList.removeView(entry.getValue());
                    it.remove();
                }
            }

            refreshHandler.postDelayed(refreshRunnableHolder[0], 400);
        };
        refreshRunnableHolder[0].run();

        new AlertDialog.Builder(requireContext(), R.style.CustomAlertDialogTheme)
                .setView(dialogBinding.getRoot())
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener(d -> refreshHandler.removeCallbacks(refreshRunnableHolder[0]))
                .show();
    }

    private String describeSnapshot(ProgressKeeper.Snapshot snapshot) {
        try {
            if (snapshot.resid != -1) return getString(snapshot.resid, snapshot.varArg);
            if (snapshot.varArg.length > 0 && snapshot.varArg[0] != null) return (String) snapshot.varArg[0];
        } catch (Throwable t) {
            // A snapshot with the wrong arguments simply renders as an empty line; log it so a
            // consistently blank progress row can be traced back to its producer.
            Logging.d("MainMenu", "Could not format the progress snapshot", t);
        }
        return "";
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(requireContext(), url, Toast.LENGTH_LONG).show();
        }
    }

    private void runInstallerWithConfirmation(boolean isCustomArgs) {
        if (ProgressKeeper.getTaskCount() == 0)
            Tools.installMod(requireActivity(), isCustomArgs);
        else
            Toast.makeText(requireContext(), R.string.tasks_ongoing, Toast.LENGTH_LONG).show();
    }

    private void importModpackFromUri(Uri uri) {
        // Snapshot the context up front: requireContext() from the worker thread -
        // or from the error toast posted after it - crashes if the user navigated
        // away mid-copy ("not attached to a context").
        android.content.Context appContext = requireContext().getApplicationContext();
        TaskExecutors.getDefault().execute(() -> {
            try {
                java.io.File copiedFile = FileTools.copyFileInBackground(appContext, uri, PathManager.DIR_CACHE_STRING);
                EventBus.getDefault().post(new InstallLocalModpackEvent(new InstallExtra(true, copiedFile.getAbsolutePath())));
            } catch (Exception e) {
                TaskExecutors.runInUIThread(() ->
                    Toast.makeText(appContext, R.string.modpack_install_download_failed, Toast.LENGTH_LONG).show());
            }
        });
    }

    @Override
    public void slideIn(AnimPlayer animPlayer) {
        // The two big content panels take the configured screen transition, one beat
        // apart. Chrome (app bar, rail, footer) fades instead of sliding the full
        // screen height, and still arrives in sequence so the screen assembles itself.
        com.endiq.turtlelauncher.utils.anim.TurtleTransitions.stagger(
                animPlayer,
                java.util.Arrays.asList(binding.launcherMenu, binding.playLayout),
                55L);
        addDelayed(animPlayer, binding.homeTopBar, Animations.BounceEnlarge, 0L);
        // The dock is a glass surface like the panels, so it falls into place with a spring.
        addDelayed(animPlayer, binding.quickActionsRail, Animations.BounceEnlarge, 55L);
        addDelayed(animPlayer, binding.launcherFooter, Animations.FadeIn, 165L);
        animPlayer.apply(new AnimPlayer.Entry(binding.playButtonsLayout, Animations.BounceEnlarge));
    }

    @Override
    public void slideOut(AnimPlayer animPlayer) {
        animPlayer.apply(new AnimPlayer.Entry(binding.launcherMenu, TurtleTransitions.exit()))
                .apply(new AnimPlayer.Entry(binding.playLayout, TurtleTransitions.exit()))
                .apply(new AnimPlayer.Entry(binding.playButtonsLayout, Animations.BounceShrink));
        addDelayed(animPlayer, binding.homeTopBar, Animations.FadeOut, 0L);
        addDelayed(animPlayer, binding.quickActionsRail, Animations.FadeOut, 20L);
        addDelayed(animPlayer, binding.launcherFooter, Animations.FadeOut, 40L);
    }

    /** Adds [animations] for [view], delayed so several entries form one sequence. */
    private static void addDelayed(AnimPlayer player, android.view.View view,
                                   Animations animations, long delayMs) {
        android.animation.Animator[] animators =
                animations.getAnimator().getAnimators(view);
        for (android.animation.Animator animator : animators) {
            animator.setStartDelay(delayMs);
        }
        player.addAll(animators);
    }
}
