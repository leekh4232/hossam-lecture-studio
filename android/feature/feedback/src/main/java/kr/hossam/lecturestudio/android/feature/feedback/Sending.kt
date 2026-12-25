package kr.hossam.lecturestudio.android.feature.feedback

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** 「전송」을 한 번 누른 것. 취소와 등록 시작을 잠금 하나로 판단해 둘 중 하나만 함 */
internal class Sending {
    private enum class Stage { BEFORE, POSTING, CANCELLED }

    private val lock = ReentrantLock()
    private val cancelled = lock.newCondition()
    private var stage = Stage.BEFORE

    val posting get() = lock.withLock { stage == Stage.POSTING }

    /** 등록을 시작했으면 멈출 수 없으므로 거짓 */
    fun cancel(): Boolean =
        lock.withLock {
            if (stage == Stage.POSTING) return false
            stage = Stage.CANCELLED
            cancelled.signalAll()
            true
        }

    fun startPosting() =
        lock.withLock {
            check()
            stage = Stage.POSTING
        }

    /** 등록되지 않은 것이 확실하고 다시 로그인함. 이제 다시 취소할 수 있음 */
    fun backToSignIn() = lock.withLock { stage = Stage.BEFORE }

    /** 취소했으면 [FeedbackException]을 던짐 */
    fun check() = pause(0)

    /** [seconds]초를 기다림. 그 사이 취소하면 바로 [FeedbackException]을 던짐 */
    fun pause(seconds: Long) =
        lock.withLock {
            var left = TimeUnit.SECONDS.toNanos(seconds)
            while (stage != Stage.CANCELLED && left > 0) left = cancelled.awaitNanos(left)
            if (stage == Stage.CANCELLED) throw FeedbackException(Problem.CANCELLED)
        }
}
