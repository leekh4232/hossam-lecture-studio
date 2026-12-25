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
    fun readsTheOnlyApk() {
        val release = readLatest("[${json()}]")!!
        assertEquals(Version(0, 2, 0), release.version)
        assertEquals("바뀐 것", release.notes)
        assertEquals(URI(APK), release.url)
        assertEquals(1234L, release.size)
        assertEquals("ab".repeat(32), release.sha256)
    }

    @Test
    fun picksTheNewestAndroidRelease() {
        val others =
            listOf(
                json(tag = "desktop-v9.0.0"),
                json(tag = "v9.0.0"),
                json(tag = "android-latest"),
                json(tag = "android-v9.0.0", prerelease = true),
            )
        assertNull(readLatest("[]"))
        assertNull(readLatest(others.toString()))
        val mixed = others + json(tag = "android-v0.9.0") + json(tag = "android-v0.10.0") + json(tag = "android-v0.2.0")
        assertEquals(Version(0, 10, 0), readLatest(mixed.toString())?.version)
    }

    @Test
    fun refusesReleasesItCannotCheck() {
        val bad =
            listOf(
                "not json",
                "{}",
                "[${json(assets = apk(name = "app.zip"))}]",
                "[${json(assets = apk(digest = "null"))}]",
                "[${json(assets = apk(digest = "\"sha256:abcd\""))}]",
                "[${json(assets = apk(size = "0"))}]",
                "[${json(assets = apk(url = "http://github.com/a.apk"))}]",
                "[${json(assets = apk(url = "https://example.com/a.apk"))}]",
                "[${json(assets = "${apk()},${apk()}")}]",
            )
        for (text in bad) {
            val error = assertThrows(text, UpdateException::class.java) { readLatest(text) }
            assertEquals(UpdateProblem.RELEASE, error.problem)
        }
    }

    @Test
    fun onlyGitHubOverHttpsIsAllowed() {
        val good = listOf("https://api.github.com/x", APK, "https://release-assets.githubusercontent.com/a?b=c", "https://github.com:443/")
        val bad =
            listOf(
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

    private fun apk(
        name: String = "hossam-lecture-studio-android-0.2.0.apk",
        size: String = "1234",
        digest: String = "\"sha256:${"AB".repeat(32)}\"",
        url: String = APK,
    ) = """{"name":"$name","size":$size,"digest":$digest,"browser_download_url":"$url"}"""

    private fun json(
        tag: String = "android-v0.2.0",
        assets: String = apk(),
        prerelease: Boolean = false,
    ) = """{"tag_name":"$tag","body":"바뀐 것\r\n","draft":false,"prerelease":$prerelease,"assets":[{"name":"notes.txt"},$assets]}"""

    private companion object {
        const val APK =
            "https://github.com/leekh4232/hossam-lecture-studio/releases/download/android-v0.2.0/hossam-lecture-studio-android-0.2.0.apk"
    }
}
