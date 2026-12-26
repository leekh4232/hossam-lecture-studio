package kr.hossam.lecturestudio.android.feature.update

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.sizeText

/** 새 판 알림과 받기의 창. 앱 화면 위에 하나만 둠 */
@Composable
fun UpdateDialogs(updater: Updater) {
    val state by updater.state.collectAsState()
    when (val now = state) {
        UpdateState.Idle -> Unit
        UpdateState.Checking -> UpdateDialog(R.string.update_checking, updater::dismiss, R.string.action_cancel)
        UpdateState.Latest -> UpdateDialog(R.string.update_latest, updater::dismiss)
        is UpdateState.Found -> FoundDialog(now.release, updater)
        is UpdateState.Blocked ->
            UpdateDialog(R.string.update_blocked, updater::dismiss) {
                Text(
                    stringResource(
                        when (now.by) {
                            UpdateBlock.UNSAVED -> R.string.update_blocked_unsaved
                            UpdateBlock.RECORDING -> R.string.update_blocked_recording
                        },
                    ),
                )
            }
        is UpdateState.NeedsPermission -> PermissionDialog(now.release, updater)
        is UpdateState.Downloading ->
            UpdateDialog(R.string.update_downloading, updater::dismiss, R.string.action_cancel) {
                LinearProgressIndicator(progress = { now.bytes.toFloat() / now.size }, Modifier.fillMaxWidth())
                Note("${sizeText(now.bytes)} / ${sizeText(now.size)}")
            }
        is UpdateState.Installing ->
            UpdateDialog(
                R.string.update_installing,
                updater::dismiss,
                R.string.action_cancel,
                confirm = {
                    if (now.confirmation != null) {
                        TextButton(updater::openInstaller) { Text(stringResource(R.string.update_installing_open)) }
                    }
                },
            ) {
                Text(stringResource(R.string.update_installing_body))
            }
        is UpdateState.Failed ->
            UpdateDialog(now.step.failed, updater::dismiss) { Text(stringResource(now.problem.text)) }
    }
}

@Composable
private fun FoundDialog(
    release: Release,
    updater: Updater,
) = UpdateDialog(
    R.string.update_found,
    updater::dismiss,
    R.string.update_later,
    confirm = { TextButton({ updater.install(release) }) { Text(stringResource(R.string.update_install)) } },
) {
    Text(stringResource(R.string.set_version, release.version.toString()))
    if (release.notes.isNotEmpty()) Text(release.notes)
    Note(stringResource(R.string.update_size, sizeText(release.size)))
}

@Composable
private fun PermissionDialog(
    release: Release,
    updater: Updater,
) {
    val context = LocalContext.current
    // 허락하지 않고 돌아오면 이 창이 그대로 있음
    val screen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { updater.install(release) }
    UpdateDialog(
        R.string.update_permission,
        updater::dismiss,
        R.string.update_later,
        confirm = {
            val open = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null))
            TextButton({ screen.launch(open) }) { Text(stringResource(R.string.update_permission_open)) }
        },
    ) { Text(stringResource(R.string.update_permission_body)) }
}

@Composable
private fun UpdateDialog(
    @StringRes title: Int,
    onClose: () -> Unit,
    @StringRes close: Int = R.string.action_close,
    confirm: @Composable () -> Unit = {},
    content: @Composable () -> Unit = {},
) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(stringResource(title)) },
    text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { content() } },
    confirmButton = confirm,
    dismissButton = { TextButton(onClose) { Text(stringResource(close)) } },
    // 바깥을 잘못 눌러 받던 것을 잃지 않게 함
    properties = DialogProperties(dismissOnClickOutside = false),
)

private val UpdateStep.failed: Int
    @StringRes get() =
        when (this) {
            UpdateStep.CHECK -> R.string.update_check_failed
            UpdateStep.DOWNLOAD -> R.string.update_download_failed
            UpdateStep.INSTALL -> R.string.update_install_failed
        }

private val UpdateProblem.text: Int
    @StringRes get() =
        when (this) {
            UpdateProblem.CONNECT -> R.string.update_failed_connect
            UpdateProblem.SERVER -> R.string.update_failed_server
            UpdateProblem.RELEASE -> R.string.update_failed_release
            UpdateProblem.DOWNLOAD -> R.string.update_failed_download
            UpdateProblem.DAMAGED -> R.string.update_failed_damaged
            UpdateProblem.NOT_OURS -> R.string.update_failed_not_ours
            UpdateProblem.INSTALL -> R.string.update_failed_install
        }
