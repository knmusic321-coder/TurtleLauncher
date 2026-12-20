package com.endiq.turtlelauncher.setting

import com.endiq.turtlelauncher.context.ContextExecutor
import com.endiq.turtlelauncher.setting.unit.BooleanSettingUnit
import com.endiq.turtlelauncher.setting.unit.FloatSettingUnit
import com.endiq.turtlelauncher.setting.unit.IntSettingUnit
import com.endiq.turtlelauncher.setting.unit.LongSettingUnit
import com.endiq.turtlelauncher.setting.unit.StringSettingUnit
import com.endiq.turtlelauncher.utils.path.PathManager
import net.endiq.launcher.Tools
import net.endiq.launcher.prefs.LauncherPreferences


class AllSettings {
    companion object {
        /** Address typed in the home screen server card; blank hides the status lines. */
        @JvmStatic val serverInfoAddress = StringSettingUnit("serverInfoAddress", "")

        // ── Music ──────────────────────────────────────────────────────────────
        @JvmStatic val musicEnabled = BooleanSettingUnit("musicEnabled", false)
        @JvmStatic val musicVolume = IntSettingUnit("musicVolume", 55)
        /** One of MusicManager.Scope.name: FULL_GAME, ONLY_STARTUP, ONLY_LAUNCHER. */
        @JvmStatic val musicPlaybackScope = StringSettingUnit("musicPlaybackScope", "ONLY_LAUNCHER")
        @JvmStatic val musicSelectedTrackId = StringSettingUnit("musicSelectedTrackId", "")
        /** JSON array of saved tracks - see MusicManager for the (de)serialization. */
        @JvmStatic val musicPlaylistJson = StringSettingUnit("musicPlaylistJson", "[]")

        // ── Discord ────────────────────────────────────────────────────────────
        /** Master switch - when off, the SDK is never started/published and any live activity is cleared. */
        @JvmStatic val discordRpcPresenceEnabled = BooleanSettingUnit("discordRpcPresenceEnabled", true)
        @JvmStatic val discordRpcName = StringSettingUnit("discordRpcName", "Turtle Launcher")
        @JvmStatic val discordRpcDetails = StringSettingUnit("discordRpcDetails", "Playing {version}")
        @JvmStatic val discordRpcState = StringSettingUnit("discordRpcState", "Launched with Turtle Launcher")
        @JvmStatic val discordRpcShowElapsed = BooleanSettingUnit("discordRpcShowElapsed", true)
        /** Optional override; defaults to Turtle Launcher's own registered application id. */
        @JvmStatic val discordRpcApplicationId = StringSettingUnit("discordRpcApplicationId", "")
        @JvmStatic val discordRpcLargeImage = StringSettingUnit("discordRpcLargeImage", "")
        @JvmStatic val discordRpcLargeText = StringSettingUnit("discordRpcLargeText", "Turtle Launcher")
        @JvmStatic val discordRpcSmallImage = StringSettingUnit("discordRpcSmallImage", "")
        @JvmStatic val discordRpcSmallText = StringSettingUnit("discordRpcSmallText", "")
        /** Discord activity type: 0 Playing, 1 Streaming, 2 Listening, 3 Watching, 5 Competing. */
        @JvmStatic val discordRpcType = StringSettingUnit("discordRpcType", "0")
        /** Up to two Rich Presence buttons (labels) with their click-through URLs. */
        @JvmStatic val discordRpcButton1 = StringSettingUnit("discordRpcButton1", "")
        @JvmStatic val discordRpcButton1Url = StringSettingUnit("discordRpcButton1Url", "")
        @JvmStatic val discordRpcButton2 = StringSettingUnit("discordRpcButton2", "")
        @JvmStatic val discordRpcButton2Url = StringSettingUnit("discordRpcButton2Url", "")

        // ── Friends / social ───────────────────────────────────────────────────
        /**
         * Redirect URI used by the Discord account-linking flow. Must match, character for
         * character, one of the OAuth2 redirects registered on the application in the
         * Discord Developer Portal. Blank = DiscordConfig.DEFAULT_REDIRECT_URI.
         */
        @JvmStatic val discordOAuthRedirectUri = StringSettingUnit("discordOAuthRedirectUri", "")
        /**
         * Space-separated OAuth2 scopes. Blank = DiscordConfig.DEFAULT_SCOPES. Editable
         * because `relationships.read` (needed to *list* Discord friends) is a scope Discord
         * has to grant the application - see DiscordOAuthClient.
         */
        @JvmStatic val discordOAuthScopes = StringSettingUnit("discordOAuthScopes", "")
        /** Message/request notifications from the Friends feature. */
        @JvmStatic val socialNotificationsEnabled = BooleanSettingUnit("socialNotificationsEnabled", true)
        /** Whether a notification includes the message text or just the sender. */
        @JvmStatic val socialNotificationPreview = BooleanSettingUnit("socialNotificationPreview", true)
        /** Global push-to-talk preference for party voice (per-lobby state lives in VoiceManager). */
        @JvmStatic val socialPushToTalk = BooleanSettingUnit("socialPushToTalk", false)
        /** Noise-suppression preference; only applied when the SDK exposes it. */
        @JvmStatic val socialNoiseSuppression = BooleanSettingUnit("socialNoiseSuppression", false)

        // ── Video ──────────────────────────────────────────────────────────────
        @JvmStatic val renderer = StringSettingUnit("renderer", "4b4b8e4b-083d-429c-97e1-5e8239b6dc17")
        @JvmStatic val driver   = StringSettingUnit("driver", "Turnip")
        @JvmStatic val preferOpenGLBackend = BooleanSettingUnit("preferOpenGLBackend", true)
        @JvmStatic val lwjglCompatMode = StringSettingUnit("lwjglCompatMode", "auto")

        // ── Advanced Renderer Settings ────────────────────────────────────────────
        @JvmStatic val rendererShaderCacheEnabled = BooleanSettingUnit("rendererShaderCacheEnabled", true)
        /** Extra renderer-selection/env-var logging to the in-app log, for diagnosing a
         *  renderer that won't start. Not a rendering-internals debug layer - that would
         *  need support from the renderer libraries themselves, which this launcher can't add. */
        @JvmStatic val rendererDebugLogging = BooleanSettingUnit("rendererDebugLogging", false)
        /** LIBGL_BATCH: batches GL calls instead of issuing them one at a time. */
        @JvmStatic val jniBatching              = BooleanSettingUnit("jniBatching", true)
        @JvmStatic val jniCachedReferences       = BooleanSettingUnit("jniCachedReferences", true)
        /** LIBGL_RECYCLEFBO: reuses framebuffer objects instead of allocating/freeing new ones. */
        @JvmStatic val nativeObjectPooling       = BooleanSettingUnit("nativeObjectPooling", true)
        /** LIBGL_SKIPTEXCOPIES: skips a redundant texture copy libgl4es otherwise does on
         *  certain upload paths, cutting the number of native calls made per frame. */
        @JvmStatic val reducedJniCalls           = BooleanSettingUnit("reducedJniCalls", true)

        @JvmStatic val ignoreNotch              = BooleanSettingUnit("ignoreNotch", true)
        @JvmStatic val ignoreNotchLauncher      = BooleanSettingUnit("ignoreNotchLauncher", true)
        @JvmStatic val resolutionRatio          = IntSettingUnit("resolutionRatio", 100)
        @JvmStatic val sustainedPerformance     = BooleanSettingUnit("sustainedPerformance", false)
        /** Follow the Game Mode (12+) the user picks in the system's game dashboard. */
        @JvmStatic val gameModeApi              = BooleanSettingUnit("gameModeApi", false)
        @JvmStatic val alternateSurface         = BooleanSettingUnit("alternate_surface", false)
        @JvmStatic val forceVsync               = BooleanSettingUnit("force_vsync", false)
        @JvmStatic val vsyncInZink              = BooleanSettingUnit("vsync_in_zink", false)
        @JvmStatic val adaptiveVsync            = BooleanSettingUnit("adaptive_vsync", false)
        @JvmStatic val lowLatencyFrontBuffer    = BooleanSettingUnit("low_latency_rendering", false)
        @JvmStatic val zinkPreferSystemDriver   = BooleanSettingUnit("zinkPreferSystemDriver", false)

        /** Auto Settings Optimizer: automatically tunes renderer/driver, RAM allocation, resolution scale, and FPS boost flags for this device at launch. */
        @JvmStatic val autoSettingsOptimizer    = BooleanSettingUnit("autoSettingsOptimizer", true)

        /**
         * Result of the last on-device GPU benchmark, stored as "score|timestampMs".
         * Empty means "never run". AutoSettingsOptimizer reads the score to pick a
         * resolution level; without it the picker falls back to the RAM tier.
         */
        @JvmStatic val lastGraphicsBenchmark    = StringSettingUnit("lastGraphicsBenchmark", "")

        /** CPU/memory probe from the Phone settings benchmark, stored as "score|timestampMs". */
        @JvmStatic val lastDeviceBenchmark      = StringSettingUnit("lastDeviceBenchmark", "")

        /** Frame-pacing probe from the Optimization benchmark, stored as "score|timestampMs". */
        @JvmStatic val lastOptimizationBenchmark = StringSettingUnit("lastOptimizationBenchmark", "")

        // ── Control ───────────────────────────────────────────────────────────
        @JvmStatic val disableGestures          = BooleanSettingUnit("disableGestures", true)
        @JvmStatic val disableDoubleTap         = BooleanSettingUnit("disableDoubleTap", false)
        @JvmStatic val controlSwitcherEnabled   = BooleanSettingUnit("controlSwitcherEnabled", true)
        @JvmStatic val timeLongPressTrigger     = IntSettingUnit("timeLongPressTrigger", 300)
        @JvmStatic val buttonScale              = IntSettingUnit("buttonscale", 100)
        @JvmStatic val buttonAllCaps            = BooleanSettingUnit("buttonAllCaps", false)
        @JvmStatic val mouseScale               = IntSettingUnit("mousescale", 100)
        @JvmStatic val mouseSpeed               = IntSettingUnit("mousespeed", 100)
        @JvmStatic val virtualMouseStart        = BooleanSettingUnit("mouse_start", true)
        @JvmStatic val customMouse              = StringSettingUnit("custom_mouse", "")

        // ── Logo ──────────────────────────────────────────────────────────────
        /** Filename under PathManager.DIR_CUSTOM_LOGO; Moonrise Stars is the fresh-install default. */
        @JvmStatic val selectedLogo             = StringSettingUnit("selected_logo", "0018-original-moonrise-stars.png")
        /** Whether the bundled logo pack (assets/logo_pack.zip) has already been
         *  extracted into PathManager.DIR_CUSTOM_LOGO. Extraction happens once,
         *  lazily, the first time LogoPickerFragment is opened. Key is suffixed
         *  with a version since the bundled pack's contents have changed more than
         *  once - bumping it forces re-extraction (LogoPackUnpacker purges exactly
         *  the previous pack's files via its manifest) instead of silently leaving
         *  stale devices on an old set. */
        @JvmStatic val logoPackUnpacked         = BooleanSettingUnit("logo_pack_unpacked_v3", false)

        // ── Mouse & Keyboard (ported from Zalith Launcher 2's control settings) ──
        /** Zalith2 physicalMouseMode: when ON a connected physical mouse stays a normal
         *  Android pointer (absolute hover positioning); when OFF the launcher grabs it via
         *  pointer capture for raw relative input, like a PC game does. Wired in
         *  AndroidPointerCapture/MinecraftGLSurface. */
        @JvmStatic val physicalMouseMode        = BooleanSettingUnit("physicalMouseMode", true)
        /** Zalith2 mouseCaptureSensitivity (25..300): extra multiplier on look movement
         *  while the game has the mouse grabbed (in-game processor + captured pointer). */
        @JvmStatic val mouseCaptureSensitivity  = IntSettingUnit("mouseCaptureSensitivity", 100)
        /** Zalith2 hideMouse: don't draw the virtual cursor overlay; movement and clicks
         *  keep working. Wired in Touchpad.onDraw. */
        @JvmStatic val hideMouse                = BooleanSettingUnit("hideMouse", false)
        /** Zalith2 gestureTapMouseAction: mouse button sent by the quick-tap gesture
         *  ("left"/"right"). Wired in RightClickGesture (the tap gesture). */
        @JvmStatic val gestureTapMouseAction    = StringSettingUnit("gestureTapMouseAction", "right")
        /** Zalith2 gestureLongPressMouseAction: mouse button held by the long-press
         *  gesture ("left"/"right"). Wired in LeftClickGesture (the long-press gesture). */
        @JvmStatic val gestureLongPressMouseAction = StringSettingUnit("gestureLongPressMouseAction", "left")
        /** Zalith2 physicalKeyImeCode: Android KeyEvent keycode of a hardware-keyboard key
         *  that toggles the on-screen keyboard in game; -1 = unbound. Wired in
         *  MinecraftGLSurface.processKeyEvent. */
        @JvmStatic val physicalKeyImeCode       = IntSettingUnit("physicalKeyImeCode", -1)
        /** Zalith2 sdlAutoShowIme: on the SDL render path (MC 26.3+), whether the
         *  game showing a text field may auto-pop the soft keyboard. When OFF, the
         *  keyboard only opens on explicit launcher request (keyboard button).
         *  Read by SdlBridge.getSdlImeAutoShowEnabled. */
        @JvmStatic val sdlAutoShowIme            = BooleanSettingUnit("sdlAutoShowIme", true)
        /** Optional. CurseForge's v1 API requires a key (issued to registered apps by
         *  Overwolf/CurseForge Core) to resolve a mod's actual download URL from its
         *  project/file ID - there's no keyless path anymore, the old addons-ecs.forgesvc.net
         *  workaround third-party launchers used to use was shut down. Left blank, CurseForge
         *  modpack imports still install overrides + the correct mod loader, they just can't
         *  auto-download the mods themselves - see CurseForgeModPackInstallHelper. */
        @JvmStatic val curseForgeApiKey         = StringSettingUnit("curseforge_api_key", "")
        @JvmStatic val enableGyro               = BooleanSettingUnit("enableGyro", false)
        @JvmStatic val gyroSensitivity          = IntSettingUnit("gyroSensitivity", 100)
        @JvmStatic val gyroSampleRate           = IntSettingUnit("gyroSampleRate", 16)
        @JvmStatic val gyroSmoothing            = BooleanSettingUnit("gyroSmoothing", true)
        @JvmStatic val gyroInvertX              = BooleanSettingUnit("gyroInvertX", false)
        @JvmStatic val gyroInvertY              = BooleanSettingUnit("gyroInvertY", false)
        @JvmStatic val deadZoneScale            = IntSettingUnit("gamepad_deadzone_scale", 100)

        // ── Engine ────────────────────────────────────────────────────────────
        /**
         * Which runtime the Play button starts: `device` (the bundled Java engine, default) or
         * `horizon` (hand the launch to an installed Horizon engine app).
         * See [com.endiq.turtlelauncher.feature.engine.GameEngineManager].
         */
        @JvmStatic val gameEngine               = StringSettingUnit("gameEngine", "device")

        /** Package id of the Horizon engine app the user picked (blank = auto-detect). */
        @JvmStatic val horizonEnginePackage     = StringSettingUnit("horizonEnginePackage", "")

        /**
         * GitHub repository the built-in engine installer pulls Horizon Android builds from,
         * written as `owner/repository`. See
         * [com.endiq.turtlelauncher.feature.engine.HorizonEngineInstaller].
         */
        @JvmStatic val horizonEngineSource      =
            StringSettingUnit("horizonEngineSource", "Vasysik/horizon-android")

        /**
         * Bundled engine version whose update prompt the user dismissed ("Later"). Remembering it
         * keeps "always the latest engine" from turning into a dialog on every Play press.
         */
        @JvmStatic val horizonEngineUpdateSkipped =
            StringSettingUnit("horizonEngineUpdateSkipped", "")

        // ── Game ──────────────────────────────────────────────────────────────
        @JvmStatic val versionIsolation         = BooleanSettingUnit("versionIsolation", true)
        @JvmStatic val versionCustomInfo        = StringSettingUnit("versionCustomInfo", "TurtleLauncher")
        @JvmStatic val autoSetGameLanguage      = BooleanSettingUnit("autoSetGameLanguage", true)
        @JvmStatic val gameLanguageOverridden   = BooleanSettingUnit("gameLanguageOverridden", false)
        @JvmStatic val setGameLanguage          = StringSettingUnit("setGameLanguage", "system")
        @JvmStatic val selectRuntimeMode        = StringSettingUnit("selectRuntimeMode", "auto")
        @JvmStatic val javaArgs = StringSettingUnit(
            "javaArgs",
            // No MaxGCPauseMillis here: PerformancePolicy supplies the pause target
            // (50/100ms) via the FPS-boost args. The old stock preset pinned 4ms,
            // which keeps G1 cycling almost constantly (CPU burn + heat, worst on
            // low-end chips), and forced AlwaysPreTouch unconditionally, bypassing
            // the isPreTouchSafe() heap-share guard the framePacing toggle applies.
            // Stored copies of the old preset are migrated in
            // LauncherPreferences.loadPreferences().
            "-XX:+UseG1GC -XX:G1HeapRegionSize=32M " +
            "-XX:+UnlockExperimentalVMOptions -XX:G1NewSizePercent=40 -XX:G1ReservePercent=15 " +
            "-XX:+DisableExplicitGC -XX:+PerfDisableSharedMem -XX:+UseStringDeduplication"
        )
        @JvmStatic val ramAllocation = lazy {
            IntSettingUnit("allocation", LauncherPreferences.findBestRAMAllocation(ContextExecutor.getApplication()))
        }
        @JvmStatic val javaSandbox              = BooleanSettingUnit("java_sandbox", true)
        @JvmStatic val awtCanvasSizeCap         = IntSettingUnit("awtCanvasSizeCap", 720)
        @JvmStatic val autoCleanupEnabled       = BooleanSettingUnit("autoCleanupEnabled", true)
        @JvmStatic val localSkinServerEnabled   = BooleanSettingUnit("localSkinServerEnabled", true)
        @JvmStatic val localSkinServerLanVisible = BooleanSettingUnit("localSkinServerLanVisible", false)
        @JvmStatic val lastAutoCleanupTime      = LongSettingUnit("lastAutoCleanupTime", 0L)
        @JvmStatic val gameMenuShowMemory       = BooleanSettingUnit("gameMenuShowMemory", false)
        @JvmStatic val gameMenuShowNativeMemory = BooleanSettingUnit("gameMenuShowNativeMemory", false)
        @JvmStatic val gameMenuShowFPS          = BooleanSettingUnit("gameMenuShowFPS", true)
        @JvmStatic val gameMenuMemoryText       = StringSettingUnit("gameMenuMemoryText", "M:")
        @JvmStatic val gameMenuLocation         = StringSettingUnit("gameMenuLocation", "center")
        @JvmStatic val gameMenuInfoRefreshRate  = IntSettingUnit("gameMenuInfoRefreshRate", 250)
        @JvmStatic val gameMenuAlpha            = IntSettingUnit("gameMenuAlpha", 100)
        @JvmStatic val hudAlpha                 = IntSettingUnit("hudAlpha", 100)
        /** Dark Mode: enables the bundled "Turtle Dark GUI" resource pack so every
         *  in-game GUI/menu/container is darker. Toggled from the in-game menu's
         *  Debug tab; the pack is added to/removed from options.txt resourcePacks
         *  and an F3+T reload is auto-triggered so it applies immediately. */
        @JvmStatic val darkModeEnabled          = BooleanSettingUnit("darkModeEnabled", false)
        @JvmStatic val pvpOverlayPreset         = BooleanSettingUnit("pvpOverlayPreset", false)
        @JvmStatic val modConflictDetection     = BooleanSettingUnit("modConflictDetection", true)

        // ── Shizuku (privileged ADB/root integration) ──────────────────────────
        /** Master switch for the whole Shizuku/Sui integration (see feature/shizuku).
         *  When off, every entry point falls back to the unprivileged path as if Shizuku
         *  were not installed at all. Safe to leave on: nothing here needs Shizuku to work. */
        @JvmStatic val shizukuEnabled = BooleanSettingUnit("shizukuEnabled", true)
        /** Re-apply the privileged keep-alive tweaks (phantom-process limit, process
         *  priority) automatically at each game launch, not just when the button is pressed. */
        @JvmStatic val shizukuAutoPerformance = BooleanSettingUnit("shizukuAutoPerformance", true)
        /** Force-stop the apps in [shizukuKillPackages] before each game launch. */
        @JvmStatic val shizukuKillOnLaunch = BooleanSettingUnit("shizukuKillOnLaunch", false)
        /** JSON array of package names force-stopped before launch - see BackgroundAppKiller. */
        @JvmStatic val shizukuKillPackages = StringSettingUnit("shizukuKillPackages", "[]")
        /** JSON array of package names that are never force-stopped, whatever else is picked. */
        @JvmStatic val shizukuKillWhitelist = StringSettingUnit("shizukuKillWhitelist", "[]")

        // ── Launcher ──────────────────────────────────────────────────────────
        @JvmStatic val checkLibraries           = BooleanSettingUnit("checkLibraries", true)
        @JvmStatic val verifyManifest           = BooleanSettingUnit("verifyManifest", true)
        @JvmStatic val resourceImageCache       = BooleanSettingUnit("resourceImageCache", true)
        @JvmStatic val addFullResourceName      = BooleanSettingUnit("addFullResourceName", true)
        @JvmStatic val downloadSource           = StringSettingUnit("downloadSource", "default")
        @JvmStatic val maxDownloadThreads       = IntSettingUnit("maxDownloadThreads", 128)
        @JvmStatic val launcherTheme            = StringSettingUnit("launcherTheme", "dark")
        /** Built-in theme pack (see feature/theme/ThemePack.kt): overworld, nether, end,
         *  amethyst, redstone, vanilla_light. Painted through ThemeManager, so every Miuix
         *  surface, accent and the window chrome follow it. */
        @JvmStatic val launcherThemePack        = StringSettingUnit("launcherThemePack", "overworld")
        /** Optional accent override as "#RRGGBB"; blank means "use the pack's own accent". */
        @JvmStatic val launcherAccentColor      = StringSettingUnit("launcherAccentColor", "")
        /** Icon presentation pack: classic (Turtle artwork), minimal, pixel. */
        @JvmStatic val launcherIconPack         = StringSettingUnit("launcherIconPack", "classic")

        // ── Advanced appearance (Settings -> Launcher -> Advanced appearance) ───
        /** Corner multiplier in percent (40-180): how round cards, chips and dialogs are. */
        @JvmStatic val appearanceCornerScale    = IntSettingUnit("appearanceCornerScale", 100)
        /** Spacing rhythm: compact, comfortable, spacious. Multiplies every spacing token. */
        @JvmStatic val appearanceDensity        = StringSettingUnit("appearanceDensity", "comfortable")
        /** Type multiplier in percent (85-130), applied on top of the device font scale. */
        @JvmStatic val appearanceTextScale      = IntSettingUnit("appearanceTextScale", 100)
        /** Surface depth: flat, soft (shipped), elevated. */
        @JvmStatic val appearanceSurfaces       = StringSettingUnit("appearanceSurfaces", "soft")
        /** Outline and divider strength in percent (0-150). */
        @JvmStatic val appearanceOutline        = IntSettingUnit("appearanceOutline", 100)
        /** Contrast: normal or high (thicker ink, stronger dividers). */
        @JvmStatic val appearanceContrast       = StringSettingUnit("appearanceContrast", "normal")
        /** Motion budget: full, reduced, off. Scales every launcher-owned duration. */
        @JvmStatic val appearanceMotion         = StringSettingUnit("appearanceMotion", "full")
        /** Draw a soft accent halo behind primary buttons instead of a flat fill. */
        @JvmStatic val appearanceAccentGlow     = BooleanSettingUnit("appearanceAccentGlow", false)
        /** Language for the crash explainer: "auto" follows the launcher language, or "vi"/"en". */
        @JvmStatic val crashExplainerLanguage   = StringSettingUnit("crashExplainerLanguage", "auto")
        /** Translate a crash log into a plain-language explanation with fix suggestions. */
        @JvmStatic val crashExplainerEnabled    = BooleanSettingUnit("crashExplainerEnabled", true)
        /** Hash-keyed cache of mod-folder scans so a rescan only happens when jars change. */
        @JvmStatic val modScanCacheEnabled      = BooleanSettingUnit("modScanCacheEnabled", true)
        /** Warm the Java runtime libraries and the launch code paths while the launcher opens. */
        @JvmStatic val preloadJavaLibraries     = BooleanSettingUnit("preloadJavaLibraries", true)
        /** Warm the launcher's own launch path (JIT) so the first launch does not pay for it. */
        @JvmStatic val jitWarmupEnabled         = BooleanSettingUnit("jitWarmupEnabled", true)
        /** How many mod files are downloaded at the same time (1-4 lanes, 4 is the default). */
        @JvmStatic val parallelModDownloads     = IntSettingUnit("parallelModDownloads", 4)
        /** Launcher language: "system" or a Minecraft-style locale code ("pt_br", "ja_jp", ...)
         *  from R.array.all_game_language_value. See context/LocaleHelper.kt. */
        @JvmStatic val launcherLanguage         = StringSettingUnit("launcherLanguage", "system")
        @JvmStatic val animation                = BooleanSettingUnit("animation", true)
        @JvmStatic val animationSpeed           = IntSettingUnit("animationSpeed", 300)
        @JvmStatic val animationEnter           = StringSettingUnit("animationEnter", "slide_up")
        /** Screen exit animation - see com.endiq.turtlelauncher.utils.anim.ExitTransition. */
        @JvmStatic val animationExit            = StringSettingUnit("animationExit", "slide_up")
        /** Matched transition: the settings card you tap grows into the page (600 ms). Off by
         *  default, and only used by the settings hub and the settings icon in the top bar. */
        @JvmStatic val matchedTransition        = BooleanSettingUnit("matchedTransition", false)
        @JvmStatic val pageOpacity              = IntSettingUnit("pageOpacity", 100)
        // ── Liquid glass (Settings -> Liquid glass) ─────────────────────────────
        /** Draws the launcher's cards as panes of glass (utils/anim/GlassPaneDrawable). Read on
         *  every refresh of the home screen, so turning it on or off never closes the launcher. */
        @JvmStatic val liquidGlass              = BooleanSettingUnit("liquidGlass", false)
        /** Accessibility fallback for liquid glass: swaps the translucent, backdrop-blurred
         *  panes for a slightly opaque solid sheet, so text keeps a 4.5:1 contrast over a
         *  busy wallpaper and low-end devices skip the per-pixel lens pass. Off by default so
         *  the glass look is what people see first. */
        @JvmStatic val liquidGlassReduceTransparency = BooleanSettingUnit("liquidGlassReduceTransparency", false)
        /** Shape of the pane - see utils/anim/GlassPaneDrawable and
         *  ui/dialog/LiquidGlassDialog. */
        @JvmStatic val liquidGlassEdgeIntensity  = FloatSettingUnit("liquidGlassEdgeIntensity", 0.02f)
        @JvmStatic val liquidGlassRimIntensity   = FloatSettingUnit("liquidGlassRimIntensity", 0.08f)
        @JvmStatic val liquidGlassBaseIntensity  = FloatSettingUnit("liquidGlassBaseIntensity", 0.02f)
        @JvmStatic val liquidGlassEdgeDistance   = FloatSettingUnit("liquidGlassEdgeDistance", 0.2f)
        @JvmStatic val liquidGlassRimDistance     = FloatSettingUnit("liquidGlassRimDistance", 0.8f)
        @JvmStatic val liquidGlassBaseDistance   = FloatSettingUnit("liquidGlassBaseDistance", 0.15f)
        @JvmStatic val liquidGlassCornerBoost    = FloatSettingUnit("liquidGlassCornerBoost", 0.05f)
        @JvmStatic val liquidGlassBlurRadius     = FloatSettingUnit("liquidGlassBlurRadius", 7f)
        @JvmStatic val liquidGlassTintOpacity    = FloatSettingUnit("liquidGlassTintOpacity", 0.3f)
        /** Inverse-power falloff of the refraction band: 0 = a square bevel, 2 = the gravity
         *  lens profile the lens shader uses (most of the bend sits on the last few pixels). */
        @JvmStatic val liquidGlassFalloff        = FloatSettingUnit("liquidGlassFalloff", 2f)
        /** Chromatic dispersion at the rim: 0 = none, 0.25+ reads as a rainbow instead of glass. */
        @JvmStatic val liquidGlassDispersion     = FloatSettingUnit("liquidGlassDispersion", 0.12f)
        /** Strength of the normal-lit highlight that runs around the bevel. */
        @JvmStatic val liquidGlassSpecular       = FloatSettingUnit("liquidGlassSpecular", 0.55f)
        /** Brightness of the gloss band reflected off the front face. */
        @JvmStatic val liquidGlassGloss          = FloatSettingUnit("liquidGlassGloss", 0.35f)
        /** How far the sheen and the rim take the colour of the wallpaper behind them (0 = a
         *  plain white reflection, 1 = the glass mirrors the backdrop's own light). */
        @JvmStatic val liquidGlassReflection     = FloatSettingUnit("liquidGlassReflection", 0.55f)
        @JvmStatic val enableLogOutput          = BooleanSettingUnit("enableLogOutput", false)
        @JvmStatic val quitLauncher             = BooleanSettingUnit("quitLauncher", true)
        @JvmStatic val acceptPreReleaseUpdates  = BooleanSettingUnit("acceptPreReleaseUpdates", false)

        // ── Launcher frame health (Settings -> Optimization / Phone settings) ───
        /** Optimization: shorten the launcher's own animations when measured frame times
         *  show jank, and restore them once frames are clean again - see MotionGovernor. */
        @JvmStatic val adaptiveMotion           = BooleanSettingUnit("adaptiveMotion", true)
        /** Phone settings: run the launcher's UI thread at display priority while it is on
         *  screen, so background work cannot take frames from a tap - see MotionGovernor. */
        @JvmStatic val uiThreadPriority         = BooleanSettingUnit("uiThreadPriority", true)

        // ── TurtleLauncher Mod Auto-Maintenance ─────────────────────────────────
        /** Automatically fetch & install a mod's missing mandatory dependencies from Modrinth before launch. */
        @JvmStatic val autoDependencyInstall    = BooleanSettingUnit("autoDependencyInstall", true)
        /** Automatically check installed mods for newer Modrinth versions before launch and offer to update them. */
        @JvmStatic val autoModUpdateCheck       = BooleanSettingUnit("autoModUpdateCheck", true)
        @JvmStatic val performanceHeatmapEnabled = BooleanSettingUnit("performanceHeatmapEnabled", true)
        @JvmStatic val backgroundServiceOptimization = BooleanSettingUnit("backgroundServiceOptimization", true)

        // ── Experimental ──────────────────────────────────────────────────────
        @JvmStatic val dumpShaders              = BooleanSettingUnit("dump_shaders", false)
        @JvmStatic val bigCoreAffinity          = BooleanSettingUnit("bigCoreAffinity", false)
        /** Fast Boot: skips file checksum/manifest verification and the pre-launch RAM check dialog to launch faster. */
        @JvmStatic val fastBoot                 = BooleanSettingUnit("fastBoot", true)
        /** Class Data Sharing archive for the game JVM (Java 17+): reuses already-parsed classes across launches. */

        // ── TurtleLauncher Phone Settings: CPU ───────────────────────────────────
        /** Detect this device's core count via Runtime.availableProcessors() each launch
         *  (clamped to 1-16, falling back to 8 if the platform reports something bogus)
         *  and pass it through -XX:ActiveProcessorCount. Off only makes sense alongside
         *  manualCoreOverride. */
        @JvmStatic val autoDetectCores          = BooleanSettingUnit("autoDetectCores", true)
        /** Overrides autoDetectCores globally with manualCoreCount. */
        @JvmStatic val manualCoreOverride       = BooleanSettingUnit("manualCoreOverride", false)
        /** Core count used when manualCoreOverride (or a per-instance override) is active. */
        @JvmStatic val manualCoreCount          = IntSettingUnit("manualCoreCount", 8)
        /** When on, JREUtils checks the current version's VersionConfig.getCpuCoreOverride()
         *  (set from the version's own config editor) before falling back to the global
         *  manual/auto pick above. -1 on a version means "follow global". */
        @JvmStatic val perInstanceCpuOverride   = BooleanSettingUnit("perInstanceCpuOverride", false)
        /** Reveals the Thread Affinity / Scheduler Tuning switches below in Phone Settings. */
        @JvmStatic val advancedCpuTuning        = BooleanSettingUnit("advancedCpuTuning", false)
        /** Hints the native side (POJAV_SCHED_TUNING) to lower the JVM/render threads' nice
         *  value for steadier frame delivery under CPU contention, same env-var-handoff
         *  pattern as bigCoreAffinity's POJAV_BIG_CORE_AFFINITY above. */
        @JvmStatic val schedulerTuning          = BooleanSettingUnit("schedulerTuning", true)

        // ── TurtleLauncher Phone Settings: Memory ────────────────────────────────
        @JvmStatic val autoRamCalculator        = BooleanSettingUnit("autoRamCalculator", true)
        /** -Xms = -Xmx (reserve the full heap up front - fewer heap-resize GC pauses, more
         *  up-front RAM commit). Off allocates -Xms at half of -Xmx instead. */
        @JvmStatic val equalHeapSizes           = BooleanSettingUnit("equalHeapSizes", true)
        /** Quick RAM presets shown in Phone Settings; "custom" defers entirely to the Game
         *  Settings slider / autoRamCalculator above. */
        @JvmStatic val ramPreset                = StringSettingUnit("ramPreset", "high")
        @JvmStatic val memoryPressureMonitor    = BooleanSettingUnit("memoryPressureMonitor", false)
        /** Adds -Xlog:gc (JDK unified logging) to the launch args and appends a running
         *  pause-count/total-pause-time summary to the launcher log on exit. */
        @JvmStatic val gcStatistics              = BooleanSettingUnit("gcStatistics", false)
        /** What GcLearning measured per version+collector, as compact JSON. Automatic memory
         *  mode reads it before the next launch to size the heap from real sessions. */
        @JvmStatic val gcLearning                = StringSettingUnit("gcLearning", "")

        // ── TurtleLauncher FPS Boost ──────────────────────────────────────────
        /** Explicit maxFps=260 / V-Sync-off override, with rollback; adds -XX:+DisableExplicitGC. */
        @JvmStatic val unlimitedFps             = BooleanSettingUnit("unlimitedFps", false)
        /** Low-latency rendering: JVM string/compile optimizations */
        @JvmStatic val lowLatencyRendering      = BooleanSettingUnit("lowLatencyRendering", false)
        /** Vsync on + maxFps on the panel refresh at launch, so frames land on refresh ticks. */
        @JvmStatic val framePacing              = BooleanSettingUnit("framePacing", false)
        /** Drop frames when overloaded instead of queuing (reduces input lag) */
        @JvmStatic val frameSkipping            = BooleanSettingUnit("frameSkipping", false)
        /** Short GC pause target to avoid mid-frame GC stops */
        @JvmStatic val adaptiveFrameTiming      = BooleanSettingUnit("adaptiveFrameTiming", true)
        @JvmStatic val autoMemoryCleanup        = BooleanSettingUnit("autoMemoryCleanup", false)

        // ── TurtleLauncher v62 performance features (all default OFF) ─────────
        /** Dynamic Resolution Scaling: lowers the render resolution while live FPS is under the target and raises it when there is headroom. The Video resolution ratio is always the maximum. */
        @JvmStatic val dynamicResolutionScaling = BooleanSettingUnit("dynamicResolutionScaling", false)
        /** Target FPS for Dynamic Resolution Scaling, stored as a string for the list picker. */
        @JvmStatic val dynamicResolutionTargetFps = StringSettingUnit("dynamicResolutionTargetFps", "60")
        /** Frame Pacing Controller: vsync + refresh-matched cap + forced swap interval, so frames present on a steady rhythm (adds a few ms of latency). */
        @JvmStatic val framePacingController = BooleanSettingUnit("framePacingController", false)
        /** Memory Pre-warming: -XX:+AlwaysPreTouch touches the whole game heap during loading; skipped automatically when free RAM is low. */
        @JvmStatic val memoryPrewarm = BooleanSettingUnit("memoryPrewarm", false)
        /** GL Call Overhead Optimizer: GL4ES-only flags that skip GL error checks and use faster matrix math. */
        @JvmStatic val glCallOverheadOptimizer = BooleanSettingUnit("glCallOverheadOptimizer", false)
        /** Thermal Throttle Detector: lowers the render resolution before Android throttles the CPU/GPU and restores it when the device is cool again. */
        @JvmStatic val thermalThrottleDetector = BooleanSettingUnit("thermalThrottleDetector", false)
        /** GPU settings master switch: turns on every GPU optimization shown below it. */
        @JvmStatic val gpuFpsBoost = BooleanSettingUnit("gpuFpsBoost", false)
        /** Threaded GL (Mesa glthread): moves GL work to a second thread on Mesa renderers. */
        @JvmStatic val mesaGlThread = BooleanSettingUnit("mesaGlThread", false)
        /** Bigger shader cache: raises Mesa's on-disk shader cache limit to 1 GB. */
        @JvmStatic val biggerShaderCache = BooleanSettingUnit("biggerShaderCache", false)
        /** Zink lazy descriptors: ZINK_DESCRIPTORS=lazy, Zink renderer only. */
        @JvmStatic val zinkLazyDescriptors = BooleanSettingUnit("zinkLazyDescriptors", false)
        /** Lighter graphics preset: fast graphics, fewer particles, no entity shadows, lower render/simulation distance (reversible). */
        @JvmStatic val lighterGraphicsPreset = BooleanSettingUnit("lighterGraphicsPreset", false)
        /** Sustained performance + max refresh rate: highest panel refresh mode and sustained performance mode for the game window. */
        @JvmStatic val gpuSustainedMaxRefresh = BooleanSettingUnit("gpuSustainedMaxRefresh", false)

        // ── TurtleLauncher Renderer/Driver Plugin Updater ───────────────────────
        /** Automatically check for renderer/driver plugin updates from upstream sources on launcher start. */
        @JvmStatic val autoCheckPluginUpdates   = BooleanSettingUnit("autoCheckPluginUpdates", true)
        /** Timestamp (ms) of the last renderer/driver plugin update check, used for the 5-minute cooldown. */
        @JvmStatic val lastPluginUpdateCheck    = LongSettingUnit("lastPluginUpdateCheck", 0L)
        /** Last version evaluated by the auto optimizer; thermal checks are never skipped. */
        @JvmStatic val lastOptimizedVersion     = StringSettingUnit("lastOptimizedVersion", "")
        @JvmStatic val lastAutoGraphics = StringSettingUnit("lastAutoGraphics", "")
        @JvmStatic val lastAutoPerformanceProfile = StringSettingUnit("lastAutoPerformanceProfile", "")
        @JvmStatic val lastAutoRamAllocation    = IntSettingUnit("lastAutoRamAllocation", -1)

        // ── TurtleLauncher In-Game HUD Modules ───────────────────────────────────
        /** Clicks-per-second counter, tracked from the virtual left mouse button (attack). */
        @JvmStatic val showCpsHud                = BooleanSettingUnit("showCpsHud", true)
        /** Live WASD + Space key-press indicator. */
        @JvmStatic val showKeystrokesHud         = BooleanSettingUnit("showKeystrokesHud", true)
        /** Live left/right mouse-button-press indicator. */
        @JvmStatic val showMousestrokesHud       = BooleanSettingUnit("showMousestrokesHud", true)
        /** Session stopwatch — elapsed time since the current game session started. */
        @JvmStatic val showStopwatchHud          = BooleanSettingUnit("showStopwatchHud", false)
        /** Cumulative playtime across all sessions. */
        @JvmStatic val showPlaytimeHud           = BooleanSettingUnit("showPlaytimeHud", false)
        /** Battery percentage readout. */
        @JvmStatic val showSystemResourcesHud    = BooleanSettingUnit("showSystemResourcesHud", false)
        @JvmStatic val showTimeHud               = BooleanSettingUnit("showTimeHud", false)
        /** Game tweaks the launcher can really apply: a vanilla options.txt value or a bundled
         *  resource pack. See feature/GameTweaks. All default to OFF - they change how the game
         *  looks, so the user turns each one on on purpose. */
        @JvmStatic val tweakFullbright           = BooleanSettingUnit("tweakFullbright", false)
        @JvmStatic val tweakNoClouds             = BooleanSettingUnit("tweakNoClouds", false)
        @JvmStatic val tweakNoViewBobbing        = BooleanSettingUnit("tweakNoViewBobbing", false)
        @JvmStatic val tweakLowParticles         = BooleanSettingUnit("tweakLowParticles", false)
        @JvmStatic val tweakToggleSneak          = BooleanSettingUnit("tweakToggleSneak", false)
        @JvmStatic val tweakLowFire              = BooleanSettingUnit("tweakLowFire", false)
        @JvmStatic val tweakNoPumpkinBlur        = BooleanSettingUnit("tweakNoPumpkinBlur", false)
        @JvmStatic val tweakNoVignette           = BooleanSettingUnit("tweakNoVignette", false)

        /** Persisted cumulative playtime in milliseconds, across all sessions. */
        @JvmStatic val totalPlaytimeMs           = LongSettingUnit("totalPlaytimeMs", 0L)
        /** Per-day playtime buckets (JSON, "yyyy-MM-dd" -> ms) backing the home screen's weekly chart. */
        @JvmStatic val dailyPlaytimeJson         = StringSettingUnit("dailyPlaytimeJson", "")

        // ── Other ─────────────────────────────────────────────────────────────
        @JvmStatic val tcVibrateDuration        = IntSettingUnit("tcVibrateDuration", 100)
        @JvmStatic val currentAccount           = StringSettingUnit("currentAccount", "")
        @JvmStatic val launcherProfile          = StringSettingUnit("launcherProfile", "default")
        @JvmStatic val defaultCtrl              = StringSettingUnit("defaultCtrl", PathManager.FILE_CTRLDEF_FILE)
        @JvmStatic val defaultRuntime           = StringSettingUnit("defaultRuntime", "")
        @JvmStatic val notificationPermissionRequest       = BooleanSettingUnit("notification_permission_request", false)
        @JvmStatic val skipNotificationPermissionCheck     = BooleanSettingUnit("skipNotificationPermissionCheck", false)
        @JvmStatic val localAccountReminders    = BooleanSettingUnit("localAccountReminders", true)
        @JvmStatic val updateCheck              = LongSettingUnit("updateCheck", 0L)
        @JvmStatic val ignoreUpdate             = StringSettingUnit("ignoreUpdate", "")
        @JvmStatic val noticeCheck              = LongSettingUnit("noticeCheck", 0L)
        @JvmStatic val noticeNumbering          = IntSettingUnit("noticeNumbering", 0)
        @JvmStatic val noticeDefault            = BooleanSettingUnit("noticeDefault", false)

        @JvmStatic val whatsNewShownVersion     = StringSettingUnit("whatsNewShownVersion", "")

        /** Version whose in-game change notice has already been shown. */
        @JvmStatic val inGameNoticeShownVersion = StringSettingUnit("inGameNoticeShownVersion", "")
        /** New-feature tags the user already opened, stored as "<version>:<key>" (see
         *  feature/update/NewFeatures). */
        @JvmStatic val newFeaturesSeen          = StringSettingUnit("newFeaturesSeen", "")

        @JvmStatic val buttonSnapping           = BooleanSettingUnit("buttonSnapping", true)
        @JvmStatic val buttonSnappingDistance   = IntSettingUnit("buttonSnappingDistance", 8)
        @JvmStatic val hotbarType               = StringSettingUnit("hotbarType", "auto")
        @JvmStatic val hotbarWidth = lazy {
            IntSettingUnit("hotbarWidth", Tools.currentDisplayMetrics.widthPixels / 3)
        }
        @JvmStatic val hotbarHeight = lazy {
            IntSettingUnit("hotbarHeight", Tools.currentDisplayMetrics.heightPixels / 4)
        }

        // ── TurtleLauncher v10 ────────────────────────────────────────────────
        // HUD / performance
        @JvmStatic val backgroundAssetPrefetch  = BooleanSettingUnit("backgroundAssetPrefetch", true)
        @JvmStatic val smartWarmStart           = BooleanSettingUnit("smartWarmStart", true)
        @JvmStatic val autoCheckForUpdates      = BooleanSettingUnit("autoCheckForUpdates", true)
        @JvmStatic val hudModuleScale           = IntSettingUnit("hudModuleScale", 100)
        @JvmStatic val showRamGraphHud          = BooleanSettingUnit("showRamGraphHud", false)
        @JvmStatic val showPingHud              = BooleanSettingUnit("showPingHud", false)
        @JvmStatic val showScreenshotButtonHud  = BooleanSettingUnit("showScreenshotButtonHud", true)

        // Mods
        @JvmStatic val forgeConflictDetection   = BooleanSettingUnit("forgeConflictDetection", true)

        // Settings / UX
        @JvmStatic val settingsSearchHistory    = StringSettingUnit("settingsSearchHistory", "")
        @JvmStatic val resolutionAutoDetect     = BooleanSettingUnit("resolutionAutoDetect", false)
        @JvmStatic val compactMode              = BooleanSettingUnit("compactMode", false)
        @JvmStatic val leftHandedMode           = BooleanSettingUnit("leftHandedMode", false)
        @JvmStatic val fontScale                = IntSettingUnit("fontScale", 100)
        @JvmStatic val highContrastMode         = BooleanSettingUnit("highContrastMode", false)
        @JvmStatic val fontFamily               = StringSettingUnit("fontFamily", "default")

        @JvmStatic val recordingFrameRate       = IntSettingUnit("recordingFrameRate", 30)
        @JvmStatic val recordingBitrateMbps     = IntSettingUnit("recordingBitrateMbps", 8)
        @JvmStatic val recordingResolutionScale = IntSettingUnit("recordingResolutionScale", 100)
        @JvmStatic val recordingMaxDurationMin  = IntSettingUnit("recordingMaxDurationMin", 0) // 0 = unlimited
        @JvmStatic val recordingCaptureAudio    = BooleanSettingUnit("recordingCaptureAudio", true)
        @JvmStatic val customBackgroundPath     = StringSettingUnit("customBackgroundPath", "")
        @JvmStatic val customBackgroundIsVideo  = BooleanSettingUnit("customBackgroundIsVideo", false)
        @JvmStatic val iconPackPath             = StringSettingUnit("iconPackPath", "")

        // Diagnostics
        @JvmStatic val offlineModeFallback      = BooleanSettingUnit("offlineModeFallback", true)
        @JvmStatic val crashHistoryList         = StringSettingUnit("crashHistoryList", "[]")
        @JvmStatic val customCrashRules         = StringSettingUnit("customCrashRules", "[]")
        @JvmStatic val anrDetectorEnabled       = BooleanSettingUnit("anrDetectorEnabled", true)
        @JvmStatic val anrTimeoutMs             = IntSettingUnit("anrTimeoutMs", 5000)
        @JvmStatic val logRegexFilterHistory    = StringSettingUnit("logRegexFilterHistory", "")

        // AI-assisted crash diagnosis: only used as a fallback when no local
        // CrashAnalyzer rule (including custom rules) recognises the crash. Nothing is
        // sent anywhere unless the service is enabled *and* there is a key to use.
        @JvmStatic val aiCrashHelpEnabled       = BooleanSettingUnit("aiCrashHelpEnabled", false)

        // ── Gemini ──────────────────────────────────────────────────────────
        // One provider for every AI feature (Assistant brain, crash help, skin/cape filter).
        // The key normally comes from the build itself - CI injects the GEMINI_API_KEY
        // repository secret into BuildConfig (see build.gradle.kts) - so the app works with
        // nothing to configure. This setting is the override: a user with their own key uses
        // it instead, and it is how a leaked build key gets rotated without shipping a new
        // APK. Stored only on this device.
        @JvmStatic val aiGeminiApiKey           = StringSettingUnit("aiGeminiApiKey", "")
        /** Voice used for speech (/speak) and the live conversation - a Gemini prebuilt
         *  voice name, e.g. "Kore". */
        @JvmStatic val aiVoice                  = StringSettingUnit("aiVoice", "Kore")

        // One model per job: "auto" means "whatever TurtleAiModels picks for this task".
        // Auto is the recommended value - each task's chain already ends in the cheap,
        // widely-available models, and a hand-picked model still keeps that chain as its
        // fallback. See TurtleAiModels.
        /** Chat, questions, writing, translation. */
        @JvmStatic val aiModelChat              = StringSettingUnit("aiModelChat", "auto")
        /** Writing and fixing code. */
        @JvmStatic val aiModelCoding            = StringSettingUnit("aiModelCoding", "auto")
        /** Hard problems: planning, diagnosis, careful maths. */
        @JvmStatic val aiModelReasoning         = StringSettingUnit("aiModelReasoning", "auto")
        /** Short, cheap work: lookups, labels, simple rewrites. */
        @JvmStatic val aiModelFast              = StringSettingUnit("aiModelFast", "auto")
        /** Reading images: screenshots, skins and capes. */
        @JvmStatic val aiModelVision            = StringSettingUnit("aiModelVision", "auto")
        /** Drawing images (/image). */
        @JvmStatic val aiModelImage             = StringSettingUnit("aiModelImage", "auto")
        /** Making videos (/video). */
        @JvmStatic val aiModelVideo             = StringSettingUnit("aiModelVideo", "auto")
        /** Speaking (/speak). */
        @JvmStatic val aiModelTts               = StringSettingUnit("aiModelTts", "auto")
        /** Turning a recording into text. */
        @JvmStatic val aiModelTranscribe        = StringSettingUnit("aiModelTranscribe", "auto")
        /** The live voice conversation. */
        @JvmStatic val aiModelLive              = StringSettingUnit("aiModelLive", "auto")
        @JvmStatic val aiSkinFilterEnabled       = BooleanSettingUnit("aiSkinFilterEnabled", false)

        // ── TurtleLauncher built-in AI Assistant (top bar → Assistant) ────────
        /** The Assistant works with no API key, no account and no network: it's a local
         *  knowledge base + live-launcher-state reader (see feature/ai/TurtleAssistant.kt).
         *  Its two optional extras - answering in other languages and searching the internet
         *  (aiAssistantCloudBrain / aiWebSearchEnabled below) - are separately opted into.
         *  This toggle only hides/shows the top-bar entry point. */
        @JvmStatic val aiAssistantEnabled        = BooleanSettingUnit("aiAssistantEnabled", true)
        /** Keep the Assistant's conversation across launcher restarts (JSON file under
         *  the app's private files dir - see feature/ai/AssistantHistory.kt). Off = every
         *  session starts from a clean transcript. */
        @JvmStatic val aiAssistantHistoryEnabled = BooleanSettingUnit("aiAssistantHistoryEnabled", true)

        // ── Turtle AI: language, optional cloud brain, optional web search ──────
        // The Assistant still works with none of this configured: on-device rule engine,
        // English answers. These four switches are what let it talk to the user in their own
        // language or answer things the launcher itself has no opinion about.
        // See feature/ai/TurtleAiLanguage.kt, TurtleAiGemini.kt and TurtleAiWebSearch.kt.
        /** Language the Assistant answers in. Default "auto" follows the launcher/device
         *  language; any other value is a BCP-47 tag ("hi", "pt", "zh-Hans", ...). The
         *  Assistant also mirrors the language of whatever the user writes in, regardless of
         *  this setting, because that is what a person expects from a chat box. */
        @JvmStatic val aiLanguage                = StringSettingUnit("aiLanguage", "auto")
        /** Let the Assistant use Gemini - for open questions, for writing/coding/maths, and
         *  to answer in the user's language. Off = the Assistant never leaves the device.
         *  Defaults to on in a build that was given a key (there is nothing to configure)
         *  and to off in one without it, where the switch would do nothing anyway. */
        @JvmStatic val aiAssistantCloudBrain     =
            BooleanSettingUnit("aiAssistantCloudBrain", com.endiq.turtlelauncher.feature.ai.TurtleAiGemini.hasBuildKey())
        /** Let the Assistant search the internet. With a Gemini key this is Google Search
         *  grounding inside the same request; without one it falls back to the keyless
         *  providers below (Minecraft Wiki / Wikipedia / DuckDuckGo / custom). */
        @JvmStatic val aiWebSearchEnabled        =
            BooleanSettingUnit("aiWebSearchEnabled", com.endiq.turtlelauncher.feature.ai.TurtleAiGemini.hasBuildKey())
        /** Fallback search provider, used only when no Gemini key is available to ground
         *  with Google Search: "auto" (Minecraft Wiki, then Wikipedia, then DuckDuckGo), one
         *  of "minecraftwiki" / "wikipedia" / "duckduckgo", or "custom". */
        @JvmStatic val aiSearchProvider          = StringSettingUnit("aiSearchProvider", "auto")
        /** Endpoint template for the "custom" provider - must contain "{query}" (or "%s").
         *  Expected response: SearXNG-compatible JSON, {"results":[{"title","url","content"}]}. */
        @JvmStatic val aiSearchUrl               = StringSettingUnit("aiSearchUrl", "")
        /** Optional bearer token for the custom search endpoint; empty for keyless providers. */
        @JvmStatic val aiSearchApiKey            = StringSettingUnit("aiSearchApiKey", "")

        // Custom DNS resolver for the launcher's own network requests (downloads/API
        // calls), independent of the download-source (BMCLAPI) mirror above.
        @JvmStatic val dnsServer                = StringSettingUnit("dnsServer", "cloudflare")

        // Dual channel network acceleration: split a large download over Wi-Fi and mobile data at
        // the same time (feature/network/DualChannelNetwork). On by default because the module
        // falls back to a single stream whenever the second link is missing or unusable.
        @JvmStatic val dualChannelNetwork       = BooleanSettingUnit("dualChannelNetwork", true)

        // ── Terracotta (Friends/LAN) ──────────────────────────────────────────
        @JvmStatic val enableTerracottaNodes    = BooleanSettingUnit("enableTerracottaNodes", false)
        @JvmStatic val terracottaNodes          = StringSettingUnit("terracottaNodes", "")
    }
}
