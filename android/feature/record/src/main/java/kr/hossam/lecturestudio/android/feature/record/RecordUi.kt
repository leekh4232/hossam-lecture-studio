package kr.hossam.lecturestudio.android.feature.record

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.data.settings.ShortcutAction
import kr.hossam.lecturestudio.android.core.media.VIDEO_TYPE
import kr.hossam.lecturestudio.android.core.media.space
import kr.hossam.lecturestudio.android.core.media.videoDisk
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.CoversDocument
import kr.hossam.lecturestudio.android.core.ui.KeyButton
import kr.hossam.lecturestudio.android.core.ui.LocalBarUpright
import kr.hossam.lecturestudio.android.core.ui.LocalLook
import kr.hossam.lecturestudio.android.core.ui.LocalRecordStage
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.RecordStage
import kr.hossam.lecturestudio.android.core.ui.SwitchRow
import kr.hossam.lecturestudio.android.core.ui.hasModifier
import kr.hossam.lecturestudio.android.core.ui.isFingerOnEdge
import kr.hossam.lecturestudio.android.core.ui.sizeText
import kotlin.coroutines.resume

/**
 * 앱 화면 전체를 감싸 녹화에 필요한 창과 카운트다운을 그 위에 띄움.
 * [content]가 받는 것은 둘임. `controls`는 녹화 단추이고, 녹화 중에는 지난 시간과 일시 정지, 끝. [LocalBarUpright]면 세로로 늘어놓음.
 * 보이는 문서가 없으면 녹화할 것이 없어 단추도 없음. `menuItem`은 「더 보기」에 넣는 글 항목이고 메뉴를 닫는 함수를 받음
 * 수업을 강의로 저장하는 동안([blocked])에는 시작하지 않음
 */
@Composable
fun RecordHost(
    recorder: ScreenRecorder,
    settings: AppSettings,
    blocked: Boolean,
    content: @Composable (
        controls: @Composable () -> Unit,
        menuItem: @Composable (close: () -> Unit) -> Unit,
    ) -> Unit,
) {
    val state by recorder.state.collectAsState()
    val options by settings.all.collectAsState(null)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var starting by rememberSaveable { mutableStateOf(false) }
    // 허락 창에 다녀오는 동안 문서가 바뀌어도 누른 때의 것을 씀
    var document by rememberSaveable { mutableStateOf("") }
    val update = { change: (Settings) -> Settings ->
        scope.launch { settings.update(change) }
        Unit
    }
    // 거절해도 시작 창으로 감. 소리와 알림 없이 녹화할 수 있음
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { starting = true }
    val screen =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                scope.launch { recorder.begin(result.resultCode, data, context.soundChoice(settings.all.first()), document) }
            }
        }
    val onRecord: () -> Unit = {
        when (state) {
            RecordState.Idle ->
                when {
                    blocked || !recorder.stage.hasDocument -> Unit
                    options?.recordAsked == false -> {
                        update { it.copy(recordAsked = true) }
                        permissions.launch(PERMISSIONS)
                    }
                    else -> starting = true
                }
            is RecordState.Recording -> recorder.finish()
            else -> Unit
        }
    }
    val onKey = { event: KeyEvent ->
        val action = options?.shortcuts?.actionOf(event.nativeKeyEvent.keyCode)
        val act: (() -> Unit)? =
            when (action) {
                ShortcutAction.RECORD -> onRecord
                ShortcutAction.RECORD_PAUSE -> recorder::togglePause
                else -> null
            }
        if (act == null || event.type != KeyEventType.KeyDown || event.hasModifier) {
            false
        } else {
            if (event.nativeKeyEvent.repeatCount == 0) act()
            true
        }
    }
    val stage = recorder.stage
    val recording = if (state.busy) Modifier.keepScreenOn().coversWhileOnEdge(stage) else Modifier
    WatchAway(stage)
    Box(Modifier.fillMaxSize().onKeyEvent(onKey).then(recording)) {
        CompositionLocalProvider(LocalRecordStage provides stage) {
            content(
                { if (state is RecordState.Recording || stage.hasDocument) RecordControls(state, onRecord, recorder::togglePause) },
                { close -> RecordMenuItem(state, enabled = !blocked, close, onRecord) },
            )
            if (state is RecordState.Recording && isDocumentHidden(stage)) CoversDocument()
        }
        (state as? RecordState.Counting)?.let { CountDown(it.left, onCancel = { recorder.finish() }) }
    }
    if (state is RecordState.Clearing) AfterNextFrame(recorder::onCleared)
    val shown = options
    if (starting && shown != null) {
        StartDialog(shown, update, onDismiss = { starting = false }) {
            starting = false
            document = recorder.documentNow()
            screen.launch(context.screenRequest())
        }
    }
    if ((state as? RecordState.Recording)?.muted == true) {
        LostDialog(R.string.record_muted, R.string.record_resume, recorder::togglePause, recorder::dismissMuted)
    }
    (state as? RecordState.Done)?.let { DoneDialog(it, recorder::dismiss) }
}

