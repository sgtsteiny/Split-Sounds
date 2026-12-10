package com.example.shizuku;

import android.os.ParcelFileDescriptor;

interface ISplitRoutingUserService {
    // Official Shizuku UserService destroy transaction code
    void destroy() = 16777114;

    void exit() = 1;

    /**
     * Applies exclusive per-app audio routing policies for explicit UID/device pairs.
     * Returns "OK|<strategy>|<summary>" on success or "ERR|<diagnostic>" on failure.
     */
    String applySplitRoutes(in int[] uids, in int[] targetDeviceIds, in String[] labels) = 2;

    /**
     * Unregisters any active AudioPolicy, removes strategy overrides, and clears UID device affinities.
     */
    String clearSplitRoutes() = 3;

    /**
     * Enables or restores TAKE_AUDIO_FOCUS appops for a package so apps do not pause each other.
     */
    String setMultiSoundIgnore(String packageName, boolean ignore) = 4;

    /**
     * Queries whether TAKE_AUDIO_FOCUS is currently ignored for a package.
     */
    boolean isMultiSoundIgnored(String packageName) = 5;

    /**
     * Returns a compact multi-line diagnostic summary from the privileged shell process.
     */
    String getDiagnosticSummary() = 6;

    /**
     * Samsung Separate App Sound model: routes ONLY btAppUid to btDeviceId,
     * and forces ALL other phone media/audio to speakerDeviceId as if Bluetooth were not connected.
     * Excludes clientAppUid and the shell UID from loopback capture to guarantee zero echo.
     * Returns "OK|<strategy>|<summary>" when playing directly inside Shizuku,
     * "OK_PIPE|<targetDeviceId>|<strategy>|<summary>" when streaming PCM over pcmPipeWriteFd,
     * or "ERR|<diagnostic>" on failure.
     */
    String applyExclusiveBluetoothSplit(
        int btAppUid,
        String btAppLabel,
        int btDeviceId,
        int speakerDeviceId,
        int clientAppUid,
        in ParcelFileDescriptor pcmPipeWriteFd
    ) = 7;

    /**
     * Adjusts live playback gain (0.0f..1.0f) on the active Shizuku loopback AudioTrack.
     */
    void setLoopbackVolume(float gain) = 8;
}
