package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** `pc-marks.json`은 PC판의 `desktop/src/ink/steps.ts`가 낸 값. 점은 아홉 개마다 하나와 끝 점만 있음 */
class MarksTest {
    private val cases =
        Json
            .parseToJsonElement(javaClass.getResource("/pc-marks.json")!!.readText())
            .jsonArray
            .map { it.jsonObject }

    @Test
    fun `the lines are those of the desktop edition`() {
        for (case in cases) {
            val step = Step.of(case.getValue("step").jsonObject)
            val told = case["key"].toString()
            assertEquals(told, case.number("seed"), step.seed(case.number("page").toInt()), 0.0)
            val boxes = case.getValue("rects").jsonArray.map(::boxOf)
            val from = case.getValue("from").takeIf { it != JsonNull }?.let(::boxOf)
            val lines = linesAt(step.shape!!, boxes, from, PEN_UNIT, case.number("seed"), case.number("t"))
            val expected = case.getValue("lines").jsonArray.map { it.jsonObject }
            assertEquals(told, expected.size, lines.size)
            for ((line, right) in lines.zip(expected)) {
                assertEquals(told, right.number("width"), line.width, 1e-9)
                val points = line.points.filterIndexed { i, _ -> i % 9 == 0 || i == line.points.lastIndex }
                val spots = right.getValue("points").jsonArray.map { it.numbers() }
                assertEquals(told, spots.size, points.size)
                for ((point, spot) in points.zip(spots)) {
                    assertEquals(told, spot[0], point.x, 1e-9)
                    assertEquals(told, spot[1], point.y, 1e-9)
                }
            }
        }
    }

    @Test
    fun `the time and the color of a step are those of the desktop edition`() {
        for (case in cases) {
            val step = Step.of(case.getValue("step").jsonObject)
            assertEquals(case.number("duration"), step.duration, 0.0)
            assertEquals(
                case
                    .getValue("color")
                    .jsonPrimitive.content
                    .lowercase(),
                "#%06x".format(step.color),
            )
        }
    }

    @Test
    fun `numbers are written as JavaScript does`() {
        val said = listOf("1e21", "1e20", "123456.789", "0.000001", "1e-7", "-2.50", "5e-324", "1.7976931348623157e308", "100", "0.1")
        val right =
            listOf(
                "1e+21",
                "100000000000000000000",
                "123456.789",
                "0.000001",
                "1e-7",
                "-2.5",
                "5e-324",
                "1.7976931348623157e+308",
                "100",
                "0.1",
            )
        assertEquals(right, said.map { jsNumber(it.toDouble()) })
    }

    private fun JsonObject.number(name: String) = getValue(name).jsonPrimitive.double

    private fun JsonElement.numbers() = (this as JsonArray).map { it.jsonPrimitive.double }

    private fun boxOf(said: JsonElement) = said.numbers().let { (a, b, c, d) -> Box(a, b, c, d) }
}
