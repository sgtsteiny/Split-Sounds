# Changelog

All notable changes to **Split Sounds** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.1.0] - 2026-12-09

### Fixed
- **Live Pixel Cast Slider Control for Bluetooth Media**: Registered a `MediaSession.Callback` on the remote Cast volume session so Android 17 dispatches every Pixel volume panel Cast slider drag (`onSetVolumeTo` / `onAdjustVolume`) to `VolumeProvider` instead of silently dropping events.
- **Click-Free Real-Time PCM Gain Scaling**: Added smooth per-frame 16-bit stereo PCM software gain ramping (`PcmGainScaler`) on the Bluetooth loopback audio stream (both Shizuku shell playback and local kernel-pipe playback with 4-byte frame alignment), ensuring instant, glitch-free volume control from silent mute (0%) to full volume (100%) across all Bluetooth A2DP and LE Audio devices.

### Added
- **Seamless Zero-Blip Bluetooth Volume Handoff**: When Split Audio turns On, the Cast slider automatically starts at your current Bluetooth Media volume (while unlocking full 0%–100% Cast range with zero loud blip); when Split Audio turns Off, Bluetooth seamlessly returns to your previous Media volume before handing audio back.
- **Cast Slider Diagnostics**: Added live gain percentage and received callback event count to the Shizuku Status sheet.

## [1.0.9] - 2026-12-09

### Fixed
- **Selected App Playing on Bluetooth While Media Slider Controls Phone Speaker**: Added explicit `USAGE_MEDIA` / `USAGE_GAME` / `USAGE_UNKNOWN` / `USAGE_ASSISTANT` / `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` anchor rules alongside `RULE_MATCH_UID` on Tier 1's Bluetooth loopback `AudioMixingRule` so Android 17 intercepts the selected app's stream instead of falling through to the Phone Speaker default strategy.
- **Bluetooth `AudioTrack` Output Pinning**: Stopped requesting `PERFORMANCE_MODE_LOW_LATENCY` on Bluetooth A2DP / LE Audio `AudioTrack` outputs (in both Shizuku shell and local kernel-pipe playback) so `AudioFlinger` routes cleanly to Bluetooth instead of falling back to Phone Speaker's fast mixer.
- **Strict Bluetooth Media Endpoint Selection**: Ensured Split Audio strictly binds to Bluetooth media endpoints (`A2DP` / `LE Audio` / `Hearing Aid`) and never accidentally targets telephony-only `Bluetooth Calls (SCO)`.

### Changed
- **Media-Only Outputs Strip on Mixer Screen**: Removed **Bluetooth Calls** (`BLUETOOTH_SCO`) and **Phone Earpiece** (`BUILTIN_EARPIECE`) from the Mixer screen's Outputs strip since Split Sounds splits media audio only.
- **Enhanced Shizuku Status Diagnostics**: Added live `Routed Output` (hardware device name, type, and ID) and `Captured PCM` / `Local PCM Played` counters to the Shizuku Status sheet for instant verification.

## [1.0.8] - 2026-12-09

### Added
- **Pixel System Cast Slider for Bluetooth Volume**: Registers an active platform remote `MediaSession` (`VolumeProvider`, 25 smooth logarithmic steps) while Split Audio is On so you can independently adjust your chosen Bluetooth app's volume directly from the Pixel system volume panel's Cast slider, cleanly disappearing when Split Audio is turned Off.

### Changed
- **Media Slider Linked to Phone Speaker**: Promoted **Speaker Default Strategy + Single-UID Bluetooth Loopback** to primary routing so all non-selected apps play natively on Phone Speaker and respond directly to Android's native **Media** volume slider and physical volume keys.

## [1.0.7] - 2026-12-09

### Fixed
- **`AudioTrack` Attribution on Android 14–17**: Passed `ShellAttributionContext` (`com.android.shell`) into `AudioTrack.Builder.setContext(...)` (API 34+) inside the Shizuku routing worker with automatic Low-Latency → Standard performance-mode fallback.
- **Automatic Kernel-Pipe Native Playback Safety Net**: Added a zero-notification `ParcelFileDescriptor` pipe fallback so if Android 17 restricts shell-process `AudioTrack`, Shizuku streams the detached 48 kHz stereo loopback PCM over an OS pipe straight to Split Sounds' own native `AudioTrack` pinned to Phone Speaker (or Connected Bluetooth in Tier 2) with zero Bluetooth bleed and zero echo.

## [1.0.6] - 2026-12-09

### Fixed
- **48 kHz Stereo Loopback on Android 17 (SDK 37)**: Removed the `allowPrivilegedPlaybackCapture(true)` flag that enforced a 16 kHz sample-rate cap (`Privileged audio capture sample rate 48000 can not be over 16000kHz`), enabling both Tier 1 (Exclusive Loopback → Phone Speaker) and Tier 2 (Speaker Default Strategy + BT Loopback) at full 48 kHz stereo.
- **Shell Context Attribution (`com.android.shell`)**: Added a `ShellAttributionContext` wrapper overriding `packageName`, `opPackageName`, and `AttributionSource` to `com.android.shell` so Android 14–17 `AudioPolicy` and `AudioRecord` validation matches Shizuku's UID `2000`.
- **Direct `REMOTE_SUBMIX` Sink Fallback**: Added an automatic fallback that constructs a `REMOTE_SUBMIX` `AudioRecord` bound to the registered mix address (`addr=<registrationId>`) with shell attribution if `createAudioRecordSink` returns null, plus richer status diagnostics.

