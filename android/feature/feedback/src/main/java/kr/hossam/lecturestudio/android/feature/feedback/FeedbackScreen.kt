package kr.hossam.lecturestudio.android.feature.feedback

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.ScreenTopBar
import kr.hossam.lecturestudio.android.core.ui.openLink

/** 「불편한 점 보내기」. 쓴 글과 진행은 [feedback]이 들고 있어 화면을 돌리거나 브라우저에 다녀와도 이어짐 */
@Composable
fun FeedbackScreen(
    feedback: Feedback,
    onBack: () -> Unit,
) {
    val state by feedback.state.collectAsStateWithLifecycle()
    // 글을 비우면 입력 칸도 새로 만듦
    val title = remember(state.cleared) { TextFieldState(feedback.draft.title) }
    val body = remember(state.cleared) { TextFieldState(feedback.draft.body) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val open = { url: String ->
        if (!context.openLink(url)) Toast.makeText(context, R.string.link_no_app, Toast.LENGTH_LONG).show()
    }
    val titled by remember(title) { derivedStateOf { title.text.isNotBlank() } }
    val idle = state.phase == Phase.IDLE
    val posting = state.phase == Phase.POSTING
    val close = { if (feedback.close()) onBack() }
    val keyboard = LocalSoftwareKeyboardController.current
    val scroll = rememberScrollState()
    val send = { again: Boolean ->
        keyboard?.hide()
        feedback.write(title.text.toString(), body.text.toString())
        feedback.send(again)
    }
    BackHandler(onBack = close)
    LaunchedEffect(feedback) { feedback.refresh() }
    LaunchedEffect(title, body) {
        snapshotFlow { title.text.toString() to body.text.toString() }.collect { feedback.write(it.first, it.second) }
    }
    // 로그인 코드와 결과는 위쪽에 보임
    LaunchedEffect(state.phase, state.notice) { scroll.animateScrollTo(0) }
    // 앱이 앞에 있을 때만 다른 앱을 열 수 있음
    LifecycleResumeEffect(state.code) {
        feedback.takeLoginPage()?.let(open)
        onPauseOrDispose {}
    }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            ScreenTopBar(R.string.fb_title, canGoBack = !posting, close)
            // safeDrawing에는 화면 자판이 들어 있어 아래 단추가 자판 위에 있음
            Column(
                Modifier
                    .weight(1f)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .widthIn(max = 720.dp)
                    .padding(horizontal = 24.dp),
            ) {
                Column(
                    Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 16.dp),
                    Arrangement.spacedBy(12.dp),
                ) {
                    Panel { Text(stringResource(R.string.fb_public)) }
                    state.code?.let { LoginPanel(it, open) }
                    Status(state, open)
                    OutlinedTextField(
                        state = title,
                        modifier = Modifier.fillMaxWidth(),
                        readOnly = !idle,
                        label = { Text(stringResource(R.string.fb_field_title)) },
                        inputTransformation = InputTransformation.maxLength(MAX_TITLE),
                        lineLimits = TextFieldLineLimits.SingleLine,
                    )
                    OutlinedTextField(
                        state = body,
                        modifier = Modifier.fillMaxWidth(),
                        readOnly = !idle,
                        label = { Text(stringResource(R.string.fb_field_body)) },
                        placeholder = { Text(stringResource(R.string.fb_field_body_hint)) },
                        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 6),
                    )
                    Note(stringResource(R.string.fb_about, feedback.about))
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    Arrangement.spacedBy(8.dp),
                    Alignment.CenterVertically,
                ) {
                    FlowRow(Modifier.weight(1f), itemVerticalAlignment = Alignment.CenterVertically) {
                        Note(stringResource(state.account.label))
                        if (state.account != SignedIn.OUT) {
                            TextButton(feedback::signOut, enabled = idle) { Text(stringResource(R.string.fb_sign_out)) }
                        }
                    }
                    OutlinedButton(onClick = { if (idle) close() else feedback.cancel() }, enabled = !posting) {
                        Text(stringResource(if (idle) R.string.action_close else R.string.action_cancel))
                    }
                    Button(onClick = { if (feedback.draft.uncertain) asking = true else send(false) }, enabled = idle && titled) {
                        Text(stringResource(R.string.fb_send))
                    }
                }
            }
        }
    }
    if (asking) {
        AgainDialog(
            onIssues = { open(ISSUES_PAGE) },
            onSend = { send(true) },
            onClear = feedback::clear,
            onClose = { asking = false },
        )
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) =
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(12.dp), MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp), content = content)
    }

