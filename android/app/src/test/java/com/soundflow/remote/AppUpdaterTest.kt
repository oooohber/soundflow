package com.soundflow.remote

import com.soundflow.remote.network.AppUpdater
import com.soundflow.remote.network.GitHubReleaseAsset
import com.soundflow.remote.network.UpdateSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    private val validHash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val otherHash = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

    @Test
    fun resolveUpdateSource_normalizesDefaultShorthandAndUrls() {
        val defaultApi = "https://api.github.com/repos/${AppUpdater.DEFAULT_GITHUB_REPO}/releases/latest"
        assertEquals(UpdateSource.GitHubReleases(defaultApi), AppUpdater.resolveUpdateSource(""))
        assertEquals(UpdateSource.GitHubReleases(defaultApi), AppUpdater.resolveUpdateSource("   "))
        assertEquals(UpdateSource.GitHubReleases(defaultApi), AppUpdater.resolveUpdateSource("SEU_USUARIO/SEU_REPO"))
        assertEquals(UpdateSource.GitHubReleases(defaultApi), AppUpdater.resolveUpdateSource("seu_usuario/seu_repo"))

        assertEquals(
            UpdateSource.GitHubReleases("https://api.github.com/repos/heber-dev/soundflow.app/releases/latest"),
            AppUpdater.resolveUpdateSource("heber-dev/soundflow.app"),
        )

        val expectedGitHub = UpdateSource.GitHubReleases(
            "https://api.github.com/repos/acme/soundflow/releases/latest",
        )
        listOf(
            "https://github.com/acme/soundflow",
            "https://github.com/acme/soundflow/",
            "https://github.com/acme/soundflow.git",
            "https://github.com/acme/soundflow/releases",
            "https://github.com/acme/soundflow/releases/",
            "https://github.com/acme/soundflow/releases/latest",
            "https://github.com/acme/soundflow/releases/latest/",
            "https://api.github.com/repos/acme/soundflow/releases/latest",
            "https://api.github.com/repos/acme/soundflow/releases/latest/",
        ).forEach { input ->
            assertEquals("input=$input", expectedGitHub, AppUpdater.resolveUpdateSource(input))
        }

        assertEquals(
            UpdateSource.CustomManifest("https://updates.soundflow.app/android-latest.json"),
            AppUpdater.resolveUpdateSource("https://updates.soundflow.app/android-latest.json"),
        )
        assertEquals(
            UpdateSource.CustomManifest("http://192.168.15.10:8080/android-latest.json"),
            AppUpdater.resolveUpdateSource("http://192.168.15.10:8080/android-latest.json"),
        )
        assertEquals(
            UpdateSource.CustomManifest("http://localhost:8080/android-latest.json"),
            AppUpdater.resolveUpdateSource("http://localhost:8080/android-latest.json"),
        )
        assertEquals(
            UpdateSource.CustomManifest("http://studio.local/android-latest.json"),
            AppUpdater.resolveUpdateSource("http://studio.local/android-latest.json"),
        )
    }

    @Test
    fun resolveUpdateSource_rejectsInsecureGitHubAndInvalidInputs() {
        listOf(
            "http://github.com/acme/soundflow",
            "http://github.com/acme/soundflow/releases/latest",
            "http://api.github.com/repos/acme/soundflow/releases/latest",
            "http://example.com/android-latest.json",
            "../soundflow",
            "acme/..",
            "./soundflow",
            "acme/.",
            "acme/repo/extra",
            "acme/repo?foo=bar",
            "acme/repo#frag",
            "https://github.com/../soundflow",
            "https://github.com/acme/..",
            "https://github.com/acme/.",
            "https://github.com/user@evil/repo",
            "https://api.github.com/repos/acme/../releases/latest",
            "https://api.github.com/repos/user@evil/repo/releases/latest",
            "https://trusted.com@evil.com/android-latest.json",
            "ftp://example.com/manifest.json",
            "https://ok.com/a\nb",
        ).forEach { bad ->
            assertNull("expected null for $bad", AppUpdater.resolveUpdateSource(bad))
        }
    }

    @Test
    fun isNewerVersion_handlesPrefixAndPrerelease() {
        assertTrue(AppUpdater.isNewerVersion("0.8.2", "0.8.3"))
        assertTrue(AppUpdater.isNewerVersion("0.8.2", "v0.9.0"))
        assertTrue(AppUpdater.isNewerVersion("0.8.2", "V1.0.0"))
        assertTrue(AppUpdater.isNewerVersion("0.8.2", "0.8.3-beta.1"))
        assertFalse(AppUpdater.isNewerVersion("0.8.2", "0.8.2"))
        assertFalse(AppUpdater.isNewerVersion("0.8.2", "v0.8.2"))
        assertFalse(AppUpdater.isNewerVersion("0.9.0", "0.8.9"))
        assertFalse(AppUpdater.isNewerVersion("0.8.2", "0.8.2-beta.1"))
        assertFalse(AppUpdater.isNewerVersion("1.0.0", "v1.0-beta.1"))
    }

    @Test
    fun parseGitHubRelease_selectsPreferredApkAndReadsDigest() {
        val raw = """
            {
              "tag_name": "v0.9.0",
              "body": "Melhorias de áudio",
              "assets": [
                {
                  "name": "SoundFlow_0.3.0_x64-setup.exe",
                  "browser_download_url": "https://github.com/acme/soundflow/releases/download/v0.9.0/SoundFlow_0.3.0_x64-setup.exe",
                  "digest": "sha256:$otherHash"
                },
                {
                  "name": "other-debug.apk",
                  "browser_download_url": "https://github.com/acme/soundflow/releases/download/v0.9.0/other-debug.apk",
                  "digest": null
                },
                {
                  "name": "SoundFlow-0.9.0-release.apk",
                  "browser_download_url": "https://github.com/acme/soundflow/releases/download/v0.9.0/SoundFlow-0.9.0-release.apk",
                  "digest": "sha256:${validHash.uppercase()}"
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdater.parseGitHubRelease(raw)
        assertEquals("0.9.0", parsed.versionName)
        assertEquals("Melhorias de áudio", parsed.notes)
        assertEquals("SoundFlow-0.9.0-release.apk", parsed.apkAsset.name)
        assertEquals(validHash, parsed.sha256)
    }

    @Test
    fun parseGitHubRelease_rejectsInsecureApkDownloadUrl() {
        val raw = """
            {
              "tag_name": "v0.9.0",
              "assets": [
                {
                  "name": "SoundFlow-0.9.0-release.apk",
                  "browser_download_url": "http://github.com/acme/soundflow/releases/download/v0.9.0/SoundFlow-0.9.0-release.apk",
                  "digest": "sha256:$validHash"
                }
              ]
            }
        """.trimIndent()

        val failed = runCatching { AppUpdater.parseGitHubRelease(raw) }.isFailure
        assertTrue("expected rejection for http:// asset URL", failed)
    }

    @Test
    fun selectApkAsset_fallsBackToAnyApk() {
        val assets = listOf(
            GitHubReleaseAsset("SHA256SUMS.txt", "https://github.com/a/b/releases/download/v1/SHA256SUMS.txt"),
            GitHubReleaseAsset("app-universal.apk", "https://github.com/a/b/releases/download/v1/app-universal.apk"),
        )
        assertEquals("app-universal.apk", AppUpdater.selectApkAsset(assets)?.name)
        assertNull(AppUpdater.selectApkAsset(assets.take(1)))
    }

    @Test
    fun extractSha256_supportsDigestAndSumsFormats() {
        assertEquals(validHash, AppUpdater.extractSha256FromDigest("sha256:$validHash"))
        assertEquals(validHash, AppUpdater.extractSha256FromDigest("SHA256:${validHash.uppercase()}"))
        assertEquals(validHash, AppUpdater.extractSha256FromDigest(validHash))
        assertNull(AppUpdater.extractSha256FromDigest("sha256:bad"))
        assertNull(AppUpdater.extractSha256FromDigest(null))

        val sums = "\uFEFF# checksums\r\n$otherHash  SoundFlow_0.2.0_x64-setup.exe\r\n${validHash.uppercase()} *./SoundFlow-0.9.0-release.apk\r\n"
        assertEquals(validHash, AppUpdater.extractSha256FromSums(sums, "SoundFlow-0.9.0-release.apk"))
        assertEquals(otherHash, AppUpdater.extractSha256FromSums(sums, "soundflow_0.2.0_x64-setup.exe"))
        assertNull(AppUpdater.extractSha256FromSums(sums, "missing.apk"))
        assertEquals(validHash, AppUpdater.extractSha256FromSums("  $validHash\n", "SoundFlow-0.9.0-release.apk"))
        assertNull(AppUpdater.extractSha256FromSums("$validHash\n$otherHash\n", "SoundFlow-0.9.0-release.apk"))
    }

    @Test
    fun parseManifest_supportsCustomJsonFallback() {
        val raw = """
            {
              "versionCode": 14,
              "versionName": "0.9.0",
              "notes": "Hotfix",
              "url": "https://updates.soundflow.app/SoundFlow-0.9.0-release.apk",
              "sha256": "$validHash"
            }
        """.trimIndent()
        val manifest = AppUpdater.parseManifest(raw)
        assertEquals(14, manifest.versionCode)
        assertEquals("0.9.0", manifest.versionName)
        assertEquals(validHash, manifest.sha256)
        assertNotNull(manifest.url)
    }

    @Test
    fun isValidSha256Hex_rejectsMalformedHashes() {
        assertTrue(AppUpdater.isValidSha256Hex(validHash))
        assertTrue(AppUpdater.isValidSha256Hex(validHash.uppercase()))
        assertFalse(AppUpdater.isValidSha256Hex(""))
        assertFalse(AppUpdater.isValidSha256Hex(null))
        assertFalse(AppUpdater.isValidSha256Hex("abcd"))
        assertFalse(AppUpdater.isValidSha256Hex("z" + validHash.drop(1)))
    }
}
