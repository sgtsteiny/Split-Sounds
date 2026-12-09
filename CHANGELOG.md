# Changelog

All notable changes to **Split Sounds** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added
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
