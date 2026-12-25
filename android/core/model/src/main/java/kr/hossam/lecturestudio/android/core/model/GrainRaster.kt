package kr.hossam.lecturestudio.android.core.model

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * 결이 있는 펜([PenLook.Grain])으로 그은 선 하나를 칸으로 그림. 화면과 PDF가 같은 점을 차례로 넣어 같은 그림을 얻음.
 * 묻은 양 D는 더하기만 하고 진하기는 1 - exp(-D)라서, 나눠 그린 그림을 겹쳐도 한 번에 그린 것과 같음
 */
class GrainRaster(
    private val style: InkStyle,
    private val look: PenLook.Grain,
) {
    private val made = LinkedHashMap<Pair<Int, Int>, GrainTile>()

    /** 선이 지나간 조각. 이웃과 조금씩 겹치며, 겹쳐 그리면 이음매가 없음 */
    val tiles: Collection<GrainTile> get() = made.values

    // 옅은 펜은 묻는 양이 적은 펜임. 투명도를 그림에 곱하면 조각이 겹친 곳이 진해짐
    private val ink = ln(1 - FULL * style.opacity) / ln(1 - FULL)

    // 첫 조각의 자리(칸). 첫 점이 가운데에 와서 글씨 한 획은 거의 조각 하나에 들어감
    private var left = 0
    private var top = 0
    private var last: Pt? = null

    // 다음에 찍을 자리까지 남은 거리(칸)
    private var ahead = 0f
    private var changed: FloatRect? = null

    fun add(p: Pt) {
        val from = last
        last = p
        if (from == null) {
            left = floor(p.x * PER_PT).toInt() - GrainTile.STEP / 2
            top = floor(p.y * PER_PT).toInt() - GrainTile.STEP / 2
            stampEnd(p)
            return
        }
        val length = InkMath.distance(from, p) * PER_PT
        while (ahead < length) {
            val at = InkMath.between(from, p, ahead / length)
            stamp(at)
            ahead += spacing(at)
        }
        ahead -= length
    }

    /** 더 넣을 점이 없음 */
    fun finish() {
        last?.let(::stampEnd)
    }

    /** 선의 끝은 심이 반만 지나가 옅으므로 나머지 반을 채움. 움직이지 않은 선은 두 끝이 겹쳐 점이 됨 */
    private fun stampEnd(p: Pt) = stamp(p, times = radius(p) / spacing(p))

    /** 넣은 점을 조각의 [GrainTile.alpha]에 옮기고, 앞서 부른 뒤로 바뀐 자리(pt)를 돌려줌. 바뀐 것이 없으면 null */
    fun settle(): FloatRect? {
        tiles.forEach(GrainTile::settle)
        return changed.also { changed = null }
    }

    private fun radius(p: Pt) = look.half(style.width, p) * PER_PT

    private fun spacing(p: Pt) = maxOf(CLOSEST, radius(p) / 4)

    private fun stamp(
        p: Pt,
        times: Float = 1f,
    ) {
        val radius = radius(p)
        val dab =
            Dab(
                x = p.x * PER_PT,
                y = p.y * PER_PT,
                radius,
                depth = look.depth(p),
                // 심이 한 자리를 지나는 동안 겹쳐 찍는 수로 나눔
                amount = look.flow * ink * times * spacing(p) / (2 * radius),
            )
        val columns = steps(dab.x - radius - left, dab.x + radius - left)
        for (row in steps(dab.y - radius - top, dab.y + radius - top)) {
            for (column in columns) {
                made
                    .getOrPut(column to row) {
                        GrainTile(left + column * GrainTile.STEP - GrainTile.LAP, top + row * GrainTile.STEP - GrainTile.LAP)
                    }.press(dab, look)
            }
        }
        // 화면이 칸 사이를 섞어 그리므로 한 칸 넓게 잡음
        val box = InkMath.bounds(listOf(p)).grow((radius + 1) / PER_PT)
        changed = changed?.union(box) ?: box
    }

    private fun steps(
        from: Float,
        to: Float,
    ) = floor((from - GrainTile.LAP) / GrainTile.STEP).toInt()..floor((to + GrainTile.LAP) / GrainTile.STEP).toInt()

    companion object {
        /** 1pt의 칸 수(288dpi) */
        const val PER_PT = 4

        /** 가장 촘촘히 찍는 간격(칸) */
        private const val CLOSEST = 0.75f

        /** 다 메워진 곳의 진하기. 이 값에서 투명도를 맞춤 */
        private const val FULL = 0.95f
    }
}

/** 심을 한 번 누른 자국. 자리는 칸 */
internal class Dab(
    val x: Float,
    val y: Float,
    val radius: Float,
    val depth: Float,
    val amount: Float,
)

