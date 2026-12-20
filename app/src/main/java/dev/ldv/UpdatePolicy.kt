package dev.ldv

import java.net.URI

internal const val MAX_UPDATE_BYTES = 200L * 1024 * 1024
private val stableVersion = Regex("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)")
private val assetDigest = Regex("sha256:[0-9a-fA-F]{64}")
private val downloadHosts = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

internal fun isStableVersion(version: String): Boolean = stableVersion.matches(version)

internal fun isNewerVersion(tag: String, current: String): Boolean {
    if (!tag.startsWith("v")) return false
    val version = stableVersion.matchEntire(tag.removePrefix("v")) ?: return false
    val installed = stableVersion.matchEntire(current) ?: return false
    for (index in 1..3) {
        val candidate = version.groupValues[index]
        val existing = installed.groupValues[index]
        if (candidate.length != existing.length) return candidate.length > existing.length
        if (candidate != existing) return candidate > existing
    }
    return false
}

internal fun validAsset(tag: String, name: String, url: String, digest: String, size: Long): Boolean {
    val version = tag.removePrefix("v")
    return tag.startsWith("v") && isStableVersion(version) &&
        name == "Iskra-$version.apk" &&
        url == "https://github.com/KROU4/iskra-android/releases/download/$tag/$name" &&
        assetDigest.matches(digest) && size in 1..MAX_UPDATE_BYTES
}

internal fun trustedDownloadUrl(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val host = uri.host ?: return false
    return uri.scheme.equals("https", ignoreCase = true) &&
        downloadHosts.any { it.equals(host, ignoreCase = true) } &&
        uri.rawUserInfo == null && uri.rawFragment == null &&
        (uri.rawAuthority.equals(host, ignoreCase = true) ||
            uri.rawAuthority.equals("$host:443", ignoreCase = true))
}

internal fun validUpgrade(
    installedPackage: String,
    candidatePackage: String,
    installedCode: Long,
    candidateCode: Long,
    installedSigners: Set<String>,
    candidateSigners: Set<String>
): Boolean = installedPackage.isNotEmpty() && installedPackage == candidatePackage && candidateCode > installedCode &&
    installedSigners.isNotEmpty() && installedSigners == candidateSigners
