package kr.hossam.lecturestudio.android.feature.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.URI

class ReleaseTest {
    @Test
    fun versionsCompareAsNumbers() {
        val now = Version(0, 9, 0)
        assertTrue(Version.of("0.10.0")!! > now)
        assertTrue(Version.of("1.0.0")!! > now)
        assertFalse(Version.of("0.9.0")!! > now)
        assertFalse(Version.of("0.8.12")!! > now)
        assertNull(Version.of("0.9"))
        assertNull(Version.of("1.0.0-beta"))
    }

    @Test
    fun readsTheLatestFile() {
        val release = readLatest(latestJson())
        assertEquals(Version(0, 2, 0), release.version)
        assertEquals("바뀐 것", release.notes)
        assertEquals(URI(APK), release.url)
        assertEquals(1234L, release.size)
        assertEquals("ab".repeat(32), release.sha256)
    }

    @Test
    fun refusesFilesItCannotCheck() {
        val bad =
            listOf(
                "",
                "<!DOCTYPE html>",
                "[]",
                "{}",
                latestJson().dropLast(5),
                latestJson(version = "0.2"),
                latestJson(size = "0"),
                latestJson(size = "\"many\""),
                latestJson(size = "${501L * 1024 * 1024}"),
                latestJson(sha256 = "abcd"),
            )
        for (text in bad) assertRefused(text)
    }

    @Test
    fun takesOnlyTheApkOfThatRelease() {
        val bad =
            listOf(
                "",
                APK.replace("https:", "http:"),
                APK.replace("github.com", "example.com"),
                APK.replace("github.com", "github.com@example.com"),
                APK.replace("leekh4232/", "someone/"),
                APK.replace("hossam-lecture-studio/releases", "other/releases"),
                APK.replace("android-v0.2.0", "android-v0.3.0"),
                APK.replace("android-v0.2.0", "desktop-v0.2.0"),
                APK.replace("android-v0.2.0/", "android-v0.2.0/../android-v0.1.0/"),
                APK.replace("android-v0.2.0/", "android-v0.2.0/%2e%2e%2f"),
                APK.replace(".apk", ".zip"),
                "$APK?a=.apk",
            )
        for (url in bad) assertRefused(latestJson(url = url))
        assertRefused(latestJson(version = "0.3.0"))
    }

    private fun assertRefused(text: String) {
        val error = assertThrows(text, UpdateException::class.java) { readLatest(text) }
        assertEquals(UpdateProblem.RELEASE, error.problem)
    }

    @Test
    fun onlyGitHubOverHttpsIsAllowed() {
        val good = listOf(APK, "https://release-assets.githubusercontent.com/a?b=c", "https://github.com:443/")
        val bad =
            listOf(
                "https://api.github.com/x",
                "http://github.com/a",
                "https://github.com.example.com/a",
                "https://example.com/github.com",
                "https://github.com@example.com/a",
                "https://someone@github.com/a",
                "https://github.com:8443/a",
                "https://raw.githubusercontent.com/a",
                "file:///github.com/a",
                "/a",
            )
        for (uri in good) assertTrue(uri, isAllowed(URI(uri)))
        for (uri in bad) assertFalse(uri, isAllowed(URI(uri)))
    }

    @Test
    fun checksOnceADay() {
        val day = 24 * 60 * 60 * 1000L
        assertTrue(isCheckDue(checkedAt = 0, now = 100 * day))
        assertFalse(isCheckDue(checkedAt = 100 * day, now = 101 * day - 1))
        assertTrue(isCheckDue(checkedAt = 100 * day, now = 101 * day))
        assertTrue(isCheckDue(checkedAt = 100 * day, now = 99 * day))
    }

    @Test
    fun copyStopsAtTheLimit() {
        val to = ByteArrayOutputStream()
        assertTrue(ByteArray(10).inputStream().copyUpTo(10, to))
        assertEquals(10, to.size())
        assertFalse(ByteArray(11).inputStream().copyUpTo(10, ByteArrayOutputStream()))
    }
}

internal const val APK =
    "https://github.com/leekh4232/hossam-lecture-studio/releases/download/android-v0.2.0/hossam-lecture-studio-android-0.2.0.apk"

internal fun latestJson(
    version: String = "0.2.0",
    url: String = APK,
    size: String = "1234",
    sha256: String = "ab".repeat(32),
) = """{"version":"$version","versionCode":2,"notes":"바뀐 것\n","url":"$url","size":$size,"sha256":"$sha256"}"""
