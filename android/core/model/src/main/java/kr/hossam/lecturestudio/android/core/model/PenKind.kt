package kr.hossam.lecturestudio.android.core.model

import kotlinx.serialization.Serializable
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * 펜 종류. 차례가 고르는 목록의 차례이고, 종류를 더하려면 여기에 한 줄을 더함. 이름은 임시 보관 기록에,
 * [key]는 설정과 PDF에 남으므로 바꾸지 않음
 */
@Serializable
enum class PenKind(
    val key: String,
    val look: PenLook,
    /** 처음 고른 값. 색은 [ToolPresets.of]가 이 종류에 주는 목록 안 자리 */
    val first: PenChoice,
    /** 가는 것부터 네 개. null이면 설정에서 정한 펜 굵기 */
    val widths: List<Float>? = null,
    /** 설정의 펜 색 앞에 더 두는 이 종류만의 색 */
    val color: Int? = null,
    val opacities: List<Float> = InkPresets.PEN_OPACITIES,
) {
    /** 지금까지의 펜 */
    BALL("pen", PenLook.Line, PenChoice(color = 0, width = 2f, opacity = 1f)),
    PENCIL(
        "pencil",
        PenLook.Grain(
            paper = GrainPaper(0 to 1f, 1 to 0.8f, 4 to 0.3f),
            spread = 1.25f,
            swell = 0.3f,
            lightest = 0.3f,
            heaviest = 1.2f,
            curve = 0.75f,
            softness = 0.6f,
            seep = 0.4f,
            body = 0.5f,
            flow = 2.4f,
            lean = 45f..62f,
            leanWidth = 3.5f,
            leanFade = 0.4f,
        ),
        PenChoice(color = 0, width = 1.5f, opacity = 1f),
        widths = listOf(1f, 1.5f, 2.5f, 4f),
        // 흑연. 순검정이 아님
        color = 0x3E3F44,
    ),
    FOUNTAIN(
        "fountain",
        PenLook.Nib(slant = -45f, flat = 0.38f, thinnest = 0.45f, thickest = 1.35f),
        PenChoice(color = 0, width = 2.5f, opacity = 1f),
        widths = listOf(1.5f, 2.5f, 4f, 6f),
    ),

    /** 굵고 늘 불투명해 겹쳐 그어도 진해지지 않음 */
    SIGN(
        "sign",
        PenLook.Line,
        PenChoice(color = 0, width = 5f, opacity = 1f),
        widths = listOf(3f, 5f, 8f, 12f),
        opacities = listOf(1f),
    ),
    CRAYON(
        "crayon",
        PenLook.Grain(
            paper = GrainPaper(1 to 0.7f, 3 to 1f, 6 to 0.4f),
            spread = 1f,
            swell = 0.2f,
            lightest = 0.45f,
            heaviest = 1.15f,
            curve = 0.8f,
            softness = 0.35f,
            seep = 0.5f,
            body = 1f,
            flow = 3f,
            lean = 50f..65f,
            leanWidth = 3f,
            leanFade = 0.25f,
        ),
        PenChoice(color = 2, width = 8f, opacity = 1f),
        widths = listOf(5f, 8f, 12f, 18f),
    ),
    ;

    companion object {
        /** [key]의 종류. 모르는 이름이면 볼펜 */
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: BALL
    }
}

/** 펜이 선을 그리는 방식. 손맛을 다듬는 값은 [PenKind]의 표에 모여 있음 */
sealed interface PenLook {
    /** 굵기 [width]인 선이 점 [at]에서 차지하는 반너비(pt) */
    fun half(
        width: Float,
        at: Pt,
    ): Float = width / 2

    /** 처음 쓸 때 오래 걸리는 것을 긋기 전에 만들어 둠 */
    fun prepare() = Unit

    /** 굵기가 일정하고 끝이 둥근 선 */
    data object Line : PenLook

