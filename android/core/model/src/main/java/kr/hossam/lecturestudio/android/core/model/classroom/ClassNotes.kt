package kr.hossam.lecturestudio.android.core.model.classroom

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kr.hossam.lecturestudio.android.core.model.lesson.InkPoint
import kr.hossam.lecturestudio.android.core.model.lesson.InkStroke
import kr.hossam.lecturestudio.android.core.model.lesson.Spot
import kotlin.math.floor
import kotlin.math.min

// 수업하는 동안 들은 것(PC판 desktop/src/class/score.ts를 옮김). 한 줄에 하나씩 바로 적어 두어, 앱이 꺼져도 같은 것에서 강의를 만듦

/** 들은 것 하나. [t]는 녹음의 몇 ms인지 */
sealed interface ClassNote {
    val t: Double

    /** [t]부터 보인 쪽, 또는 [click]번 누른 슬라이드 */
    data class Place(
        override val t: Double,
        val page: Int,
        val click: Int,
    ) : ClassNote

    /** [t]부터 쓴 획. 강의의 `ink`와 같은 모양이고 점의 시각은 [t]부터 셈 */
    data class Written(
        override val t: Double,
        val ink: Int,
        val page: Int,
        val isMarker: Boolean,
        val color: String,
        val width: Double,
        val points: List<InkPoint>,
    ) : ClassNote

    /** [t]에 사라진 획들: 지웠거나 되돌렸음 */
    data class Gone(
        override val t: Double,
        val inks: List<Int>,
    ) : ClassNote
}

/** 적은 것의 첫 줄: 강의의 제목과 문서의 이름 */
data class ClassHead(
    val title: String,
    val document: String,
) {
    fun toLine() =
        buildJsonObject {
            put("title", title)
            put("document", document)
        }.toString()
}

fun ClassNote.toLine(): String =
    buildJsonObject {
        put("t", numberOf(t))
        when (this@toLine) {
            is ClassNote.Place -> {
                put("page", page)
                put("click", click)
            }
            is ClassNote.Written -> {
                put("ink", ink)
                put("page", page)
                put("pen", penOf(isMarker))
                put("color", color)
                put("width", numberOf(width))
                put("points", jsonOf(points))
            }
            is ClassNote.Gone -> put("gone", JsonArray(inks.map { JsonPrimitive(it) }))
        }
    }.toString()

/** [lines]에 적은 것. 적다가 끊긴 줄은 버림. 첫 줄이 없으면 null */
fun classNotesOf(lines: Sequence<String>): Pair<ClassHead, List<ClassNote>>? {
    val said =
        lines.mapNotNull {
            try {
                Json.parseToJsonElement(it) as? JsonObject
            } catch (_: SerializationException) {
                null
            }
        }
    var head: ClassHead? = null
    val notes = mutableListOf<ClassNote>()
    for (each in said) {
        if (head == null) {
            head = ClassHead(each["title"]?.jsonPrimitive?.content ?: return null, each["document"]?.jsonPrimitive?.content ?: return null)
        } else {
            notes += noteOf(each)
        }
    }
    return head?.let { it to notes }
}

private fun noteOf(said: JsonObject): ClassNote {
    val number = { name: String -> said.getValue(name).jsonPrimitive }
    val t = number("t").double
    said["gone"]?.let { gone -> return ClassNote.Gone(t, gone.jsonArray.map { it.jsonPrimitive.int }) }
    if ("ink" !in said) return ClassNote.Place(t, number("page").int, number("click").int)
    return ClassNote.Written(
        t = t,
        ink = number("ink").int,
        page = number("page").int,
        isMarker = number("pen").content == InkStroke.MARKER,
        color = number("color").content,
        width = number("width").double,
        points =
            said.getValue("points").jsonArray.map { point ->
                val (x, y, ms) = point.jsonArray.map { it.jsonPrimitive.double }
                InkPoint(x, y, ms)
            },
    )
}

