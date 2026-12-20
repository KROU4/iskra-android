package dev.ldv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {
    @Test
    fun `compares version components numerically in major minor patch order`() {
        assertTrue(isNewerVersion("v1.0.0", "0.99.99"))
        assertTrue(isNewerVersion("v0.10.0", "0.9.99"))
        assertTrue(isNewerVersion("v0.0.10", "0.0.9"))
    }

    @Test
    fun `compares version components greater than the largest Long`() {
        assertTrue(isNewerVersion("v9223372036854775809.0.0", "9223372036854775808.0.0"))
    }

    @Test
    fun `rejects the installed version even with the release tag prefix`() {
        assertFalse(isNewerVersion(releaseTag, "0.3.0"))
    }

    @Test
    fun `rejects an older version even with larger trailing components`() {
        assertFalse(isNewerVersion("v0.2.99", "0.3.0"))
    }

    @Test
    fun `rejects release tags outside the canonical version format`() {
        val malformed = listOf(
            "1.2.3", "V1.2.3", "v1.2", "v1.2.3.4", "v1.2.3-rc.1", "v1.2.3+build",
            "v01.2.3", "v1.02.3", "v1.2.03", "v+1.2.3", "v1.-2.3", " v1.2.3", "v1.2.3\n"
        )

        for (tag in malformed) {
            assertFalse("Accepted release tag ${tag.trim()}", isNewerVersion(tag, "0.0.0"))
        }
    }

    @Test
    fun `rejects an installed version outside the canonical version format`() {
        val malformed = listOf("v0.3.0", "0.3", "0.03.0", "0.3.0-beta", "0.3.0 ")

        for (current in malformed) {
            assertFalse("Accepted installed version $current", isNewerVersion("v1.0.0", current))
        }
    }

    @Test
    fun `accepts a canonical release APK at either size boundary`() {
        assertTrue(validAsset(releaseTag, apkName, apkUrl, digest, 1))
        assertTrue(validAsset(releaseTag, apkName, apkUrl, digest, maxSize))
    }

    @Test
    fun `rejects APK sizes outside the allowed range`() {
        for (size in listOf(-1L, 0L, maxSize + 1)) {
            assertFalse("Accepted APK size $size", validAsset(releaseTag, apkName, apkUrl, digest, size))
        }
    }

    @Test
    fun `rejects an APK name for a different version`() {
        assertFalse(validAsset(releaseTag, "Iskra-0.2.0.apk", apkUrl, digest, 1))
    }

    @Test
    fun `rejects an APK associated with a different tag`() {
        assertFalse(validAsset("v0.3.1", apkName, apkUrl, digest, 1))
    }

    @Test
    fun `rejects a malformed tag even when the asset name and URL match it`() {
        val tag = "v0.03.0"
        val name = "Iskra-0.03.0.apk"
        val url = "https://github.com/KROU4/iskra-android/releases/download/$tag/$name"

        assertFalse(validAsset(tag, name, url, digest, 1))
    }

    @Test
    fun `rejects metadata URLs that differ from the canonical release URL`() {
        val substituted = listOf(
            apkUrl.replace("KROU4/iskra-android", "other/iskra-android"),
            apkUrl.replace("KROU4/iskra-android", "KROU4/other"),
            apkUrl.replace("/v0.3.0/", "/v0.3.1/"),
            apkUrl.replace(apkName, "other.apk"),
            apkUrl.replace("github.com", "objects.githubusercontent.com"),
            "$apkUrl?download=1"
        )

        for (url in substituted) {
            assertFalse("Accepted asset URL $url", validAsset(releaseTag, apkName, url, digest, 1))
        }
    }

    @Test
    fun `accepts hexadecimal SHA-256 digests with uppercase digits`() {
        assertTrue(validAsset(releaseTag, apkName, apkUrl, "sha256:${"AB".repeat(32)}", 1))
    }

    @Test
    fun `rejects missing or malformed SHA-256 digests`() {
        val malformed = listOf(
            "", "md5:${"ab".repeat(32)}", "sha256:${"a".repeat(63)}",
            "sha256:${"a".repeat(65)}", "sha256:${"g".repeat(64)}", "$digest\n"
        )

        for (value in malformed) {
            assertFalse("Accepted digest $value", validAsset(releaseTag, apkName, apkUrl, value, 1))
        }
    }

    @Test
    fun `accepts HTTPS download URLs on each trusted host`() {
        val urls = listOf(
            apkUrl,
            "https://release-assets.githubusercontent.com/download?token=example",
            "https://objects.githubusercontent.com:443/download"
        )

        for (url in urls) {
            assertTrue("Rejected download URL $url", trustedDownloadUrl(url))
        }
    }

    @Test
    fun `rejects download URLs that do not use HTTPS`() {
        assertFalse(trustedDownloadUrl("http://github.com/download"))
        assertFalse(trustedDownloadUrl("//github.com/download"))
    }

    @Test
    fun `rejects lookalike hosts and host suffixes`() {
        val hosts = listOf("github.com.example.com", "example.github.com", "objects.githubusercontent.com.example.com")

        for (host in hosts) {
            assertFalse("Accepted download host $host", trustedDownloadUrl("https://$host/download"))
        }
    }

    @Test
    fun `rejects download URLs containing user information`() {
        assertFalse(trustedDownloadUrl("https://user@github.com/download"))
        assertFalse(trustedDownloadUrl("https://github.com@example.com/download"))
    }

    @Test
    fun `rejects download URLs using a nondefault port`() {
        assertFalse(trustedDownloadUrl("https://github.com:444/download"))
    }

    @Test
    fun `accepts a newer build with the same package and signer set`() {
        assertTrue(validUpgrade(packageName, packageName, 3, 4, setOf("a", "b"), setOf("b", "a")))
    }

    @Test
    fun `rejects a newer build with a different package`() {
        assertFalse(validUpgrade(packageName, "$packageName.other", 3, 4, signers, signers))
    }

    @Test
    fun `rejects a build whose version code does not increase`() {
        assertFalse(validUpgrade(packageName, packageName, 3, 3, signers, signers))
        assertFalse(validUpgrade(packageName, packageName, 3, 2, signers, signers))
    }

    @Test
    fun `rejects a build when both signer sets are empty`() {
        assertFalse(validUpgrade(packageName, packageName, 3, 4, emptySet(), emptySet()))
    }

    @Test
    fun `rejects a build signed with a different certificate`() {
        assertFalse(validUpgrade(packageName, packageName, 3, 4, signers, setOf("b")))
    }

    @Test
    fun `rejects a build whose signer set only partially matches`() {
        assertFalse(validUpgrade(packageName, packageName, 3, 4, setOf("a", "b"), signers))
        assertFalse(validUpgrade(packageName, packageName, 3, 4, signers, setOf("a", "b")))
    }

    private val releaseTag = "v0.3.0"
    private val apkName = "Iskra-0.3.0.apk"
    private val apkUrl = "https://github.com/KROU4/iskra-android/releases/download/$releaseTag/$apkName"
    private val digest = "sha256:${"ab".repeat(32)}"
    private val maxSize = 200L * 1024 * 1024
    private val packageName = "dev.ldv.iskra"
    private val signers = setOf("a")
}
