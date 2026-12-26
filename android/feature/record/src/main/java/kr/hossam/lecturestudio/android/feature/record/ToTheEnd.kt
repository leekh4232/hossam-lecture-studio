package kr.hossam.lecturestudio.android.feature.record

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * 취소된 뒤에도 [work]를 IO에서 끝까지 하고 결과를 돌려줌. 부른 쪽의 다음 줄도 이어서 함.
 * `withContext(NonCancellable + Dispatchers.IO)`는 돌아오면서 취소를 던지므로, 연 것을 놓치고 뒤의 정리도 건너뜀
 */
internal suspend fun <T> toTheEnd(work: () -> T): T = withContext(NonCancellable) { withContext(Dispatchers.IO) { work() } }
