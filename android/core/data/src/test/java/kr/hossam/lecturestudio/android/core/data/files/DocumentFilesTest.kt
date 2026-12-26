package kr.hossam.lecturestudio.android.core.data.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import androidx.test.core.app.ApplicationProvider
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.DocumentKind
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DocumentFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var provider: FakeDocumentsProvider
    private lateinit var files: DocumentFiles
    private val resolver get() = ApplicationProvider.getApplicationContext<Context>().contentResolver

    @Before
    fun setUp() {
        provider = Robolectric.buildContentProvider(FakeDocumentsProvider::class.java).create(AUTHORITY).get()
        files = DocumentFiles(resolver, SharedStorage(ApplicationProvider.getApplicationContext(), { false }, { emptyList() }))
    }

    private fun DocumentFiles.opened(uri: Uri) = (open(uri) as Outcome.Ok).value

    private fun doc(
        name: String,
        flags: Int?,
        allowsReadWrite: Boolean,
        lastModified: Long? = null,
    ): Uri {
        val file = folder.newFile(name).apply { writeBytes(ByteArray(100) { it.toByte() }) }
        provider.docs[name] = FakeDocumentsProvider.Doc(file, flags, allowsReadWrite, lastModified)
        return Uri.parse("content://$AUTHORITY/document/$name")
    }

    @Test
    fun readWriteAndSupportsWriteIsWritable() {
        files.opened(doc("a.pdf", Document.FLAG_SUPPORTS_WRITE, allowsReadWrite = true, lastModified = 42L)).use {
            assertTrue(it.writable)
            assertEquals("a.pdf", it.displayName)
            assertEquals(100L, it.size)
            assertEquals(42L, it.lastModified)
        }
    }

    @Test
    fun readOnlyDescriptorIsNotWritable() {
        files.opened(doc("b.pdf", Document.FLAG_SUPPORTS_WRITE, allowsReadWrite = false)).use {
            assertFalse(it.writable)
            assertNull(it.lastModified)
        }
    }

    /** 「모든 파일에 대한 접근」을 켜면 넘겨받은 주소 그대로 쓸 수 있게 되는 제공자가 있음 */
    @Test
    fun placeThatBecameWritableIsSavedInPlace() {
        val uri = doc("a.pdf", Document.FLAG_SUPPORTS_WRITE, allowsReadWrite = false)
        assertNull(files.saveable(uri))
        provider.docs["a.pdf"] =
            FakeDocumentsProvider.Doc(provider.docs.getValue("a.pdf").file, Document.FLAG_SUPPORTS_WRITE, allowsReadWrite = true, 42L)
        assertEquals(uri to 42L, files.saveable(uri))
    }

    @Test
    fun missingSupportsWriteFlagIsNotWritable() {
        files.opened(doc("c.pdf", Document.FLAG_SUPPORTS_DELETE, allowsReadWrite = true)).use { assertFalse(it.writable) }
        files.opened(doc("d.pdf", null, allowsReadWrite = true)).use { assertFalse(it.writable) }
    }

    @Test
    fun anyExceptionOfTheProviderMeansTheFileCannotBeOpened() {
        for (fault in listOf(
            IllegalArgumentException(),
            UnsupportedOperationException(),
            IllegalStateException(),
            NullPointerException(),
        )) {
            val uri = doc("${fault.javaClass.simpleName}.pdf", null, allowsReadWrite = true)
            val doc = provider.docs.getValue(uri.lastPathSegment!!)
            provider.docs[uri.lastPathSegment!!] = FakeDocumentsProvider.Doc(doc.file, null, allowsReadWrite = true, fault = fault)
            assertEquals(Outcome.Failed(AppError.Lost), files.open(uri))
            assertFalse(files.reachable(uri))
            assertNull(files.fingerprint(uri))
            assertEquals(DocumentKind.PDF, files.kind(uri))
            assertEquals(Written.Untouched, files.write(uri, keep = 0, doc.file))
        }
    }

    @Test
    fun lectureSavedWithoutItsExtensionOpensAsLecture() {
        provider.mime = "application/octet-stream"
        val lecture = doc("3주차", null, allowsReadWrite = true)
        val other = doc("메모", null, allowsReadWrite = true)
        folder.root.resolve("3주차").writeBytes("PK\u0003\u0004".toByteArray())
        assertEquals(DocumentKind.LESSON, files.kind(lecture))
        assertEquals(DocumentKind.PDF, files.kind(other))
        // 이름을 바꿔 주지 않는 제공자에서는 그대로 둠
        assertEquals(lecture, files.withExtension(lecture, "lecture"))
    }

    @Test
    fun copyIsOtherFileButMissingOneIsNot() {
        val a = doc("a.pdf", null, allowsReadWrite = true)
        val copy = doc("copy.pdf", null, allowsReadWrite = true)
        assertTrue(files.isOther(a, copy))
        assertFalse(files.isOther(a, a))
        assertFalse(files.isOther(a, Uri.parse("content://$AUTHORITY/document/none.pdf")))
        assertEquals(Place.Unseen, files.compare(a, Uri.parse("content://$AUTHORITY/document/none.pdf")))
    }

    @Test
    fun missingFileOrRealFileWithoutAccessIsLost() {
        val lost = Outcome.Failed(AppError.Lost)
        assertEquals(lost, files.open(Uri.parse("content://$AUTHORITY/document/none.pdf")))
        assertEquals(lost, files.open(Uri.fromFile(folder.newFile("e.pdf"))))
    }

    @Test
    fun fingerprintMatchesFileFingerprint() {
        val uri = doc("f.pdf", null, allowsReadWrite = false)
        val expected =
            folder.root
                .resolve("f.pdf")
                .inputStream()
                .use { FileFingerprint.of(it.channel) }
        assertEquals(expected, files.fingerprint(uri))
    }

    /** 파이프는 채널의 크기가 늘 0이라, 채널로 세면 다른 파일끼리 같은 문서로 보임 */
    @Test
    fun pipesAreReadToTheEnd() {
        val opened = ParcelFileDescriptor.open(folder.newFile("a.md").apply { writeText("abc") }, ParcelFileDescriptor.MODE_READ_ONLY)
        val pipe =
            object : ParcelFileDescriptor(opened) {
                override fun getStatSize() = -1L
            }
        assertEquals(FileFingerprint.of("abc".byteInputStream()), FileFingerprint.of(pipe))
    }

    @Test
    fun keepAccessNeedsPersistableFlag() {
        val uri = doc("g.pdf", null, allowsReadWrite = true)
        assertFalse(files.keepAccess(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        assertTrue(resolver.persistedUriPermissions.isEmpty())

        val all =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        assertTrue(files.keepAccess(uri, all))
        val held = resolver.persistedUriPermissions.single()
        assertTrue(held.isReadPermission && held.isWritePermission)
        assertTrue(files.hasKeptAccess(uri))

        files.releaseAccess(uri)
        assertTrue(resolver.persistedUriPermissions.isEmpty())
        assertFalse(files.hasKeptAccess(uri))
    }

    @Test
    fun reachableOnlyWhenProviderKnowsDocument() {
        assertTrue(files.reachable(doc("h.pdf", null, allowsReadWrite = false)))
        // 옮겨지거나 지워진 문서: 문서 제공자가 null을 돌려줌
        assertFalse(files.reachable(Uri.parse("content://$AUTHORITY/document/gone.pdf")))
    }

    @Test
    fun writableNeedsBothConditions() {
        assertTrue(isWritable(true, Document.FLAG_SUPPORTS_WRITE or Document.FLAG_SUPPORTS_DELETE))
        assertFalse(isWritable(false, Document.FLAG_SUPPORTS_WRITE))
        assertFalse(isWritable(true, Document.FLAG_SUPPORTS_DELETE))
        assertFalse(isWritable(true, null))
    }

    private companion object {
        const val AUTHORITY = "kr.hossam.lecturestudio.android.test.documents"
    }
}