internal fun penOf(isMarker: Boolean) = if (isMarker) InkStroke.MARKER else InkStroke.PEN

internal fun jsonOf(points: List<InkPoint>) =
    JsonArray(points.map { (x, y, ms) -> JsonArray(listOf(numberOf(x), numberOf(y), numberOf(ms))) })

/** 정수는 소수점 없이 적음 */
internal fun numberOf(value: Double) = if (value == floor(value)) JsonPrimitive(value.toLong()) else JsonPrimitive(value)

/** 기기의 시각이 녹음의 몇 ms인지. 멈춘 동안은 세지 않음 */
class ClassClock {
    private class Span(
        val from: Double,
        val ms: Double,
        val isOn: Boolean,
    )

    private val spans = mutableListOf<Span>()

    fun go(at: Double) {
        spans += Span(at, spans.lastOrNull()?.ms ?: 0.0, true)
    }

    /** [at]에 멈췄고 그때까지 녹음이 [ms]임 */
    fun pause(
        at: Double,
        ms: Double,
    ) {
        spans += Span(at, ms, false)
    }

    private fun spanAt(at: Double) = spans.indexOfLast { it.from <= at }

    /** 멈추지 않았는지. 시작하기 전에 들은 것은 처음부터 있는 것이라 담음 */
    fun isOn(at: Double) = spans.getOrNull(spanAt(at))?.isOn ?: true

    fun ms(at: Double): Double {
        val i = spanAt(at)
        val span = spans.getOrNull(i) ?: return 0.0
        if (!span.isOn) return span.ms
        return min(span.ms + at - span.from, spans.getOrNull(i + 1)?.ms ?: Double.MAX_VALUE)
    }
}

/** 문서가 수업에서 있던 일을 말하는 곳. 시각은 모두 기기가 켜진 뒤의 ms(`SystemClock.uptimeMillis`) */
interface ClassTelling {
    /** [page]쪽(1부터)이 [click]번 누른 모습으로 보임 */
    fun place(
        page: Int,
        click: Int,
        at: Double,
    )

    /** 획 하나. [points]는 쪽의 크기를 1로 보고 [width]는 100%로 볼 때의 화면 점. 담지 않으면 거짓 */
    fun line(
        line: TimedLine,
        points: List<Spot>,
        width: Double,
    ): Boolean

    fun gone(
        inks: List<Int>,
        at: Double,
    )

    /** 문서를 닫았거나 다른 내용으로 바뀌어 더 말할 수 없음 */
    fun closed()
}

/** 들은 것을 [clock]의 시각으로 바꿔 [write]로 넘김 */
class ClassScribe(
    private val clock: ClassClock,
    private val onClosed: () -> Unit,
    private val write: (ClassNote) -> Unit,
) : ClassTelling {
    override fun closed() = onClosed()

    override fun place(
        page: Int,
        click: Int,
        at: Double,
    ) = write(ClassNote.Place(clock.ms(at), page, click))

    override fun line(
        line: TimedLine,
        points: List<Spot>,
        width: Double,
    ): Boolean {
        val from = line.at.first()
        if (!clock.isOn(from)) return false
        val t = clock.ms(from)
        // 쓰는 사이에 멈추면 거기까지만 담음
        val kept =
            points.zip(line.at).takeWhile { (_, at) -> clock.isOn(at) }.map { (spot, at) ->
                InkPoint(shortened(spot.x), shortened(spot.y), Math.round(clock.ms(at) - t).toDouble())
            }
        write(ClassNote.Written(t, line.id, line.page, line.isMarker, line.line.color, width, kept))
        return true
    }

    override fun gone(
        inks: List<Int>,
        at: Double,
    ) = write(ClassNote.Gone(clock.ms(at), inks))
}

/** 가장 큰 영상의 화소보다 촘촘함 */
private fun shortened(part: Double) = Math.round(part * 1e5) / 1e5
