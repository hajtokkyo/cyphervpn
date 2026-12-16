package com.v2ray.ang.dto

data class CheckUpdateResult(
    val hasUpdate: Boolean,
    val latestVersion: String? = null,
    /** Cypher: the playstore versionCode parsed from a rolling-build tag, null when the tag carries none. */
    val latestVersionCode: Int? = null,
    val releaseNotes: String? = null,
    val downloadUrl: String? = null,
    val error: String? = null,
    val isPreRelease: Boolean = false,
    /** Cypher: the ABI (or "universal") [downloadUrl] was picked for; names the cached update file. */
    val downloadAbi: String? = null,
    /** Cypher: SHA-256 (hex) of the update APK from the manifest, when the manifest carries one. */
    val downloadSha256: String? = null,
    /** Cypher: size in bytes of the update APK from the manifest, when the manifest carries one. */
    val downloadSize: Long? = null
)
