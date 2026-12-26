package kr.hossam.lecturestudio.android.feature.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.HttpURLConnection
import java.security.MessageDigest

class GitHubTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val asked = mutableListOf<String>()

    @Test
    fun followsTheLatestFileToItsHost() {
        val release = gitHub(LATEST to redirect(ASSET), ASSET to Answer(200, latestJson())).latest()
        assertEquals(Version(0, 2, 0), release?.version)
        assertEquals(listOf(LATEST, ASSET), asked)
    }

    @Test
    fun nothingIsNewUntilTheFileIsThere() {
        assertNull(gitHub(LATEST to Answer(404)).latest())
    }

    @Test
    fun aBusyServerMeansLater() {
        for (code in listOf(403, 429, 500, 502, 503)) {
            assertProblem(UpdateProblem.SERVER) { gitHub(LATEST to Answer(code)).latest() }
        }
    }

    @Test
    fun refusesWhatItCannotRead() {
        assertProblem(UpdateProblem.RELEASE) { gitHub(LATEST to Answer(200, "<!DOCTYPE html>")).latest() }
        assertProblem(UpdateProblem.RELEASE) { gitHub(LATEST to Answer(200, latestJson() + " ".repeat(1024 * 1024))).latest() }
        assertProblem(UpdateProblem.RELEASE) { gitHub(LATEST to redirect("https://example.com/latest.json")).latest() }
        assertEquals(LATEST, asked.last())
    }

    @Test
    fun checksTheDownloadedFile() {
        val sha256 = MessageDigest.getInstance("SHA-256").digest("apk".toByteArray()).toHexString()
        val release = readLatest(latestJson(size = "3", sha256 = sha256))
        val file = folder.newFile()
        gitHub(APK to redirect(ASSET), ASSET to Answer(200, "apk")).download(release, file) {}
        assertEquals("apk", file.readText())
        for (body in listOf("ap", "apk!", "kpa")) {
            assertProblem(UpdateProblem.DAMAGED) { gitHub(APK to Answer(200, body)).download(release, file) {} }
        }
        assertProblem(UpdateProblem.RELEASE) { gitHub(APK to Answer(404)).download(release, file) {} }
        assertProblem(UpdateProblem.SERVER) { gitHub(APK to Answer(503)).download(release, file) {} }
    }

    private fun assertProblem(
        problem: UpdateProblem,
        act: () -> Unit,
    ) = assertEquals(problem, assertThrows(UpdateException::class.java) { act() }.problem)

    private class Answer(
        val code: Int,
        val body: String = "",
        val location: String? = null,
    )

    private fun redirect(to: String) = Answer(302, location = to)

    /** 정해 둔 주소에만 답하고, 물은 주소를 [asked]에 적음 */
    private fun gitHub(vararg answers: Pair<String, Answer>) =
        GitHub("test") { uri ->
            asked += uri.toString()
            val answer = answers.toMap()[uri.toString()] ?: throw IOException("$uri")
            object : HttpURLConnection(uri.toURL()) {
                override fun connect() = Unit

                override fun disconnect() = Unit

                override fun usingProxy() = false

                override fun getResponseCode() = answer.code

                override fun getHeaderField(name: String) = answer.location.takeIf { name == "Location" }

                override fun getInputStream() = answer.body.byteInputStream()
            }
        }

    private companion object {
        const val LATEST = "https://github.com/leekh4232/hossam-lecture-studio/releases/download/android-updater/latest.json"
        const val ASSET = "https://release-assets.githubusercontent.com/a?b=c"
    }
}