@Composable
private fun RecordControls(
    state: RecordState,
    onRecord: () -> Unit,
    onPause: () -> Unit,
) {
    if (state !is RecordState.Recording) {
        ActionButton(R.drawable.ic_record, R.string.record_title, enabled = state is RecordState.Idle, onClick = onRecord)
    } else {
        RunningControls(
            state.seconds,
            state.paused,
            R.string.record_pause,
            R.string.record_resume,
            R.string.record_finish,
            onPause,
            onRecord,
        )
    }
}

/** 지난 시간과 일시 정지, 끝. 화면 녹화와 수업 저장이 함께 씀 */
@Composable
internal fun RunningControls(
    seconds: Long,
    paused: Boolean,
    @StringRes pause: Int,
    @StringRes resume: Int,
    @StringRes finish: Int,
    onPause: () -> Unit,
    onFinish: () -> Unit,
) {
    val upright = LocalBarUpright.current
    val controls = @Composable {
        val colors = MaterialTheme.colorScheme
        val color = if (paused) colors.onSurfaceVariant else colors.error
        // 필통은 시간을 색을 채운 알약에 적음
        val pill = LocalLook.current == Look.CASE
        val box =
            when {
                pill -> Modifier.background(color, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp)
                // 무대에서는 막대의 맨 앞에 놓임
                LocalLook.current == Look.STAGE && !upright -> Modifier.padding(start = 12.dp)
                else -> Modifier
            }
        Text(timeText(seconds), box, if (pill) colors.surface else color, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        if (paused) {
            ActionButton(R.drawable.ic_record, resume, onClick = onPause)
        } else {
            ActionButton(R.drawable.ic_pause, pause, onClick = onPause)
        }
        KeyButton(stringResource(finish), onClick = onFinish) {
            Icon(painterResource(R.drawable.ic_stop), contentDescription = null, tint = color)
        }
    }
    if (upright) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { controls() }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) { controls() }
    }
}

/** 마이크가 끊겨 저절로 멈춘 것을 알리고 이어 갈지 물음. 화면 녹화와 수업 저장이 함께 씀 */
@Composable
internal fun LostDialog(
    @StringRes text: Int,
    @StringRes resume: Int,
    onResume: () -> Unit,
    onClose: () -> Unit,
) = AlertDialog(
    onDismissRequest = onClose,
    text = { Text(stringResource(text)) },
    confirmButton = { Button(onResume) { Text(stringResource(resume)) } },
    dismissButton = { TextButton(onClose) { Text(stringResource(R.string.action_close)) } },
)

/** 「화면 녹화」, 녹화 중에는 「녹화 끝」 */
@Composable
private fun RecordMenuItem(
    state: RecordState,
    enabled: Boolean,
    close: () -> Unit,
    onRecord: () -> Unit,
) {
    val recording = state is RecordState.Recording
    DropdownMenuItem(
        text = { Text(stringResource(if (recording) R.string.record_finish else R.string.record_title)) },
        onClick = {
            close()
            onRecord()
        },
        leadingIcon = { Icon(painterResource(if (recording) R.drawable.ic_stop else R.drawable.ic_record), contentDescription = null) },
        enabled = recording || (enabled && state is RecordState.Idle),
    )
}

/** 앱이 뒤로 가거나 화면이 꺼지면 녹화를 멈추게 알림. 화면을 돌릴 때도 잠깐 멈추지만 앱을 떠난 것이 아님 */
@Composable
private fun WatchAway(stage: RecordStage) {
    val activity = LocalActivity.current
    LifecycleResumeEffect(stage) {
        stage.away = false
        onPauseOrDispose { if (activity?.isChangingConfigurations != true) stage.away = true }
    }
}