## [1.0.5] - 2026-12-09

### Fixed
- **Stock Pixel `registerAudioPolicy` Error Fix**: Replaced unsupported physical `ROUTE_FLAG_RENDER` mixes as the primary engine with Shizuku **Exclusive Pure-Loopback Detach** (`ROUTE_FLAG_LOOP_BACK` only), completely silencing non-selected apps on Bluetooth (zero Bluetooth bleed) and pumping them on an `URGENT_AUDIO` low-latency thread directly to the Phone Speaker while keeping your chosen Bluetooth app 100% native on Bluetooth.
- **Shell Context Attribution & Policy Looper**: Resolved a proper `com.android.shell` package context inside the Shizuku service for Android 14–16 `AttributionSource` checks and attached a dedicated `HandlerThread` `Looper` to `AudioPolicy.Builder`.
- **Three-Tier Automatic Fallback Chain**: Falls back automatically from Full Exclusive Loopback → Core Media Loopback → Speaker Default Strategy + Single-UID Bluetooth Loopback → Legacy Dual Render Mix.

### Added
- **One-Tap Status Copy & AudioService Diagnostics**: Added a Copy button inside the `Info (i)` status sheet along with shell permission/context diagnostics and per-tier trace reporting.

## [1.0.4] - 2026-12-09

### Fixed
- **Shizuku Detection Fix**: Registered the official `rikka.shizuku.ShizukuProvider` in `AndroidManifest.xml` so running Shizuku immediately delivers its binder token to Split Sounds instead of stalling on "Waiting for Shizuku".
- **Exclusive Bluetooth vs. Speaker Separation**: Expanded the Shizuku Phone Speaker exclusion rules and strategy fallback overrides to cover media, games, unknown playback, assistant, sonification, and notifications so non-Bluetooth apps stay strictly on Phone Speakers without bleeding over Bluetooth.

### Changed
- **Direct Quick Settings Tile Toggle**: Tapping the Pixel Quick Settings tile now highlights the tile and turns Split Audio On; tapping again dims the tile and turns Split Audio Off; holding (long-pressing) the tile opens Split Sounds directly.
- **Minimal UI**: Stripped setup banners, tutorial tips, and filler copy across Mixer, Routing, Devices, and Settings for clean, minimal Material You cards.

### Removed
- Removed the legacy Mirror Copy Bridge completely along with four unused permissions (`RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PROJECTION`, `POST_NOTIFICATIONS`) and the redundant floating sheet activity.

## [1.0.3] - 2026-12-09

### Changed
- **One Bluetooth App + Phone Speaker Default Workflow**: Redesigned the Routing tab around Samsung Separate App Sound simplicity—pick **one Bluetooth Exclusive App** (e.g., Spotify) to stay pinned to whichever Bluetooth device is connected, while **all other apps** (TikTok, YouTube, Instagram, browser videos, system media) automatically play through the Pixel speakers as if Bluetooth were not connected.
- **Android 16 Shizuku Compatibility Fix**: Updated all in-app Shizuku download links and setup guidance to point directly to the official **Shizuku GitHub Releases** APK (v13.6.0+), bypassing the outdated Google Play Store build that shows "made for an older version of Android" on Pixel Android 16.
- **Collapsible Mirror Bridge Fallback**: Moved the non-Shizuku Mirror Copy bridge into an optional collapsible fallback section with honest labeling so it never confuses the primary Separate App Sound flow.

### Added
- **Dual-Strategy Exclusive Bluetooth Split Engine**: Upgraded the Shizuku privileged routing worker with both Dual Render Mix `AudioPolicy` (`RULE_MATCH_UID` → Bluetooth + `excludeMixRule(UID)` → Phone Speaker) and automatic `AudioProductStrategy(MEDIA → Speaker)` + Bluetooth UID override fallback.
- **Automatic Multi-Sound Protection & One-Tap Reset**: Automatically protects your chosen Bluetooth app from being paused by installed social/video apps while leaving phone calls untouched, with a one-tap **Restore Default Focus** reset.

## [1.0.2] - 2026-12-08

