package kr.hossam.lecturestudio.android.feature.feedback

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.appVersion
import kr.hossam.lecturestudio.android.core.ui.userAgent
import java.io.File

internal enum class Phase {
    IDLE,

    /** 로그인했는지 보는 중 */
    CHECKING,

    /** 브라우저에서 로그인하기를 기다리는 중 */
    LOGIN,
    POSTING,
}

/** 끝난 일을 알리는 글 */
internal sealed interface Notice {
    data class Sent(
        val issue: Issue,
    ) : Notice

    /** 등록되지 않은 것이 확실함 */
    data class Failed(
        val reason: Reason,
    ) : Notice

    /** 이미 등록됐을 수 있음 */
    data class Unknown(
        val reason: Reason,
    ) : Notice

    data object Cancelled : Notice

    /** 로그아웃함. [done]이 거짓이면 기기에서 지우지 못함 */
    data class SignedOut(
        val done: Boolean,
    ) : Notice
}

internal data class FeedbackState(
    val phase: Phase = Phase.IDLE,
    /** 로그인하는 동안 브라우저에 넣을 코드 */
    val code: LoginCode? = null,
    val notice: Notice? = null,
    val account: SignedIn = SignedIn.OUT,
    /** 쓴 글을 비운 횟수. 바뀌면 화면이 입력 칸을 비움 */
    val cleared: Int = 0,
)

/**
 * 「불편한 점 보내기」(ARCHITECTURE 「불편한 점 보내기」). 앱에 하나라 화면이 다시 만들어지거나 앱이 뒤로 가도 로그인과 등록이 이어짐.
 * 사용자가 「전송」을 누를 때만 GitHub에 연결함
 */
