package kr.hossam.lecturestudio.android.feature.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.security.MessageDigest

/** `tools/make_latest_json.py`가 만든 파일을 앱이 읽는지. APK를 읽는 빌드 도구는 정해 둔 답을 하는 것으로 바꿈 */
class MakeLatestJsonTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val output by lazy { File(folder.root, "latest.json") }

    @Before
    fun needsAShell() = assumeFalse(System.getProperty("os.name").orEmpty().startsWith("Windows"))

    @Test
    fun theAppReadsWhatItMakes() {
        assertEquals(0, make())
        val release = readLatest(output.readText())
        assertEquals(Version(0, 2, 0), release.version)
        assertEquals("- \"따옴표\"와 \\\n- 둘째 줄", release.notes)
        assertEquals(URI(APK), release.url)
        assertEquals(3L, release.size)
        assertEquals(MessageDigest.getInstance("SHA-256").digest("apk".toByteArray()).toHexString(), release.sha256)
    }

    @Test
    fun makesNothingTheAppWouldRefuse() {
        val made =
            listOf(
                make(id = "$ID.debug"),
                make(version = "0.2"),
                make(name = "app-release.apk"),
                make(name = "hossam-lecture-studio-android-0.3.0.apk"),
                make(signed = false),
                make(notes = " \n"),
            )
        assertEquals(List(made.size) { 1 }, made)
        assertFalse(output.exists())
    }

    private fun make(
        id: String = ID,
        version: String = "0.2.0",
        name: String = "hossam-lecture-studio-android-0.2.0.apk",
        signed: Boolean = true,
        notes: String = "- \"따옴표\"와 \\\n- 둘째 줄\n",
    ): Int {
        val sdk = folder.newFolder()
        tool(sdk, "aapt2", "echo \"package: name='$id' versionCode='2' versionName='$version' compileSdkVersion='37'\"")
        tool(sdk, "apksigner", if (signed) "echo 'Signer #1'" else "exit 1")
        val apk = File(sdk, name).apply { writeText("apk") }
        val text = File(sdk, "notes.md").apply { writeText(notes) }
        // 시험은 모듈 폴더에서 돎
        val process =
            ProcessBuilder("python3", "../../tools/make_latest_json.py", apk.path, text.path, output.path)
                .redirectErrorStream(true)
                .redirectOutput(File(sdk, "log"))
        process.environment()["ANDROID_HOME"] = sdk.path
        return process.start().waitFor()
    }

    private fun tool(
        sdk: File,
        name: String,
        does: String,
    ) = File(sdk, "build-tools/37.0.0/$name").run {
        parentFile!!.mkdirs()
        writeText("#!/bin/sh\n$does\n")
        setExecutable(true)
    }

    private companion object {
        const val ID = "kr.hossam.lecturestudio.android"
    }
}
