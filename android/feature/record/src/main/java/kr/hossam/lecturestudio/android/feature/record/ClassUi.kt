package kr.hossam.lecturestudio.android.feature.record

import android.app.NotificationManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.ui.ClassBeside
import kr.hossam.lecturestudio.android.core.ui.ClassRefused
import kr.hossam.lecturestudio.android.core.ui.ClassStage
import kr.hossam.lecturestudio.android.core.ui.ClassView
import kr.hossam.lecturestudio.android.core.ui.LocalClassStage
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.sizeText
import java.io.File
import java.io.IOException

/** 시작 창에 보일 것 */
private class ClassPlan(
    val view: ClassView,
    val beside: ClassBeside?,
)

/**
 * 화면 전체를 감싸 수업 저장에 필요한 창을 띄움. [content]가 받는 `controls`는 수업을 저장하는 동안의 시간과 일시 정지, 끝내기이고 그 밖에는 null.
 * `menuItem`은 「더 보기」에 넣는 글 항목. 화면을 녹화하는 동안([recording])에는 시작하지 않음
 */
@Composable
fun ClassHost(
    keeper: ClassKeeper,
    recording: Boolean,
    onOpen: (File) -> Unit,
    content: @Composable (
        controls: (@Composable () -> Unit)?,
        menuItem: @Composable (close: () -> Unit) -> Unit,
    ) -> Unit,
) {
    val state by keeper.state.collectAsState()
    val stage = remember { ClassStage() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var plan by remember { mutableStateOf<ClassPlan?>(null) }
    var refused by remember { mutableStateOf<Int?>(null) }
    var ending by remember { mutableStateOf(false) }
    val prepare = {
        val view = stage.view
        if (view == null) {
            refused = R.string.class_other
        } else {
            scope.launch {
                try {
                    plan = ClassPlan(view, view.beside())
                } catch (e: ClassRefused) {
                    refused = e.reason
                } catch (_: IOException) {
                    refused = R.string.class_deck_unread
                }
            }
        }
        Unit
    }
    val permissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (context.canHear()) prepare() else refused = R.string.class_silent
        }
    val onClass: () -> Unit = {
        when {
            state is ClassState.Keeping -> ending = true
            state !is ClassState.Idle || recording -> Unit
            stage.view == null || context.canHear() -> prepare()
            else -> permissions.launch(PERMISSIONS)
        }
    }
    SideEffect { stage.keeping = state.busy }
    // 화면이 꺼져도 녹음하지만, 가르치는 동안에는 켜 둠
    val awake = if (state == ClassState.Starting || (state as? ClassState.Keeping)?.paused == false) Modifier.keepScreenOn() else Modifier
    Box(Modifier.fillMaxSize().then(awake)) {
        CompositionLocalProvider(LocalClassStage provides stage) {
            content(
                if (state.busy) ({ ClassControls(state, keeper::togglePause, onClass) }) else null,
            ) { close -> ClassMenuItem(state, enabled = !recording, close, onClass) }
        }
    }
    plan?.let {
        StartDialog(keeper, it.beside, onDismiss = { plan = null }) {
            plan = null
            keeper.begin(it.view)
        }
    }
    refused?.let { RefusedDialog(it) { refused = null } }
    val keeping = state as? ClassState.Keeping
    if (keeping == null) ending = false
    if (ending) {
        AlertDialog(
            onDismissRequest = { ending = false },
            text = { Text(stringResource(R.string.class_end_ask)) },
            confirmButton = { Button({ keeper.end() }) { Text(stringResource(R.string.class_end_yes)) } },
            dismissButton = { TextButton({ ending = false }) { Text(stringResource(R.string.class_end_no)) } },
        )
    }
    keeping?.notice?.let { notice ->
        AlertDialog(
            onDismissRequest = keeper::dismissNotice,
            text = { Text(stringResource(notice)) },
            confirmButton = { Button(keeper::togglePause) { Text(stringResource(R.string.class_resume)) } },
            dismissButton = { TextButton(keeper::dismissNotice) { Text(stringResource(R.string.action_close)) } },
        )
    }
    (state as? ClassState.Told)?.let { ToldDialog(it, onOpen, keeper::dismiss) }
}

@Composable
private fun ClassControls(
    state: ClassState,
    onPause: () -> Unit,
    onFinish: () -> Unit,
) {
    if (state is ClassState.Keeping) {
        RunningControls(state.seconds, state.paused, R.string.class_pause, R.string.class_resume, R.string.class_finish, onPause, onFinish)
    } else {
        Text(stringResource(R.string.class_wait))
    }
}

