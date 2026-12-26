package kr.hossam.lecturestudio.android.core.data.files

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
class SharedStorageTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var top: File
    private lateinit var storage: SharedStorage
    private lateinit var files: DocumentFiles
    private var granted = true

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        top = folder.newFolder("shared").canonicalFile
        storage = SharedStorage(context, { granted }, { listOf(StorageVolume("내장 저장공간", top)) })
        files = DocumentFiles(context.contentResolver, storage)
    }

    private fun file(
        path: String,
        text: String = path,
    ) = File(top, path).apply {
        parentFile?.mkdirs()
        writeText(text)
    }

    private fun DocumentFolder.text(vararg path: String) = open(path.toList())?.use { it.readBytes().decodeToString() }

    @Test
    fun resolvesOnlyInsideVolume() {
        val inside = file("Download/a.pdf")
        val outside = folder.newFile("private.pdf")
        assertEquals(inside, storage.resolve(inside.path))
        assertNull(storage.resolve(outside.path))
        assertNull(storage.resolve("${top.path}/Download/../../private.pdf"))
        val link = Files.createSymbolicLink(File(top, "link.pdf").toPath(), outside.toPath())
        assertNull(storage.resolve(link.toString()))
        granted = false
        assertNull(storage.resolve(inside.path))
    }

    @Test
    fun otherAppsDataIsNeverShared() {
        assertNull(storage.resolve(file("Android/data/app/a.pdf").path))
        assertNull(storage.resolve("${top.path}/android/obb/a.pdf"))
        // 맨 위가 아닌 곳의 같은 이름은 사용자의 폴더
        val lecture = file("Download/Android/a.pdf")
        assertEquals(lecture, storage.resolve(lecture.path))
    }

    @Test
    fun listsFoldersAndOpenableFiles() {
        listOf("a.pdf", "b.txt", ".hidden.pdf", "Download/c.md", "Android/data/d.pdf", ".secret/e.pdf").forEach { file(it) }
        val entries = runBlocking { storage.list(top) }.orEmpty()
        assertEquals(setOf("a.pdf" to false, "Download" to true), entries.map { it.file.name to it.isFolder }.toSet())
        assertNull(runBlocking { storage.list(folder.root) })
        assertNull(runBlocking { storage.list(File(top, "gone")) })
    }

    @Test
    fun realFileOpensWritesAndDeletes() {
        val pdf = file("Download/강의 1.pdf", "0123456789")
        val uri = Uri.fromFile(pdf)
        (files.open(uri) as Outcome.Ok).value.use {
            assertTrue(it.writable)
            assertEquals("강의 1.pdf", it.displayName)
            assertEquals(10L, it.size)
        }
        assertTrue(files.reachable(uri))
        assertEquals(Written.Done, files.write(uri, keep = 4, folder.newFile("tail").apply { writeText("abc") }))
        assertEquals("0123abc", pdf.readText())
        files.delete(uri)
        assertFalse(files.reachable(uri))
    }

    @Test
    fun missingRealFileIsNotCreated() {
        val gone = File(top, "gone.pdf")
        assertEquals(Outcome.Failed(AppError.Lost), files.open(Uri.fromFile(gone)))
        assertFalse(gone.exists())
    }

    @Test
    fun documentReadsOnlyInsideItsFolder() {
        file("site/index.html")
        file("site/assets/a.js")
        file("secret.txt")
        folder.newFile("private.txt")
        Files.createSymbolicLink(File(top, "site/out").toPath(), folder.root.toPath())
        val site = files.folderAround(Uri.fromFile(File(top, "site/index.html")))!!
        assertEquals("site/assets/a.js", site.text("assets", "a.js"))
        assertNull(site.text("..", "secret.txt"))
        assertNull(site.text("assets", "..", "..", "secret.txt"))
        assertNull(site.text("../secret.txt"))
        assertNull(site.text("out", "private.txt"))
        assertNull(site.text("assets"))
    }

    @Test
    fun documentAtTopDoesNotGetWholeStorage() {
        assertNull(files.folderAround(Uri.fromFile(file("index.html"))))
    }

    @Test
    fun sameContentNeedsEveryByte() {
        val bytes = ByteArray(700_000) { (it % 251).toByte() }
        val given = folder.newFile("given.pdf").apply { writeBytes(bytes) }
        val same = file("same.pdf").apply { writeBytes(bytes) }
        // 파일 지문은 가운데가 바뀐 큰 파일을 알아보지 못하므로 여기서는 전체를 견줌
        val middle = file("middle.pdf").apply { writeBytes(bytes.copyOf().also { it[350_000] = 99 }) }
        val longer = file("longer.pdf").apply { writeBytes(bytes + 1) }
        ParcelFileDescriptor.open(given, ParcelFileDescriptor.MODE_READ_ONLY).use {
            assertTrue(hasSameContent(it, same))
            assertFalse(hasSameContent(it, middle))
            assertFalse(hasSameContent(it, longer))
        }
    }

    @Test
    fun innerPathsBecomeSharedPaths() {
        val shared = "/storage/emulated/0/Download/a.pdf"
        for (path in listOf("/data/media/0/Download/a.pdf", "/mnt/user/0/emulated/0/Download/a.pdf", shared)) {
            assertEquals(shared, sharedPath(path))
        }
        assertEquals("/storage/12AB-34CD/a.pdf", sharedPath("/mnt/media_rw/12AB-34CD/a.pdf"))
        assertEquals("/data/user/0/app/cache/a.pdf", sharedPath("/data/user/0/app/cache/a.pdf"))
    }

    @Test
    fun systemDocumentIdsTellPlace() {
        val volumes = "com.android.externalstorage.documents"
        val downloads = "com.android.providers.downloads.documents"
        assertEquals(DocumentPlace.InVolume("primary", "Download/a:b.pdf"), placeOfDocument(volumes, "primary:Download/a:b.pdf"))
        assertEquals(DocumentPlace.AtPath("/storage/emulated/0/a.pdf"), placeOfDocument(downloads, "raw:/storage/emulated/0/a.pdf"))
        assertEquals(DocumentPlace.InMedia(12), placeOfDocument(downloads, "msf:12"))
        assertEquals(DocumentPlace.InMedia(7), placeOfDocument("com.android.providers.media.documents", "document:7"))
        assertNull(placeOfDocument(downloads, "12"))
        assertNull(placeOfDocument("com.example.files", "primary:a.pdf"))
    }

    @Test
    fun copiesGetNumbers() {
        val first = files.newCopy("강의.pdf")
        val second = files.newCopy("강의.pdf")
        val copies = File(top, COPY_FOLDER)
        assertEquals(listOf("강의.pdf", "강의 (1).pdf").map { Uri.fromFile(File(copies, it)) }, listOf(first, second))
        assertEquals("a.b (2).pdf", numbered("a.b.pdf", 2))
    }

    @Test
    fun copyNameCannotLeaveFolder() {
        assertEquals("_._evil.pdf", fileName("../evil.pdf"))
        assertEquals("a_b_.pdf", fileName("a/b?.pdf"))
        assertEquals("_", fileName(""))
        // 번호를 붙여도 저장소의 한도 255바이트를 넘지 않음
        for (stem in listOf("가".repeat(120), "a".repeat(250), "😀".repeat(80))) {
            val short = fileName("$stem.pdf")
            assertTrue(short.endsWith(".pdf") && stem.startsWith(short.removeSuffix(".pdf")))
            assertTrue(numbered(short, 9999).encodeToByteArray().size in 245..255)
        }
    }
}