/** 시스템이 문서 위에 무엇을 띄웠는지: 알림 창(창의 초점을 가져감), 상태·탐색 막대, 화면 자판 */
@Composable
private fun isDocumentHidden(stage: RecordStage): Boolean {
    val window = LocalWindowInfo.current
    val view = LocalView.current
    val insets = WindowInsets.systemBars.union(WindowInsets.ime)
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val area = stage.area ?: return true
    val (left, top) = IntArray(2).also(view::getLocationOnScreen)
    return !window.isWindowFocused ||
        area.left < left + insets.getLeft(density, direction) ||
        area.top < top + insets.getTop(density) ||
        area.right > left + window.containerSize.width - insets.getRight(density, direction) ||
        area.bottom > top + window.containerSize.height - insets.getBottom(density)
}

/** 화면 끝에 손가락을 댄 동안은 문서가 덮인 것으로 침. 홈으로 가는 손짓은 화면을 움직인 뒤에야 앱에 알려짐. 입력은 그대로 아래로 보냄 */
private fun Modifier.coversWhileOnEdge(stage: RecordStage) =
    pointerInput(stage) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!this@pointerInput.isFingerOnEdge(down)) return@awaitEachGesture
            stage.cover()
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
            } finally {
                stage.uncover()
            }
        }
    }

/** 화면을 덮는 3, 2, 1 */
@Composable
private fun CountDown(
    left: Int,
    onCancel: () -> Unit,
) {
    BackHandler(onBack = onCancel)
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(interactionSource = null, indication = null) {},
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        Text("$left", color = Color.White, fontSize = 160.sp, fontWeight = FontWeight.Bold)
        Button(onCancel) { Text(stringResource(R.string.action_cancel)) }
    }
}

/** 이 자리가 생긴 화면이 실제로 나온 뒤에 [act]를 부름 */
@Composable
private fun AfterNextFrame(act: () -> Unit) {
    val view = LocalView.current
    LaunchedEffect(view) {
        suspendCancellableCoroutine { next ->
            view.viewTreeObserver.registerFrameCommitCallback { if (next.isActive) next.resume(Unit) }
            view.invalidate()
        }
        // 넘긴 그림이 화면에 합쳐질 때까지
        delay(COMPOSED_MS)
        act()
    }
}