/** 선을 그린 그림의 한 조각. [left]와 [top]은 쪽 왼쪽 위에서 센 칸 */
class GrainTile internal constructor(
    val left: Int,
    val top: Int,
) {
    private val amounts = FloatArray(SIDE * SIDE)

    /** 칸마다의 진하기(0~255) */
    val alpha = ByteArray(SIDE * SIDE)

    /** 마지막 [GrainRaster.settle]에서 바뀌었는지 */
    var changed = false
        private set

    // 아직 alpha에 옮기지 않은 자리
    private var rows = IntRange.EMPTY
    private var columns = IntRange.EMPTY

    internal fun press(
        dab: Dab,
        look: PenLook.Grain,
    ) {
        val ys = span(dab.y - top, dab.radius)
        val xs = span(dab.x - left, dab.radius)
        if (xs.isEmpty() || ys.isEmpty()) return
        rows = rows.union(ys)
        columns = columns.union(xs)
        val (small, large) = look.paper.weaves
        val reach = dab.radius * dab.radius
        for (y in ys) {
            val dy = top + y + 0.5f - dab.y
            val smallRow = (top + y).mod(GrainPaper.SMALL) * GrainPaper.SMALL
            val largeRow = (top + y).mod(GrainPaper.LARGE) * GrainPaper.LARGE
            var smallAt = (left + xs.first).mod(GrainPaper.SMALL) - 1
            var largeAt = (left + xs.first).mod(GrainPaper.LARGE) - 1
            for (x in xs) {
                if (++smallAt == GrainPaper.SMALL) smallAt = 0
                if (++largeAt == GrainPaper.LARGE) largeAt = 0
                val dx = left + x + 0.5f - dab.x
                val out = (dx * dx + dy * dy) / reach
                // 가장자리로 갈수록 얕게 닿아 솟은 곳에만 묻음
                val contact = dab.depth * (1 - out * (1 - look.body + look.body * out * out))
                if (contact <= 0) continue
                val sum = (small[smallRow + smallAt].toInt() and 0xFF) + (large[largeRow + largeAt].toInt() and 0xFF)
                val height = GrainPaper.HEIGHTS[sum]
                val bite = ((contact + height - 1) / look.softness).coerceIn(0f, 1f)
                amounts[y * SIDE + x] += dab.amount * (bite + contact * contact * look.seep)
            }
        }
    }

    internal fun settle() {
        changed = !rows.isEmpty()
        for (y in rows) {
            for (x in columns) {
                val amount = amounts[y * SIDE + x]
                if (amount == 0f) continue
                val level = ((1 - exp(-amount * SHARE[x] * SHARE[y])) * LEVELS).roundToInt()
                alpha[y * SIDE + x] = (level * 255 / LEVELS).toByte()
            }
        }
        rows = IntRange.EMPTY
        columns = IntRange.EMPTY
    }

    /** 그린 것이 있는 자리만 잘라 낸 그림. 자리가 있으면 둘레에 빈 칸 하나를 남김. 그린 것이 없으면 null */
    fun crop(): GrainMask? {
        val ys = (0 until SIDE).filter { y -> (0 until SIDE).any { x -> alpha[y * SIDE + x] != EMPTY } }
        if (ys.isEmpty()) return null
        val xs = (0 until SIDE).filter { x -> ys.any { y -> alpha[y * SIDE + x] != EMPTY } }
        val x0 = (xs.first() - 1).coerceAtLeast(0)
        val y0 = (ys.first() - 1).coerceAtLeast(0)
        val width = (xs.last() + 2).coerceAtMost(SIDE) - x0
        val height = (ys.last() + 2).coerceAtMost(SIDE) - y0
        val cut = ByteArray(width * height) { alpha[(y0 + it / width) * SIDE + x0 + it % width] }
        return GrainMask(left + x0, top + y0, width, height, cut)
    }

    private fun span(
        center: Float,
        radius: Float,
    ) = floor(center - radius).toInt().coerceAtLeast(0)..ceil(center + radius).toInt().coerceAtMost(SIDE - 1)

    companion object {
        /** 이웃한 조각 사이의 거리(칸) */
        internal const val STEP = 256

        /** 이웃 쪽으로 더 나간 칸 수 */
        internal const val LAP = 4

        /** 조각 한 변의 칸 수 */
        const val SIDE = STEP + 2 * LAP

        // 파일이 작아지게 진하기를 이만큼의 단계로 끊음
        private const val LEVELS = 31
        private const val EMPTY: Byte = 0

        // 겹친 자리의 양을 이웃과 나누는 몫. 두 조각의 몫을 더하면 1
        private val SHARE =
            FloatArray(SIDE) { (minOf(it + 0.5f, SIDE - it - 0.5f) / (2 * LAP)).coerceAtMost(1f) }
    }
}

/** 잘라 낸 그림. 자리와 크기는 칸, [alpha]는 왼쪽 위부터 한 줄씩 */
class GrainMask(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val alpha: ByteArray,
)

private fun IntRange.union(other: IntRange) = if (isEmpty()) other else minOf(first, other.first)..maxOf(last, other.last)