/** 브라우저에 넣을 코드 */
@Composable
private fun LoginPanel(
    login: LoginCode,
    open: (String) -> Unit,
) {
    val context = LocalContext.current
    Panel {
        Text(stringResource(R.string.fb_login))
        SelectionContainer { Text(login.code, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, login.code))
                },
            ) { Text(stringResource(R.string.fb_login_copy)) }
            OutlinedButton(onClick = { open(login.page) }) { Text(stringResource(R.string.fb_login_browser)) }
        }
    }
}

/** 하는 일이나 끝난 일 */
@Composable
private fun Status(
    state: FeedbackState,
    open: (String) -> Unit,
) = Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
    when (state.phase) {
        Phase.IDLE -> state.notice?.let { NoticeText(it, open) }
        Phase.CHECKING -> Text(stringResource(R.string.fb_checking))
        Phase.LOGIN -> Text(stringResource(R.string.fb_waiting))
        Phase.POSTING -> Text(stringResource(R.string.fb_posting))
    }
}

@Composable
private fun NoticeText(
    notice: Notice,
    open: (String) -> Unit,
) = when (notice) {
    is Notice.Sent ->
        LinkedText(R.string.fb_sent, stringResource(R.string.fb_sent_issue, notice.issue.number)) { open(notice.issue.url) }
    is Notice.Failed -> {
        ReasonText(notice.reason)
        Text(stringResource(R.string.fb_kept))
    }
    is Notice.Unknown -> {
        ReasonText(notice.reason)
        LinkedText(R.string.fb_unknown, stringResource(R.string.fb_issues)) { open(ISSUES_PAGE) }
    }
    Notice.Cancelled -> Text(stringResource(R.string.fb_cancelled))
    is Notice.SignedOut -> {
        Text(stringResource(if (notice.done) R.string.fb_signed_out else R.string.fb_not_signed_out))
        LinkedText(R.string.fb_revoke, stringResource(R.string.fb_revoke_page)) { open(REVOKE_PAGE) }
    }
}

@Composable
private fun ReasonText(reason: Reason) {
    Text(stringResource(reason.text, reason.arg), color = MaterialTheme.colorScheme.error)
    if (reason.github.isNotEmpty()) Text(stringResource(R.string.fb_github_says, reason.github))
}

/** [text]의 `%1$s` 자리에 누를 수 있는 [link]를 넣음 */
@Composable
private fun LinkedText(
    text: Int,
    link: String,
    onClick: () -> Unit,
) {
    val whole = stringResource(text, link)
    val style = SpanStyle(MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
    Text(
        buildAnnotatedString {
            append(whole)
            val at = whole.indexOf(link)
            addLink(LinkAnnotation.Clickable(link, TextLinkStyles(style)) { onClick() }, at, at + link.length)
        },
    )
}

/** 이미 등록됐을 수 있는 글을 다시 보내기 전에 물음 */
@Composable
private fun AgainDialog(
    onIssues: () -> Unit,
    onSend: () -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
) {
    val choices =
        listOf(
            R.string.fb_again_issues to onIssues,
            R.string.fb_again_send to onSend,
            R.string.fb_again_clear to onClear,
            R.string.action_cancel to {},
        )
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.fb_again_title)) },
        text = { Text(stringResource(R.string.fb_again)) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                for ((label, act) in choices) {
                    TextButton(
                        onClick = {
                            onClose()
                            act()
                        },
                    ) { Text(stringResource(label)) }
                }
            }
        },
    )
}

private val SignedIn.label
    get() =
        when (this) {
            SignedIn.OUT -> R.string.fb_account_out
            SignedIn.IN -> R.string.fb_account_in
            SignedIn.MEMORY -> R.string.fb_account_memory
        }

private const val MAX_TITLE = 256
private const val ISSUES_PAGE = "$GITHUB/${GitHub.REPOSITORY}/issues"

/** 앱에 준 허용을 거두는 곳 */
private const val REVOKE_PAGE = "$GITHUB/settings/apps/authorizations"