/** 무엇이 녹화되는지 알리고 소리를 고르는 창 */
@Composable
private fun StartDialog(
    options: Settings,
    update: ((Settings) -> Settings) -> Unit,
    onDismiss: () -> Unit,
    onStart: () -> Unit,
) {
    val context = LocalContext.current
    var canHear by remember { mutableStateOf(context.canHear()) }
    var space by remember { mutableLongStateOf(videoDisk(context).space()) }
    // 앱 설정에서 권한을 주거나 파일을 지우고 돌아올 수 있음
    LifecycleResumeEffect(Unit) {
        canHear = context.canHear()
        space = videoDisk(context).space()
        onPauseOrDispose {}
    }
    val full = space < SPACE_TO_START
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_record), contentDescription = null) },
        title = { Text(stringResource(R.string.record_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.record_what))
                if (canHear) {
                    SwitchRow(R.string.record_mic, options.recordMic) { on -> update { it.copy(recordMic = on) } }
                    if (options.recordMic) MicLevel()
                    SwitchRow(R.string.record_device, options.recordDevice, R.string.record_device_note) { on ->
                        update { it.copy(recordDevice = on) }
                    }
                } else {
                    Note(stringResource(R.string.record_silent))
                    TextButton(onClick = { context.openAppSettings() }) { Text(stringResource(R.string.record_permission)) }
                }
                if (full) Text(stringResource(R.string.record_no_space, sizeText(space)), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { Button(onStart, enabled = !full) { Text(stringResource(R.string.record_begin)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** 지금 마이크 소리의 크기. 화면이 앞에 있을 때만 듣고 어디에도 남기지 않음 */
@Composable
internal fun MicLevel(device: AudioDeviceInfo? = null) {
    var level by remember { mutableFloatStateOf(QUIET) }
    var opened by remember { mutableStateOf(true) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { opened = hearMic(device) { level = it } }
    }
    if (!opened) {
        Note(stringResource(R.string.record_mic_busy))
        return
    }
    val colors = MaterialTheme.colorScheme
    val good = colors.primaryContainer
    val back = colors.surfaceContainerHighest
    Box(
        Modifier.fillMaxWidth().height(16.dp).drawBehind {
            fun at(db: Float) = size.width * (1 - db / QUIET)
            drawRect(back)
            drawRect(good, Offset(at(GOOD.start), 0f), Size(at(GOOD.endInclusive) - at(GOOD.start), size.height))
            // 여기서 읽어 소리가 바뀔 때마다 다시 그리기만 함
            val bar = if (level > GOOD.endInclusive) colors.error else colors.primary
            drawRect(bar, Offset(0f, size.height / 4), Size(at(level), size.height / 2))
        },
    )
    Note(stringResource(R.string.record_mic_note))
}

/** 그만둘 때까지 마이크 소리의 크기를 [onLevel]로 알림. 마이크를 열지 못하면 거짓 */
private suspend fun hearMic(
    device: AudioDeviceInfo?,
    onLevel: (Float) -> Unit,
): Boolean =
    withContext(Dispatchers.IO) {
        val mic = openMic(device) ?: return@withContext false
        try {
            val buffer = ShortArray(SAMPLE_RATE / 10)
            while (isActive) {
                val count = mic.read(buffer, 0, buffer.size)
                if (count < 0) return@withContext false
                onLevel(levelOf(buffer, count))
            }
            true
        } finally {
            mic.release()
        }
    }

@Composable
private fun DoneDialog(
    done: RecordState.Done,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val video = done.video
    val why =
        when (done.end) {
            RecordEnd.USER -> null
            RecordEnd.REVOKED -> R.string.record_end_revoked
            RecordEnd.NO_SPACE -> R.string.record_end_space
            RecordEnd.FILE_LIMIT -> R.string.record_end_limit
            RecordEnd.ERROR, RecordEnd.NO_CROP -> R.string.record_end_error
        }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(if (video != null) R.string.record_saved else R.string.record_failed)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (video != null) {
                    Text(done.name)
                    Note(stringResource(R.string.record_where))
                    if (why != null) Text(stringResource(why))
                    if (done.soundMissing) Text(stringResource(R.string.record_sound_missing))
                } else {
                    Text(stringResource(if (done.end == RecordEnd.NO_CROP) R.string.record_failed_crop else R.string.record_failed_body))
                }
            }
        },
        confirmButton = {
            if (video != null) {
                TextButton(onClick = { context.show(videoIntent(Intent.ACTION_VIEW).setDataAndType(video, VIDEO_TYPE)) }) {
                    Text(stringResource(R.string.record_open))
                }
                TextButton(
                    onClick = {
                        val send = videoIntent(Intent.ACTION_SEND).setType(VIDEO_TYPE).putExtra(Intent.EXTRA_STREAM, video)
                        context.show(Intent.createChooser(send, null))
                    },
                ) { Text(stringResource(R.string.action_share)) }
            }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.action_close)) } },
    )
}

private fun videoIntent(action: String) = Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

private fun Context.show(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // 영상을 열 앱이 없음. 파일은 저장돼 있으므로 창을 그대로 둠
    }
}

internal fun Context.openAppSettings() = show(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

internal fun Context.canHear() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** 기기 소리도 마이크 권한이 있어야 받음 */
private fun Context.soundChoice(options: Settings) =
    canHear().let { SoundChoice(mic = it && options.recordMic, device = it && options.recordDevice) }

/** 시스템의 화면 녹화 허락 창. 한 앱만 고르면 카운트다운을 셀 화면이 달라지므로 전체 화면만 고르게 함 */
private fun Context.screenRequest(): Intent {
    val manager = getSystemService(MediaProjectionManager::class.java)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
    } else {
        manager.createScreenCaptureIntent()
    }
}

internal val PERMISSIONS =
    listOfNotNull(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.POST_NOTIFICATIONS.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU },
    ).toTypedArray()

/** 말소리가 닿으면 좋은 크기(dBFS) */
private val GOOD = -18f..-6f
internal const val SPACE_TO_START = 1024L * 1024 * 1024
private const val COMPOSED_MS = 100L
