package kr.hossam.lecturestudio.android.engine.pdf

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfNoteMarkTest {
    // 0.1.5가 만든 가로형 줄 노트의 내용
    private val ys =
        listOf(
            "517.19",
            "494.51",
            "471.83",
            "449.15",
            "426.48",
            "403.80",
            "381.12",
            "358.44",
            "335.77",
            "313.09",
            "290.41",
            "267.74",
            "245.06",
            "222.38",
            "199.70",
            "177.03",
            "154.35",
            "131.67",
            "109.00",
            "86.32",
            "63.64",
            "40.96",
        )
    private val lined = "0.702 0.765 0.820 RG 0.50 w\n" + ys.joinToString("") { "34.02 $it m 807.98 $it l S\n" }

    private fun title(y: String) = "BT 0.275 0.322 0.357 rg /F0 22.00 Tf 34.02 $y Td <0012001000120016034A33F0> Tj ET\nBT 1 0 0 rg"

    @Test
    fun oldLinedNoteIsKnownByItsWholeContent() {
        assertTrue(isOldNote(lined, wide = true))
        assertFalse(isOldNote(lined.replace("40.96", "40.97"), wide = true))
        assertFalse(isOldNote(lined + "0 0 m", wide = true))
    }

    @Test
    fun oldPlannerIsKnownByItsTitle() {
        assertTrue(isOldNote(title("787.98"), wide = false))
        assertTrue(isOldNote(title("540.98"), wide = true))
        assertFalse(isOldNote(title("540.98"), wide = false))
        assertFalse(isOldNote("q\n" + title("787.98"), wide = false))
    }

    @Test
    fun emptyPageIsNotTakenForANote() {
        assertFalse(isOldNote("", wide = false))
    }
}
