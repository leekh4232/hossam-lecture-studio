package kr.hossam.lecturestudio.android.core.model.lesson

import org.junit.Assert.assertEquals
import org.junit.Test

/** PC판의 `desktop/test/approval.test.ts`와 같은 경우 */
class DraftChangesTest {
    private val say = """["말",{"say":"숫자는 삼","text":"숫자는 3","sources":["a"]}]"""
    private val steps = """[{"do":"box","target":{"text":"말"},"on":"말"}]"""
    private val sources = """[{"id":"a","title":"자료"},{"id":"b","title":"안 쓴 자료"}]"""

    private fun scene(
        id: String,
        say: String = this.say,
        steps: String = this.steps,
        more: String = "",
    ) = """{"id":"$id","page":1,"say":$say,"steps":$steps$more}"""

    private fun draft(
        scenes: List<String> = listOf("s1", "s2", "s3", "s4").map { scene(it) },
        title: String = "강의",
        document: String = "a.pdf",
        sources: String = this.sources,
        more: String = "",
    ) = """{"format":"hossam-lecture-draft","version":1,"title":"$title","document":"$document","sources":$sources,""" +
        """"scenes":[${scenes.joinToString(",")}]$more}"""

    private fun since(
        now: String,
        sameFiles: Boolean = true,
    ) = changesSince(draft(), now, sameFiles).run { whole.size to scenes.sorted().joinToString(",") }

    private fun with(second: String) = since(draft(listOf(scene("s1"), second, scene("s3"), scene("s4"))))

    @Test
    fun `what does not change the lecture leaves its approval`() {
        assertEquals(0 to "", since(draft()))
        val turned =
            """{"steps":[{"on":"말","mood":1,"target":{"mood":1,"text":"말"},"do":"box"}],"mood":1,"note":"더 짧게",
                "say":[{"say":"말"},{"sources":["a"],"text":"숫자는 3","say":"숫자는 삼"}],"page":1.0,"id":"s2"}"""
        assertEquals(0 to "", with(turned))
        assertEquals(0 to "", since(draft(more = ""","about":{"topic":"다른 주제"},"mood":1""")))
        assertEquals(0 to "", since(draft(sources = sources.replace("안 쓴", "바뀐"))))
    }

    @Test
    fun `what changes it is told of by its scene, or of the whole`() {
        val changed =
            listOf(""","page":2""", ""","lead_ms":1""", ""","keep_marks":true""", ""","chapter":"장"""", ""","quiz":{}""").map {
                scene("s2", more = it)
            } +
                listOf(
                    scene("s2", say = """["다른 말"]"""),
                    scene("s2", say = say.replace("}", ""","unsure":"모름"}""")),
                    scene("s2", steps = "[]"),
                    scene("s2", steps = steps.replace(""""text":"말"""", """"text":"말","nth":2""")),
                    scene("s2", steps = steps.replace(""""on":"말"""", """"on":"숫자"""")),
                )
        for (each in changed) assertEquals(each, 0 to "s2", with(each))
        val all = "s1,s2,s3,s4"
        assertEquals(1 to "", since(draft(title = "다른 강의")))
        assertEquals(1 to "", since(draft(more = ""","video":{"width":1280}""")))
        assertEquals(1 to all, since(draft(document = "b.pdf")))
        assertEquals(1 to all, since(draft(), sameFiles = false))
        assertEquals(0 to all, since(draft(sources = sources.replace("\"자료", "\"바뀐 자료"))))
    }

    /** docs/DRAFT.md 「승인」: 승인할 때 없던 장면, id가 없는 장면, 이미 있는 id의 사본 */
    @Test
    fun `a scene without a name or a copy of another takes the approval back`() {
        val four = listOf("s1", "s2", "s3", "s4").map { scene(it) }
        val nameless = scene("s5").replace(""""id":"s5",""", "")
        for (at in listOf(0, 4)) {
            val with = { more: String -> since(draft(four.toMutableList().apply { add(at, more) })) }
            assertEquals(1 to "", with(nameless))
            assertEquals(1 to "", with(scene("")))
            assertEquals(1 to "", with("3"))
            assertEquals(1 to "s2", with(scene("s2")))
            assertEquals(1 to "s2", with(scene("s2", say = """["다른 말"]""")))
        }
    }

    @Test
    fun `a draft approved while the rules were looser is still compared`() {
        val loose = draft(title = "두 줄\n제목")
        assertEquals(1, changesSince(loose, draft(), sameFiles = true).whole.size)
    }

    @Test
    fun `scenes that came, went and moved`() {
        val order = { ids: List<String> -> since(draft(ids.map { scene(it) })) }
        assertEquals(0 to "new", order(listOf("s1", "s2", "new", "s3", "s4")))
        assertEquals(1 to "", order(listOf("s1", "s3", "s4")))
        assertEquals(0 to "s4", order(listOf("s4", "s1", "s2", "s3")))
        assertEquals(0 to "s1", order(listOf("s2", "s3", "s4", "s1")))
        assertEquals(4 to "", order(emptyList()))
        assertEquals(6 to "", since("3"))
    }
}
