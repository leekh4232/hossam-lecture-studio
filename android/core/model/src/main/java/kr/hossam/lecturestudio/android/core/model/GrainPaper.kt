package kr.hossam.lecturestudio.android.core.model

import java.util.Random

/**
 * 종이의 결. 쪽에 고정된 자리마다 0~1의 높이가 있고, 높이는 고르게 퍼져 있음. 주기가 367과 512인 무늬를 더해,
 * 눈에 띄는 반복이 없게 함(함께 되풀이되려면 약 47,000pt). [octaves]는 결 알갱이의 반지름(칸)과 세기
 */
class GrainPaper(
    private vararg val octaves: Pair<Int, Float>,
) {
    /** 두 무늬. 처음 쓸 때 만들고 시간이 걸리므로 긋기 전에 불러 둠 */
    val weaves by lazy { weave(SMALL) to weave(LARGE) }

    private fun weave(period: Int): ByteArray {
        // 어느 기기에서나 같은 결이 나오게 셈법이 정해진 난수를 씀
        val random = Random(period.toLong())
        val sum = FloatArray(period * period)
        for ((radius, strength) in octaves) {
            var noise = FloatArray(sum.size) { random.nextFloat() - 0.5f }
            // 가로와 세로로 두 번씩
            repeat(4) { noise = blurred(noise, period, radius) }
            // 넓게 흐릴수록 옅어지는 만큼 되돌림
            for (i in sum.indices) sum[i] += noise[i] * strength * (2 * radius + 1)
        }
        val ranks = sum.sortedArray()
        return ByteArray(sum.size) { (ranks.binarySearch(sum[it]) * 255L / sum.lastIndex).toByte() }
    }

    /** 가로로 흐리고 가로세로를 바꿈 */
    private fun blurred(
        from: FloatArray,
        period: Int,
        radius: Int,
    ): FloatArray {
        val to = FloatArray(from.size)
        // 한 줄의 양 끝에 반대쪽 끝을 덧대어 이음매를 없앰
        val row = FloatArray(period + 2 * radius)
        for (y in 0 until period) {
            for (i in row.indices) row[i] = from[y * period + (i - radius).mod(period)]
            for (x in 0 until period) {
                var sum = 0f
                for (k in x..x + 2 * radius) sum += row[k]
                to[x * period + y] = sum / (2 * radius + 1)
            }
        }
        return to
    }

    internal companion object {
        const val SMALL = 367
        const val LARGE = 512

        /** 고르게 퍼진 두 높이(0~255)의 합을 다시 고르게 퍼진 높이(0~1)로 바꿈 */
        val HEIGHTS =
            FloatArray(511) {
                val sum = it / 255f
                if (sum < 1) sum * sum / 2 else 1 - (2 - sum) * (2 - sum) / 2
            }
    }
}