### Added
- **Direct Shizuku True Split Audio Engine**: Built-in Shizuku `UserService` (`dev.rikka.shizuku:api` & `provider` over AIDL) that runs under `com.android.shell` (`MODIFY_AUDIO_ROUTING`) without root to register exclusive per-UID Android `AudioPolicy` routes (two-tier `AudioMix ROUTE_FLAG_RENDER` + `setUidDeviceAffinity` fallback) so Spotify plays exclusively on Connected Bluetooth while TikTok plays exclusively on Phone Speaker with zero cross-bleed.
- **One-Tap Automatic Multi-Sound Focus**: When Shizuku is running, Split Sounds automatically applies and toggles `TAKE_AUDIO_FOCUS ignore` / `allow` directly from the app (no manual shell typing) so TikTok stops pausing Spotify.
- **Live Bluetooth Policy Auto-Resync**: Automatically re-applies active True Split routes whenever Bluetooth audio hardware connects, disconnects, or switches devices.
- **Cellular-Only Standby & Dual-Path Activation Guide**: Honest **True Split Engine** hero card on the Routing tab and status chip on Mixer clearly showing standby status when on cellular-only, with step-by-step Wi-Fi Wireless Debugging and zero-Wi-Fi USB/WebADB activation instructions plus live Shizuku diagnostics.
- **Zero-Touch Auto-Release Workflow**: Pushing a bumped `versionName` to `main` from AI Studio now automatically creates the matching `v*` tag, builds and signs the APK, and publishes the GitHub Release (skipping cleanly when the version is already tagged).

### Changed
- **Honest Mirror Bridge Labeling**: Clearly labels the standard non-Shizuku Capture Bridge as **Mirror Bridge (Copies Audio)** so it is easy to tell apart from exclusive True Split mode.

## [1.0.1] - 2026-12-08

### Fixed
- **Zero-Echo Audio Capture Bridge**: Fixed the self-capture feedback echo loop by blocking playback capture of Split Sounds' own audio (`allowAudioPlaybackCapture="false"` + `ALLOW_CAPTURE_BY_NONE`), adding strict UID isolation (`addMatchingUid` for saved app routes and `excludeUid` for general capture), and switching the Bridge `AudioTrack` to low-latency mode with tighter stereo PCM buffers.

### Changed
- **Simplified Routing Targets**: Routing rules now target **Connected Bluetooth** (dynamically resolving to whichever Bluetooth audio device is currently connected) or **Phone Speaker** instead of individual paired Bluetooth device names.

### Added
- **Multi-Sound Focus Setup Helper**: Added an in-app no-root Wireless Debugging / Shizuku guide and one-tap copyable `cmd appops set <pkg> TAKE_AUDIO_FOCUS ignore` (and reset) commands in the Routing tab so apps like TikTok stop pausing Spotify.
- **Automated Signed Release Workflow**: GitHub Actions pipeline (`.github/workflows/release.yml`) triggered by either a manual **Run workflow** button or `v*` version tags to build, sign via encrypted GitHub Secrets, and publish release APKs to GitHub Releases.
- **Phone-Friendly Keystore Helper**: Added `scripts/generate-release-key.sh` for one-time private release key generation in GitHub Codespaces with temporary files isolated in `/tmp/`.

### Removed
- Removed the root debug APK (`SplitSounds-v1.0.0.apk`) and automated debug copy task now that signed release APKs are published through GitHub Releases.

## [1.0.0] - 2026-12-08

### Added
- **Quick Settings Tile & Floating Mixer Sheet**: Categorized Android Quick Settings tile (`Split Sounds`) with one-tap Tile Placement pinning (`StatusBarManager.requestAddTileService`), live active stream / bridge subtitle, and a translucent Pixel Material You floating slider panel—without a permanent notification cluttering the shade.
- **Live Audio Stream Mixer**: Real-time stream volume pill sliders (`Media`, `Notifications`, `Ringtone`, `Alarms`, `Voice Call`, `Accessibility`) with active playback detection (`AudioPlaybackCallback`), animated live equalizer indicators, mute toggles, and optional haptic boundary detents.
- **Audio Playback Capture Bridge**: On-demand foreground service (`foregroundServiceType="mediaProjection"`) using `AudioPlaybackCaptureConfiguration` and `AudioTrack.setPreferredDevice()` to route compatible app playback to a selected Bluetooth device or the built-in phone speaker with an independent PCM gain slider (0%–150%) and live RMS level meter.
- **Saved App Routing Rules & Sound Profiles**: Local Room persistence for per-app output routes (with searchable installed media app picker) and one-tap volume/output Sound Profiles (`BT Music + Quiet Phone`, `Driving Split`, `Desk Speaker`, `Night Focus`, plus custom user mixes).
- **Hardware Output Verification**: Live output device monitoring (`AudioDeviceCallback`) across Bluetooth A2DP, LE Audio, SCO, USB-C, and Built-in Speaker with an explicit per-device harmonic **Test Chime** generator and communication output switching.
- **In-App Permission Explanations**: Transparent Permissions & Privacy breakdown inside Settings plus contextual pre-prompt rationales explaining why each permission is requested and showing live granted status.
- **GitHub Releases Update Checker**: Pre-configured to `sgtsteiny/Split-Sounds` with automatic launch checks (toggleable), manual update checks via the GitHub Releases API, an inline Update Available banner, release notes preview, and one-tap browser download links (`Intent.ACTION_VIEW`).
- **Pixel Material You Design**: Dynamic Android 12+ color theming with Cobalt & Slate fallbacks, custom adaptive launcher icon, and locally bundled Space Grotesk, Plus Jakarta Sans, and JetBrains Mono typography.
- **Root APK Export**: Automated post-build copy placing `SplitSounds-v1.0.0.apk` directly in the project root on every debug build while preserving Gradle's default build output directory.
