package com.endiq.turtlelauncher.ui.activity;

import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.endiq.turtlelauncher.context.AccessibilityHelper;
import com.endiq.turtlelauncher.context.ContextExecutor;
import com.endiq.turtlelauncher.context.LocaleHelper;
import com.endiq.turtlelauncher.event.single.LauncherIgnoreNotchEvent;
import com.endiq.turtlelauncher.feature.accounts.AccountsManager;
import com.endiq.turtlelauncher.feature.customprofilepath.ProfilePathManager;
import com.endiq.turtlelauncher.feature.log.Logging;
import com.endiq.turtlelauncher.plugins.PluginLoader;
import com.endiq.turtlelauncher.renderer.Renderers;
import com.endiq.turtlelauncher.setting.AllSettings;
import com.endiq.turtlelauncher.task.TaskExecutors;
import com.endiq.turtlelauncher.utils.StoragePermissionsUtils;

import net.endiq.launcher.MissingStorageActivity;
import net.endiq.launcher.Tools;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;

public abstract class BaseActivity extends AppCompatActivity {

    private static final long PERMISSION_RECHECK_DEBOUNCE_MS = 1500L;
    private long lastPermissionCheckElapsedMs = -PERMISSION_RECHECK_DEBOUNCE_MS;

    @Override
    protected void attachBaseContext(Context newBase) {
        // Locale first, then the type scale: the configuration copy keeps the locale, and the
        // font multiplier stacks on top of the device's own font scale instead of replacing it.
        super.attachBaseContext(com.endiq.turtlelauncher.feature.theme.Appearance.INSTANCE.wrapTextScale(
                AccessibilityHelper.wrapContext(LocaleHelper.Companion.setLocale(newBase))));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LocaleHelper.Companion.setLocale(this);
        AccessibilityHelper.applyHighContrastOverlay(this);
        AccessibilityHelper.applyFontFamilyOverride(this);
        Tools.setFullscreen(this);
        Tools.updateWindowSize(this);

        checkStoragePermissions(true);
        // Load the renderer.
        Renderers.INSTANCE.init(false);
        // Load the plugin.
        PluginLoader.loadAllPlugins(this, false);
        // Refresh the game path.
        ProfilePathManager.INSTANCE.refreshPath();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ContextExecutor.setActivity(this);
        if (!Tools.checkStorageRoot()) {
            startActivity(new Intent(this, MissingStorageActivity.class));
            finish();
            return;
        }

        checkStoragePermissions(false);

        TaskExecutors.getDefault().execute(AccountsManager.INSTANCE::reload);
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        Tools.setFullscreen(this);
        Tools.ignoreNotch(shouldIgnoreNotch(),this);
        // Install the shared list motion on activity-level lists (Splash, Launcher) and
        // on any fragment lists whose view was created after BaseFragment.onStart().
        com.endiq.turtlelauncher.utils.anim.TurtleTransitions.installMotion(getWindow().getDecorView());
        // Frame health for this window: adaptive motion + UI thread priority.
        com.endiq.turtlelauncher.utils.anim.MotionGovernor.onResume();
        // Traverse the whole window so cards added by pagers, RecyclerViews, AI and mod/download
        // screens receive the same frosted glass even when they were not in the first layout pass.
        com.endiq.turtlelauncher.utils.anim.LiquidGlass.refresh(getWindow().getDecorView());
    }

    @Override
    protected void onPause() {
        com.endiq.turtlelauncher.utils.anim.LiquidGlass.pause(getWindow().getDecorView());
        super.onPause();
        // Stop the frame sampler and hand the main thread its normal priority back.
        com.endiq.turtlelauncher.utils.anim.MotionGovernor.onPause();
    }

    @Override
    protected void onDestroy() {
        com.endiq.turtlelauncher.utils.anim.LiquidGlass.dispose(getWindow().getDecorView());
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Tools.getDisplayMetrics(this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        EventBus.getDefault().register(this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        EventBus.getDefault().unregister(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Tools.setFullscreen(this);
    }

    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode, @NonNull Configuration newConfig) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig);
        Tools.setFullscreen(this);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            Logging.w("BaseActivity", getClass().getSimpleName() + " received onTrimMemory(" + level + ")");
        }
    }

    @Subscribe
    public void event(LauncherIgnoreNotchEvent event) {
        Tools.ignoreNotch(shouldIgnoreNotch(),this);
    }

    /** @return Whether or not the notch should be ignored */
    public boolean shouldIgnoreNotch() {
        return AllSettings.getIgnoreNotchLauncher().getValue();
    }

    private void checkStoragePermissions(boolean force) {
        if (force) {
            lastPermissionCheckElapsedMs = SystemClock.elapsedRealtime();
            StoragePermissionsUtils.checkPermissions(this);
            return;
        }

        long now = SystemClock.elapsedRealtime();
        if (now - lastPermissionCheckElapsedMs < PERMISSION_RECHECK_DEBOUNCE_MS) return;
        lastPermissionCheckElapsedMs = now;

        TaskExecutors.getDefault().execute(() -> StoragePermissionsUtils.checkPermissions(this));
    }
}
