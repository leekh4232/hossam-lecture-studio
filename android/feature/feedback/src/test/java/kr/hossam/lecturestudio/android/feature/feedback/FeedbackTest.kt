package kr.hossam.lecturestudio.android.feature.feedback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kr.hossam.lecturestudio.android.core.ui.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket

/** 규격(hossam-repo-sync의 docs/feedback-spec.md)의 표를 가짜 GitHub과 메모리 보관으로 봄. 진짜 GitHub에는 연결하지 않음 */
class FeedbackTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO)

    @After
    fun stop() = scope.cancel()

    private fun feedback(
        gitHub: GitHub,
        store: TokenStore = MemoryTokens(),
    ) = Feedback(folder.root, gitHub, store, ABOUT, scope)

    private fun written(
        gitHub: GitHub,
        store: TokenStore = MemoryTokens(),
    ) = feedback(gitHub, store).apply { write(" 제목 ", "내용\n") }

    private fun Feedback.sendNow(again: Boolean = false) = work(checkNotNull(begin(again)))

    /** 파일에 남은 글 */
    private fun kept(): Draft = DraftFile(File(folder.root, "draft.json")).read()

    /** 화면이 받는 것. 토큰과 기기 코드는 없어야 함 */
    private fun Feedback.told(): Notice? {
        val now = state.value
        assertEquals(Phase.IDLE, now.phase)
        assertNull(now.code)
        assertFalse(now.toString(), "secret" in now.toString())
        return now.notice
    }

    private fun Feedback.failure(): Reason = (told() as Notice.Failed).reason

    @Test
    fun answersWhileWaitingForSignIn() {
        fun after(body: String) = nextStep(Json.parseToJsonElement(body) as JsonObject, 5)
        assertEquals(LoginStep.Wait(5), after(PENDING))
        assertEquals(LoginStep.Wait(10), after("""{"error":"slow_down"}"""))
        assertEquals(LoginStep.Wait(30), after("""{"error":"slow_down","interval":30}"""))
        // 연결 끊김, 429, 5xx
        assertEquals(LoginStep.Wait(10), nextStep(null, 5))
        assertTrue(after(TOKENS) is LoginStep.Done)
        val stops =
            mapOf(
                "expired_token" to Reason(R.string.fb_login_expired),
                "access_denied" to Reason(R.string.fb_login_denied),
                "device_flow_disabled" to Reason(R.string.fb_login_flow_off),
                "incorrect_client_credentials" to Reason(R.string.fb_login_client),
                "something_else" to Reason(R.string.fb_login_failed_as, "something_else"),
            )
        for ((error, reason) in stops) {
            val stopped = runCatching { after("""{"error":"$error"}""") }.exceptionOrNull() as FeedbackException
            assertEquals(Problem.REFUSED, stopped.problem)
            assertEquals(reason, stopped.reason)
        }
    }

    @Test
    fun noCodeToSignInWith() {
        val elsewhere = DEVICE.replace("https://github.com/", "https://example.com/")
        val cases =
            listOf(
                Reply(200, """{"error":"device_flow_disabled"}""") to Reason(R.string.fb_login_flow_off),
                Reply(429, "") to Reason(R.string.fb_login_busy, "429"),
                Reply(503, "") to Reason(R.string.fb_login_busy, "503"),
                Reply(404, "") to Reason(R.string.fb_login_http, "404"),
                Reply(0, null) to Reason(R.string.fb_login_offline),
                Reply(200, elsewhere) to Reason(R.string.fb_login_failed),
            )
        for ((reply, reason) in cases) {
            val gitHub = FakeGitHub(listOf(reply))
            val feedback = written(gitHub.client)
            feedback.sendNow()
            assertEquals(reason, feedback.failure())
            assertEquals(1, gitHub.requests.size)
            assertEquals(Draft(" 제목 ", "내용\n"), kept())
        }
    }

    @Test
    fun endedCodeStops() {
        val gitHub = FakeGitHub(listOf(Reply(200, DEVICE.replace("900", "0"))))
        val feedback = written(gitHub.client)
        feedback.sendNow()
        assertEquals(Reason(R.string.fb_login_expired), feedback.failure())
        assertEquals(1, gitHub.requests.size)
    }

    @Test
    fun signsInAndRegisters() {
        lateinit var feedback: Feedback
        val whileWaiting = {
            val now = feedback.state.value
            assertEquals(Phase.LOGIN, now.phase)
            assertEquals(LoginCode("ABCD-1234", "https://github.com/login/device"), now.code)
            assertFalse("secret" in now.toString())
            assertEquals("https://github.com/login/device", feedback.takeLoginPage())
            assertNull(feedback.takeLoginPage())
        }
        var seen: Throwable? = null
        val pending = Reply(200, PENDING) { seen = runCatching(whileWaiting).exceptionOrNull() }
        val gitHub = FakeGitHub(listOf(Reply(200, DEVICE), pending, Reply(200, TOKENS), Reply(201, CREATED)))
        val store = MemoryTokens()
        feedback = written(gitHub.client, store)
        feedback.sendNow()
        seen?.let { throw it }

        assertEquals(Notice.Sent(Issue(7, ISSUE_PAGE)), feedback.told())
        assertEquals(SignedIn.IN, feedback.state.value.account)
        assertTrue("secretnewrefresh" in store.text.orEmpty())
        assertEquals(Draft(), feedback.draft)
        assertEquals(Draft(), kept())

        val (device, first, _, issue) = gitHub.requests
        assertTrue(device.line.startsWith("POST /login/device/code "))
        assertEquals("application/json", device.headers["accept"])
        assertNull(device.headers["authorization"])
        assertTrue(first.line.startsWith("POST /login/oauth/access_token "))
        assertTrue("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Adevice_code" in first.body)
        assertTrue(issue.line.startsWith("POST /repos/leekh4232/hossam-lecture-studio/issues "))
        assertEquals("Bearer secretnew", issue.headers["authorization"])
        val sent = Json.parseToJsonElement(issue.body) as JsonObject
        assertEquals(setOf("title", "body"), sent.keys)
        assertEquals("제목", sent.text("title"))
        assertEquals("내용\n\n---\n\nHossam Lecture Studio Android판 0.1.0 · Android 16", sent.text("body"))
    }

    @Test
    fun renewsTokens() {
        val gitHub = FakeGitHub(listOf(Reply(200, TOKENS), Reply(201, CREATED)))
        val store = MemoryTokens(signedIn(until = 1))
        val feedback = written(gitHub.client, store)
        feedback.sendNow()
        assertTrue(feedback.told() is Notice.Sent)
        val (renewal, issue) = gitHub.requests
        assertTrue("grant_type=refresh_token&refresh_token=secretoldrefresh" in renewal.body)
        assertFalse("client_secret" in renewal.body)
        assertEquals("Bearer secretnew", issue.headers["authorization"])
        assertTrue("secretnewrefresh" in store.text.orEmpty())
        assertFalse("secretold" in store.text.orEmpty())
    }

    @Test
    fun refusedRenewalSignsInAgain() {
        val refused = Reply(200, """{"error":"bad_refresh_token"}""")
        val gitHub = FakeGitHub(listOf(refused, Reply(200, DEVICE), Reply(200, TOKENS), Reply(201, CREATED)))
        val feedback = written(gitHub.client, MemoryTokens(signedIn(until = 1)))
        feedback.sendNow()
        assertTrue(feedback.told() is Notice.Sent)
        assertEquals(4, gitHub.requests.size)
    }

    @Test
    fun unreachableRenewalKeepsTokens() {
        for (reply in listOf(Reply(500, ""), Reply(0, null))) {
            val gitHub = FakeGitHub(listOf(reply))
            val store = MemoryTokens(signedIn(until = 1))
            val feedback = written(gitHub.client, store)
            feedback.sendNow()
            feedback.failure()
            assertTrue("secretoldrefresh" in store.text.orEmpty())
            assertEquals(1, gitHub.requests.size)
        }
    }

    @Test
    fun unauthorizedSignsInAgainOnce() {
        for (last in listOf(Reply(201, CREATED), Reply(401, "{}"))) {
            val gitHub = FakeGitHub(listOf(Reply(401, "{}"), Reply(200, DEVICE), Reply(200, TOKENS), last))
            val feedback = written(gitHub.client, MemoryTokens(signedIn()))
            feedback.sendNow()
            if (last.status == 201) {
                assertTrue(feedback.told() is Notice.Sent)
            } else {
                assertEquals(Reason(R.string.fb_unauthorized), feedback.failure())
            }
            assertEquals(4, gitHub.requests.size)
            assertFalse(kept().uncertain)
        }
    }

    @Test
    fun surelyNotRegistered() {
        val because = """{"message":"because"}"""
        val elsewhere = "Location: /elsewhere\r\n"
        val cases =
            listOf(
                Reply(403, because) to R.string.fb_forbidden,
                Reply(403, because, "Retry-After: 60\r\n") to R.string.fb_limited,
                Reply(403, because, "X-RateLimit-Remaining: 0\r\n") to R.string.fb_limited,
                Reply(404, because) to R.string.fb_not_found,
                Reply(410, because) to R.string.fb_gone,
                Reply(422, because) to R.string.fb_invalid,
                Reply(429, because) to R.string.fb_limited,
                // 넘겨진 주소를 따라가지 않음
                Reply(302, because, elsewhere) to R.string.fb_refused,
                Reply(307, because, elsewhere) to R.string.fb_refused,
            )
        for ((reply, text) in cases) {
            // 한 번만 물어야 함
            val gitHub = FakeGitHub(listOf(reply, Reply(201, CREATED)))
            val feedback = written(gitHub.client, MemoryTokens(signedIn()))
            feedback.sendNow()
            assertEquals(Reason(text, "${reply.status}", "because"), feedback.failure())
            assertEquals(1, gitHub.requests.size)
            assertEquals(Draft(" 제목 ", "내용\n"), kept())
        }
    }

    @Test
    fun notConnectedIsNotSent() {
        val port = ServerSocket(0).use { it.localPort }
        val feedback = written(GitHub("test", api = "http://127.0.0.1:$port"), MemoryTokens(signedIn()))
        feedback.sendNow()
        assertEquals(Reason(R.string.fb_not_sent), feedback.failure())
        assertFalse(kept().uncertain)
    }

    @Test
    fun unknownResultStaysUnknown() {
        for (answer in listOf(500 to "", 502 to "", 0 to null, 201 to "{}")) {
            var keptBefore = false
            // 답하기 전에 앱이 꺼져도 남아 있음
            val unknown = Reply(answer.first, answer.second) { keptBefore = kept().uncertain }
            val gitHub = FakeGitHub(listOf(unknown, Reply(422, "{}"), Reply(201, CREATED)))
            val store = MemoryTokens(signedIn())
            val feedback = written(gitHub.client, store)
            feedback.sendNow()
            assertTrue(keptBefore)
            assertTrue(feedback.told() is Notice.Unknown)
            assertEquals(1, gitHub.requests.size)

            // 앱을 다시 켜도 알고, 스스로 다시 보내지 않음
            val next = feedback(gitHub.client, store)
            assertTrue(next.told() is Notice.Unknown)
            assertTrue(next.draft.uncertain)
            assertNull(next.begin(again = false))
            // 뒤의 실패가 앞선 「결과를 모름」을 지우지 않음
            next.sendNow(again = true)
            assertEquals(Reason(R.string.fb_invalid, "422"), next.failure())
            assertTrue(kept().uncertain)
            assertNull(next.begin(again = false))
            next.sendNow(again = true)
            assertTrue(next.told() is Notice.Sent)
            assertEquals(Draft(), kept())
            assertEquals(3, gitHub.requests.size)
        }
    }

    @Test
    fun clearingForgetsUnknownText() {
        val gitHub = FakeGitHub(listOf(Reply(500, "")))
        val feedback = written(gitHub.client, MemoryTokens(signedIn()))
        feedback.sendNow()
        feedback.clear()
        assertNull(feedback.told())
        assertEquals(Draft(), feedback.draft)
        assertFalse(feedback.draft.uncertain)
        assertEquals(1, feedback.state.value.cleared)
    }

    @Test
    fun tokensAfterCancellingAreThrownAway() {
        lateinit var feedback: Feedback
        var cancelled = false
        val late = Reply(200, TOKENS) { cancelled = feedback.cancel() }
        val gitHub = FakeGitHub(listOf(Reply(200, DEVICE), late, Reply(201, CREATED)))
        val store = MemoryTokens()
        feedback = written(gitHub.client, store)
        feedback.sendNow()
        assertTrue(cancelled)
        assertEquals(Notice.Cancelled, feedback.told())
        assertEquals(2, gitHub.requests.size)
        assertNull(store.text)
        assertEquals(SignedIn.OUT, feedback.state.value.account)
        assertEquals(Draft(" 제목 ", "내용\n"), kept())
    }

    @Test
    fun postingCannotBeCancelledOrClosed() {
        lateinit var feedback: Feedback
        val refused = mutableListOf<Boolean>()
        val created =
            Reply(201, CREATED) {
                refused += feedback.cancel()
                refused += feedback.close()
                // 보내는 동안에는 글도 바뀌지 않음
                feedback.write("다른 글", "")
            }
        val gitHub = FakeGitHub(listOf(created))
        feedback = written(gitHub.client, MemoryTokens(signedIn()))
        feedback.sendNow()
        assertEquals(listOf(false, false), refused)
        assertTrue(feedback.told() is Notice.Sent)
        assertTrue("제목" in gitHub.requests.single().body)
        assertEquals(Draft(), feedback.draft)
    }

    /** 다른 문서를 보이려고 화면을 치울 때 */
    @Test
    fun leavingWaitsForTheResult() {
        lateinit var feedback: Feedback
        lateinit var leaving: Deferred<Unit>
        var leftEarly = true
        val created =
            Reply(201, CREATED) {
                leaving = scope.async { feedback.leave() }
                // 기다리지 않는다면 이 사이에 끝남
                Thread.sleep(200)
                leftEarly = leaving.isCompleted
            }
        feedback = written(FakeGitHub(listOf(created)).client, MemoryTokens(signedIn()))
        feedback.sendNow()
        runBlocking { withTimeout(5_000) { leaving.await() } }
        assertFalse(leftEarly)
        assertTrue(feedback.told() is Notice.Sent)
    }

    @Test
    fun cancelOrPostNeverBoth() {
        val cancelled = Sending()
        assertTrue(cancelled.cancel())
        for (act in listOf<() -> Unit>({ cancelled.startPosting() }, { cancelled.pause(60) })) {
            val stopped = runCatching { act() }.exceptionOrNull() as FeedbackException
            assertEquals(Problem.CANCELLED, stopped.problem)
        }
        val posting = Sending()
        posting.startPosting()
        assertFalse(posting.cancel())
        posting.backToSignIn()
        assertTrue(posting.cancel())
    }

    @Test
    fun withoutKeystoreSignedInForThisRunOnly() {
        val gitHub = FakeGitHub(listOf(Reply(200, DEVICE), Reply(200, TOKENS), Reply(201, CREATED), Reply(201, CREATED)))
        val store = MemoryTokens(refuses = true)
        val feedback = written(gitHub.client, store)
        feedback.sendNow()
        assertEquals(SignedIn.MEMORY, feedback.state.value.account)
        assertNull(store.text)
        // 앱이 켜져 있는 동안은 다시 로그인하지 않음
        feedback.write("또", "")
        feedback.sendNow()
        assertTrue(feedback.told() is Notice.Sent)
        assertEquals(4, gitHub.requests.size)
        // 파일에도 토큰이 없어야 함
        val files = folder.root.walk().filter { it.isFile }
        assertFalse(files.any { "secret" in it.readText() })
    }

    @Test
    fun aboutIsOneLine() {
        assertEquals(ABOUT, aboutLine("0.1.0", "16"))
        assertEquals("---\n\n$ABOUT", issueText(" \n", ABOUT))
    }

    private companion object {
        const val ABOUT = "Hossam Lecture Studio Android판 0.1.0 · Android 16"
        const val PENDING = """{"error":"authorization_pending"}"""
        const val DEVICE =
            """{"device_code":"secret-device","user_code":"ABCD-1234","verification_uri":"https://github.com/login/device",""" +
                """"expires_in":900,"interval":0}"""
        const val TOKENS =
            """{"access_token":"secretnew","expires_in":28800,"refresh_token":"secretnewrefresh","refresh_token_expires_in":15897600}"""
        const val ISSUE_PAGE = "https://github.com/leekh4232/hossam-lecture-studio/issues/7"
        const val CREATED = """{"number":7,"html_url":"$ISSUE_PAGE"}"""

        /** 이미 로그인해 [until]까지 쓸 수 있는 토큰. 0이면 끝이 없음 */
        fun signedIn(until: Long = 0) = """{"access":"secretold","accessUntil":$until,"refresh":"secretoldrefresh","refreshUntil":0}"""
    }
}