/** 「수업을 강의로 저장」, 저장하는 동안에는 「수업 끝내기」 */
@Composable
private fun ClassMenuItem(
    state: ClassState,
    enabled: Boolean,
    close: () -> Unit,
    onClass: () -> Unit,
) {
    val keeping = state is ClassState.Keeping
    DropdownMenuItem(
        text = { Text(stringResource(if (keeping) R.string.class_finish else R.string.class_title)) },
        onClick = {
            close()
            onClass()
        },
        leadingIcon = { Icon(painterResource(if (keeping) R.drawable.ic_stop else R.drawable.ic_present), contentDescription = null) },
        enabled = keeping || (enabled && state is ClassState.Idle),
    )
}

/** 무엇을 담고 어디에 두는지 알리고 마이크를 고르는 창 */
@Composable
private fun StartDialog(
    keeper: ClassKeeper,
    beside: ClassBeside?,
    onDismiss: () -> Unit,
    onStart: () -> Unit,
) {
    val context = LocalContext.current
    var space by remember { mutableLongStateOf(Long.MAX_VALUE) }
    LaunchedEffect(Unit) {
        // 파일을 지우고 돌아올 수 있음
        while (true) {
            space = keeper.space()
            delay(SPACE_AGAIN_MS)
        }
    }
    val full = space < SPACE_TO_START
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_present), contentDescription = null) },
        title = { Text(stringResource(R.string.class_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.class_what))
                Text(stringResource(R.string.class_students), fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.class_where))
                if (keeper.isPrivate) Text(stringResource(R.string.class_private))
                if (beside != null) {
                    Text(stringResource(R.string.class_beside, beside.folder, beside.files, sizeText(beside.bytes)))
                }
                MicPicker(keeper)
                Note(stringResource(R.string.class_away))
                if (!context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
                    Note(stringResource(R.string.class_no_notification))
                }
                if (full) Text(stringResource(R.string.class_no_space, sizeText(space)), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { Button(onStart, enabled = !full) { Text(stringResource(R.string.class_begin)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** 마이크를 고르고 그 소리의 크기를 봄. 꽂거나 뽑으면 목록도 바뀜 */
@Composable
private fun MicPicker(keeper: ClassKeeper) {
    val manager = LocalContext.current.getSystemService(AudioManager::class.java)
    var mics by remember { mutableStateOf(manager.microphones()) }
    var picked by remember { mutableStateOf(keeper.mic) }
    DisposableEffect(manager) {
        val changed =
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) = look()

                override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) = look()

                private fun look() {
                    mics = manager.microphones()
                    picked = mics.find { it.id == keeper.mic?.id }
                    keeper.mic = picked
                }
            }
        manager.registerAudioDeviceCallback(changed, null)
        onDispose { manager.unregisterAudioDeviceCallback(changed) }
    }
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }) { Text(stringResource(R.string.class_mic, picked.label())) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            for (mic in listOf(null) + mics) {
                DropdownMenuItem(
                    text = { Text(mic.label()) },
                    onClick = {
                        open = false
                        keeper.mic = mic
                        picked = mic
                    },
                )
            }
        }
    }
    key(picked?.id) { MicLevel(picked) }
}

@Composable
private fun AudioDeviceInfo?.label(): String =
    when (this?.type) {
        null -> stringResource(R.string.class_mic_default)
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> stringResource(R.string.class_mic_builtin)
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> stringResource(R.string.class_mic_wired)
        else -> productName.toString()
    }

/** 고를 수 있는 마이크. 블루투스는 통화 방식으로 바꿔야 들려 소리가 나쁘므로 뺌 */
private fun AudioManager.microphones() =
    getDevices(AudioManager.GET_DEVICES_INPUTS).filter { it.type in MICROPHONES }.distinctBy { it.type to it.productName.toString() }

@Composable
private fun RefusedDialog(
    reason: Int,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.class_title)) },
        text = { Text(stringResource(reason)) },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.action_close)) } },
        dismissButton = {
            if (reason == R.string.class_silent) {
                TextButton(onClick = { context.openAppSettings() }) { Text(stringResource(R.string.record_permission)) }
            }
        },
    )
}

@Composable
private fun ToldDialog(
    told: ClassState.Told,
    onOpen: (File) -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(stringResource(told.title))
                told.detail?.let { Text(stringResource(it)) }
                told.lesson?.let { Note(it.path) }
            }
        },
        confirmButton = {
            told.lesson?.let {
                Button(
                    onClick = {
                        onClose()
                        onOpen(it)
                    },
                ) { Text(stringResource(R.string.class_open)) }
            }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.action_close)) } },
    )
}

private val MICROPHONES =
    setOf(
        AudioDeviceInfo.TYPE_BUILTIN_MIC,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
    )
private const val SPACE_AGAIN_MS = 2_000L
