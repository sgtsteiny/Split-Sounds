package com.example.shizuku;

interface ISplitRoutingUserService {
    // Official Shizuku UserService destroy transaction code
    void destroy() = 16777114;

    void exit() = 1;

    /**
     * Applies exclusive per-app audio routing policies for the given UIDs and output device IDs.
     * Returns "OK|<strategy>|<summary>" on success or "ERR|<diagnostic>" on failure.
     */
    String applySplitRoutes(in int[] uids, in int[] targetDeviceIds, in String[] labels) = 2;

    /**
     * Unregisters any active AudioPolicy and clears UID device affinities.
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
}
