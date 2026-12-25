package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Test

class DraftSentencesTest {
    private val draft =
        LessonDraft.of(
            """{"mood":1.50,"scenes":[{"id":"s1","say":["하나",{"mood":2,"say":"둘","sources":["a"],"unsure":"모름"}],"page":1}]}""",
        )

    private val LessonDraft.say get() = (scene(0)["say"] as JsonArray).toString()

    @Test
    fun `only what is changed is written`() {
        assertEquals("""["셋",{"mood":2,"say":"둘","sources":["a"],"unsure":"모름"}]""", draft.setSay(0, 0, "셋").say)
        val shown = draft.setShown(0, 0, " 1 ")
        assertEquals("""[{"say":"하나","text":"1"},{"mood":2,"say":"둘","sources":["a"],"unsure":"모름"}]""", shown.say)
        assertEquals("""["하나",{"mood":2,"say":"셋","sources":["a"],"unsure":"모름"}]""", draft.setSay(0, 1, "셋").say)
        assertEquals("""["하나",{"mood":2,"say":"둘","sources":["a"]}]""", draft.confirmSentence(0, 1).say)
        assertEquals(draft, draft.setShown(0, 0, " "))
    }

    @Test
    fun `sentences and notes come and go in their place`() {
        val more = draft.addSentence(0, 1, "사이")
        assertEquals(draft.say.replace("\"하나\",", "\"하나\",\"사이\","), more.say)
        assertEquals(draft, more.removeSentence(0, 1))
        val noted = draft.setNote(0, " 더 짧게\n")
        assertEquals(listOf("id", "say", "page", "note"), noted.scene(0).keys.toList())
        assertEquals("\"더 짧게\"", noted.scene(0)["note"].toString())
        assertEquals(draft, noted.setNote(0, " "))
        assertEquals(
            "1.50",
            noted.text
                .lines()[1]
                .substringAfter(": ")
                .trimEnd(','),
        )
    }
}