class Feedback internal constructor(
    folder: File,
    private val gitHub: GitHub,
    store: TokenStore,
    /** 글과 함께 보내는 한 줄 */
    internal val about: String,
    private val scope: CoroutineScope,
) {
    private val account = Account(gitHub, store)
    private val file = DraftFile(File(folder, "draft.json"))

    // 아래 셋은 [change]의 잠금 안에서만 바꿈. 그 안에서는 파일과 네트워크를 쓰지 않음
    private val drafts = MutableStateFlow(file.read())
    private val mutableState = MutableStateFlow(FeedbackState(notice = unknownBefore()))
    private var sending: Sending? = null

    // 새 로그인 쪽을 아직 브라우저로 열지 않음
    private var loginPageWaits = false

    internal val state: StateFlow<FeedbackState> = mutableState.asStateFlow()
    internal val draft get() = drafts.value

    init {
        scope.launch {
            drafts.collect {
                keepDraft()
                delay(KEEP_APART_MS)
            }
        }
    }

    private fun change(next: (FeedbackState) -> FeedbackState) =
        synchronized(this) {
            mutableState.value = next(mutableState.value)
        }

    private fun unknownBefore() = if (draft.uncertain) Notice.Unknown(Reason(R.string.fb_unknown_before)) else null

    private fun keepDraft() = file.write { drafts.value }

    // ---------- 화면이 부르는 것 ----------

    /** 화면을 엶 */
    internal fun refresh() {
        scope.launch {
            val now = account.state()
            change { it.copy(account = now) }
        }
    }

    /** 쓰는 대로 받음. 보내는 동안에는 받지 않음 */
    internal fun write(
        title: String,
        body: String,
    ) = synchronized(this) {
        if (sending == null) drafts.value = drafts.value.copy(title = title, body = body)
    }

    /** 「전송」. [again]은 이미 등록됐을 수 있는 글을 다시 보내겠다고 답한 것 */
    internal fun send(again: Boolean) {
        val sending = begin(again) ?: return
        scope.launch { work(sending) }
    }

    /** 「취소」. 등록을 시작했으면 멈추지 않고 거짓 */
    internal fun cancel(): Boolean = stop(Notice.Cancelled)

    /** 화면을 닫음. 등록하는 중이면 닫지 말아야 하므로 거짓 */
    internal fun close(): Boolean = stop(unknownBefore())

    /** 등록됐으니 쓴 글을 지움 */
    internal fun clear() {
        change {
            if (sending != null) return@change it
            drafts.value = Draft()
            it.copy(notice = null, cleared = it.cleared + 1)
        }
    }

    internal fun signOut() {
        if (state.value.phase != Phase.IDLE) return
        scope.launch {
            val done = account.signOut()
            val now = account.state()
            change { it.copy(account = now, notice = Notice.SignedOut(done)) }
        }
    }

    /** 새로 받은 로그인 쪽을 처음 한 번만 돌려줌 */
    internal fun takeLoginPage(): String? =
        synchronized(this) {
            state.value.code
                ?.page
                ?.takeIf { loginPageWaits }
                .also { loginPageWaits = false }
        }

    /** 다른 문서를 보이려고 화면을 치움. 등록하는 중이면 결과를 기다리고, 로그인은 그만둠. 결과는 다음에 열 때 보임 */
    suspend fun leave() {
        while (state.value.phase != Phase.IDLE && !cancel()) state.first { it.phase != Phase.POSTING }
    }

    private fun stop(notice: Notice?): Boolean =
        synchronized(this) {
            if (sending?.cancel() == false) return false
            sending = null
            change { it.copy(phase = Phase.IDLE, code = null, notice = notice) }
            true
        }

    // ---------- 보내기 ----------

    /** 지금 보낼 것. 이미 보내는 중이거나 제목이 없으면 null */
    internal fun begin(again: Boolean): Sending? =
        synchronized(this) {
            if (sending != null || draft.title.isBlank() || (draft.uncertain && !again)) return null
            change { it.copy(phase = Phase.CHECKING, notice = null) }
            Sending().also { sending = it }
        }

    /** [sending]을 끝까지 하고 결과를 알림 */
    internal fun work(sending: Sending) {
        val notice =
            try {
                Notice.Sent(register(sending))
            } catch (e: FeedbackException) {
                e.notice()
            } catch (_: Exception) {
                // 까닭을 로그에 적지 않음. 토큰이 섞일 수 있음
                val reason = Reason(R.string.fb_unexpected)
                if (sending.posting) Notice.Unknown(reason) else Notice.Failed(reason)
            }
        val now = account.state()
        change {
            // 그 사이 취소했고 다른 것을 보내고 있을 수도 있음
            if (this.sending !== sending) return@change it.copy(account = now)
            this.sending = null
            val sent = notice is Notice.Sent
            if (sent) drafts.value = Draft()
            it.copy(phase = Phase.IDLE, code = null, notice = notice, account = now, cleared = it.cleared + if (sent) 1 else 0)
        }
        keepDraft()
    }

    private fun FeedbackException.notice(): Notice? =
        when (problem) {
            Problem.CANCELLED -> Notice.Cancelled
            Problem.UNKNOWN -> reason?.let(Notice::Unknown)
            Problem.REFUSED, Problem.UNREACHABLE, Problem.UNAUTHORIZED -> reason?.let(Notice::Failed)
        }

    private fun register(sending: Sending): Issue {
        val draft = draft
        account.token()?.let { token ->
            try {
                return post(sending, draft, token)
            } catch (e: FeedbackException) {
                if (e.problem != Problem.UNAUTHORIZED) throw e
            }
            // 다시 로그인해 한 번만 더 보냄
            account.signOut()
            change {
                sending.backToSignIn()
                it.copy(phase = Phase.CHECKING)
            }
        }
        return post(sending, draft, account.signIn(sending) { showCode(sending, it) })
    }

    private fun post(
        sending: Sending,
        draft: Draft,
        token: String,
    ): Issue {
        change {
            sending.startPosting()
            // 응답 전에 앱이 꺼져도 다음에 알 수 있게 보내기 전에 적음
            drafts.value = draft.copy(uncertain = true)
            it.copy(phase = Phase.POSTING, code = null)
        }
        keepDraft()
        try {
            return gitHub.register(token, draft.title, draft.body, about)
        } catch (e: FeedbackException) {
            if (e.problem != Problem.UNKNOWN) {
                // 등록되지 않은 것이 확실함. 앞선 전송의 「결과를 모름」은 그대로 둠
                synchronized(this) { drafts.value = draft }
                keepDraft()
            }
            throw e
        }
    }

    private fun showCode(
        sending: Sending,
        code: LoginCode,
    ) = change {
        if (this.sending !== sending) return@change it
        loginPageWaits = true
        it.copy(phase = Phase.LOGIN, code = code, account = SignedIn.OUT)
    }

    companion object {
        /** 이보다 자주 파일에 쓰지 않음 */
        private const val KEEP_APART_MS = 300L

        /** 쓴 글과 로그인 정보는 백업과 기기 이전에서 빠지는 폴더에 둠 */
        fun create(context: Context): Feedback {
            val folder = File(context.noBackupFilesDir, "feedback")
            return Feedback(
                folder,
                GitHub(context.userAgent),
                KeystoreTokens(File(folder, "sign-in")),
                aboutLine(context.appVersion, Build.VERSION.RELEASE),
                CoroutineScope(SupervisorJob() + Dispatchers.IO),
            )
        }
    }
}

/** 글과 함께 보내는 정보의 전부. PC판과 이슈를 함께 쓰므로 어느 판인지 밝힘. 기기 이름과 문서 이름은 넣지 않음 */
internal fun aboutLine(
    version: String,
    android: String,
) = "Hossam Lecture Studio Android판 $version · Android $android"