    /**
     * 납작한 촉. 긋는 방향과 누르는 힘에 따라 굵기가 달라짐([outline])
     */
    data class Nib(
        /** 촉의 넓은 쪽이 기운 각도. 0이 오른쪽이고 시계 방향 */
        val slant: Float,
        /** 넓은 쪽에 대한 좁은 쪽의 비 */
        val flat: Float,
        /** 가장 약하게 누를 때와 가장 세게 누를 때 굵기의 배수 */
        val thinnest: Float,
        val thickest: Float,
    ) : PenLook {
        private val cosine: Float = cos(Math.toRadians(slant.toDouble())).toFloat()
        private val sine: Float = sin(Math.toRadians(slant.toDouble())).toFloat()

        /** 촉의 넓은 쪽으로 [along], 좁은 쪽으로 [across]만큼 간 거리를 쪽 좌표로 */
        internal fun toPage(
            along: Float,
            across: Float,
        ) = Pt(along * cosine - across * sine, along * sine + across * cosine)

        /** [toPage]의 반대 */
        internal fun toNib(way: Pt) = Pt(way.x * cosine + way.y * sine, way.y * cosine - way.x * sine)

        override fun half(
            width: Float,
            at: Pt,
        ) = width / 2 * (thinnest + (thickest - thinnest) * at.pressure)
    }

    /**
     * 종이의 결에 묻는 심([GrainRaster]). 누르는 깊이가 종이가 솟은 곳부터 닿아, 약하면 결이 비치고 세면 골까지 메워짐.
     * 깊이는 0이면 닿지 않고 1이면 가장 깊은 골에 닿음
     */
    data class Grain(
        val paper: GrainPaper,
        /** 굵기에 곱함. 가장자리가 옅어 보이는 만큼 넓게 잡음 */
        val spread: Float,
        /** 누르는 힘에 따라 굵기가 변하는 정도 */
        val swell: Float,
        /** 가장 약하게 누를 때와 가장 세게 누를 때의 깊이 */
        val lightest: Float,
        val heaviest: Float,
        /** 필압 곡선의 지수. 1보다 작으면 약한 힘에도 금방 진해짐 */
        val curve: Float,
        /** 닿는 곳과 닿지 않는 곳 사이의 부드러움. 작을수록 결이 거침 */
        val softness: Float,
        /** 닿지 않은 골에도 묻는 정도. 깊이의 제곱에 곱하므로, 보통 힘의 선은 이어지고 약하거나 눕힌 선은 끊김 */
        val seep: Float,
        /** 0이면 가운데부터 가장자리까지 차츰 얕게 닿고, 1에 가까울수록 폭 대부분이 고르게 닿아 획의 모양이 남음 */
        val body: Float,
        /** 한 번 그을 때 묻는 양. 클수록 적게 겹쳐도 메워짐 */
        val flow: Float,
        /** 이 각도에서 눕힌 것으로 보기 시작해 끝 각도에서 다 눕힌 것으로 봄 */
        val lean: ClosedFloatingPointRange<Float>,
        /** 다 눕히면 이만큼(pt)과 굵기만큼 더 넓어짐 */
        val leanWidth: Float,
        /** 다 눕히면 이 비율만큼 옅어짐 */
        val leanFade: Float,
    ) : PenLook {
        override fun half(
            width: Float,
            at: Pt,
        ) = (width * spread * (1 + swell * (at.pressure - Pt.PRESSURE)) + leaning(at) * (leanWidth + width)) / 2

        override fun prepare() {
            paper.weaves
        }

        /** 누른 깊이 */
        internal fun depth(at: Pt) = (lightest + (heaviest - lightest) * at.pressure.pow(curve)) * (1 - leanFade * leaning(at))

        /** 눕힌 정도(0~1) */
        private fun leaning(at: Pt): Float {
            val t = ((at.tilt - lean.start) / (lean.endInclusive - lean.start)).coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }
    }
}
