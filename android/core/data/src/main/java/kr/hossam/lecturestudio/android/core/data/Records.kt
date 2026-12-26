package kr.hossam.lecturestudio.android.core.data

import android.database.SQLException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen

/** 앱 안 기록(DB)을 읽거나 씀. 저장 공간이 꽉 찼거나 DB가 깨졌으면 앱을 끄지 않고 [otherwise]를 돌려줌 */
internal suspend fun <T> recorded(
    otherwise: T,
    block: suspend () -> T,
): T =
    try {
        block()
    } catch (_: SQLException) {
        otherwise
    }

/** 읽지 못하면 앞서 준 값을 둔 채 잠시 뒤에 다시 읽음 */
internal fun <T> Flow<T>.keepReading(): Flow<T> =
    retryWhen { cause, _ ->
        if (cause is SQLException) delay(READ_AGAIN_MS)
        cause is SQLException
    }

private const val READ_AGAIN_MS = 2000L
