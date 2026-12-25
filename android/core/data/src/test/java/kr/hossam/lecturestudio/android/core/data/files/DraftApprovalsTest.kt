package kr.hossam.lecturestudio.android.core.data.files

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/** PC판의 approve.rs에 든 시험과 같은 경우 */
@RunWith(RobolectricTestRunner::class)
class DraftApprovalsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var lecture: File
    private lateinit var approvals: DraftApprovals
    private lateinit var saving: LessonSaving
    private val draft get() = File(lecture, "draft.json")
    private val uri get() = Uri.fromFile(draft)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val top = folder.newFolder("shared").canonicalFile
        val storage = SharedStorage(context, { true }, { listOf(StorageVolume("내장 저장공간", top)) })
        val files = DocumentFiles(context.contentResolver, storage)
        lecture = File(top, "강의")
        approvals = DraftApprovals(files, File(folder.root, "app/approvals"))
        saving = LessonSaving(files, storage)
    }

    private fun write(
        name: String,
        text: String = "one",
    ) = File(lecture, name).apply {
        parentFile!!.mkdirs()
        writeText(text)
    }

    private fun approved() =
        approvals.standing(uri).run {
            approval != null &&
                approval!!.files == files &&
                approval!!.draft == draft.readText()
        }

    private fun approve() = approvals.approve(uri, draft.readText(), approvals.standing(uri).files!!, now = 7)

    @Test
    fun `an approval is of what was shown and kept out of the lecture`() {
        write("draft.json", """{"document":"a.pdf"}""")
        write("a.pdf")
        write("b.md")
        val files = approvals.standing(uri).files!!
        assertFalse(approvals.approve(uri, """{"document":"a.pdf"} """, files, 7))
        assertFalse(approvals.approve(uri, draft.readText(), "another", 7))
        assertNull(approvals.standing(uri).approval)
        assertTrue(approve())
        assertTrue(approved())
        assertEquals(7, approvals.standing(uri).approval!!.at)
        assertEquals(3, lecture.list()!!.size)

        // PDF는 그 파일 하나만 봄
        write("b.md", "two")
        assertTrue(approved())
        write("a.pdf", "two")
        assertFalse(approved())

        val moved = File(lecture.parentFile, "옮김")
        assertTrue(lecture.renameTo(moved))
        assertNull(approvals.standing(Uri.fromFile(File(moved, "draft.json"))).approval)
    }

    @Test
    fun `a document is all in its folder but what is made of the draft`() {
        write("draft.json", """{"document":"deck/index.html"}""")
        listOf("deck/index.html", "deck/audio/a.mp3", "pic.png").forEach { write(it) }
        assertTrue(approve())
        assertFalse(approvals.standing(uri).voiced)
        val made =
            listOf("lesson.json", "lesson.before-edit.json", "draft.before-edit.json", "audio/s1.wav", "recording/sound.pcm") +
                listOf("a.lecture", ".git/config", "deck/node_modules/x/a.js")
        for (name in made) {
            write(name, "x")
            assertTrue(name, approved())
        }
        assertTrue(approvals.standing(uri).voiced)
        for (name in listOf("pic.png", "deck/audio/a.mp3", "new.css")) {
            write(name, "two")
            assertFalse(name, approved())
            assertTrue(approve())
        }
        // 링크는 가리키는 곳의 글로만 봄
        val outside = folder.newFile("outside")
        Files.createSymbolicLink(File(lecture, "link").toPath(), outside.toPath())
        assertFalse(approved())
        assertTrue(approve())
        outside.writeText("two")
        assertTrue(approved())
        File(lecture, "deck/index.html").delete()
        val now = approvals.standing(uri)
        assertNull(now.files)
        assertEquals("파일이 없습니다: deck/index.html", now.wrong)
    }

    @Test
    fun `a file of the lecture that says it is approved approves nothing`() {
        write("draft.json", """{"document":"a.pdf","approved":true,"approval":{"at":1}}""")
        write("a.pdf")
        write("approvals/x.json", """{"at":1}""")
        assertNull(approvals.standing(uri).approval)
    }

    @Test
    fun `a glance tells when the draft or its files change`() {
        write("draft.json", """{"document":"a.html"}""")
        write("a.html")
        val before = approvals.glance(uri)
        assertEquals(before, approvals.glance(uri))
        write("b.css")
        assertEquals(before.first, approvals.glance(uri).first)
        assertFalse(before.second == approvals.glance(uri).second)
        write("draft.json", "쓰다 만 {")
        assertEquals("쓰다 만 {" to "", approvals.glance(uri))
    }

    @Test
    fun `a draft is saved as a lecture is, with what it was at first beside it`() {
        write("draft.json", "처음")
        val saved = saving.save(uri, "둘째", LessonStamp("처음"), force = false) as LessonSaved.Done
        assertTrue(saving.save(uri, "셋째", saved.stamp, force = false) is LessonSaved.Done)
        assertEquals("셋째", draft.readText())
        assertEquals("처음", File(lecture, "draft.before-edit.json").readText())
        assertEquals(LessonSaved.Changed, saving.save(uri, "넷째", saved.stamp, force = false))
        assertEquals(listOf("draft.before-edit.json", "draft.json"), lecture.list()!!.sorted())
        assertNotNull(approvals.standing(uri))
    }
}
