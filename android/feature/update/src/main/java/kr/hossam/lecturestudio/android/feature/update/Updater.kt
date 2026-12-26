package kr.hossam.lecturestudio.android.feature.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.ui.appVersion
import kr.hossam.lecturestudio.android.core.ui.userAgent
import java.io.File
import java.io.IOException

sealed interface UpdateState {
    data object Idle : UpdateState

    data object Checking : UpdateState

    /** 새 판이 없음 */
    data object Latest : UpdateState

    data class Found(
        val release: Release,
    ) : UpdateState

    /** 설치하면 잃을 것이 있어 멈춤 */
    data class Blocked(
        val by: UpdateBlock,
    ) : UpdateState

    /** 「알 수 없는 앱 설치」 허락이 필요함 */
    data class NeedsPermission(
        val release: Release,
    ) : UpdateState

    data class Downloading(
        val bytes: Long,
        val size: Long,
    ) : UpdateState

    /** 시스템 설치에 넘김. [confirmation]은 사용자에게 물을 시스템 창이고, 시스템이 물어 오기 전이면 null */
    data class Installing(
        val session: Int,
        val confirmation: Intent? = null,
    ) : UpdateState

    data class Failed(
        val step: UpdateStep,
        val problem: UpdateProblem,
    ) : UpdateState
}

/** 실패한 단계 */
enum class UpdateStep { CHECK, DOWNLOAD, INSTALL }

/** 설치하면 앱이 꺼지므로 먼저 끝내야 하는 일 */
enum class UpdateBlock { UNSAVED, RECORDING }

/** 자동 업데이트(ARCHITECTURE 「자동 업데이트」). 앱에 하나이고 화면이 다시 만들어져도 이어짐. 모두 메인 스레드에서 부름 */
class Updater(
    private val context: Context,
    private val settings: AppSettings,
    private val isRecording: () -> Boolean,
) {
    private val scope = MainScope()
    private val installer = ApkInstaller(context)
    private val folder = File(context.cacheDir, "update")
    private val versionName = context.appVersion
    private val gitHub = GitHub(context.userAgent)
    private var job: Job? = null

    private val mutableState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = mutableState.asStateFlow()

    /** 앱이 꺼지면 잃을 변경이나 판서가 열린 문서에 있는지. 문서를 여는 화면이 정함 */
    var hasUnsaved: () -> Boolean = { false }

    /** 앱이 꺼져 지우지 못한 파일을 지움. 앱이 뜰 때 한 번 부름 */
    fun clean() {
        folder.listFiles()?.forEach { it.delete() }
    }

    /** 앱을 켤 때. 새 판이 있을 때만 알림 */
    fun checkOnStart() {
        scope.launch {
            val options = settings.all.first()
            val now = System.currentTimeMillis()
            if (!options.updateCheck || !isCheckDue(options.updateCheckedAt, now)) return@launch
            settings.update { it.copy(updateCheckedAt = now) }
            val release =
                try {
                    newer()
                } catch (_: IOException) {
                    null
                }
            if (release != null && state.value == UpdateState.Idle) mutableState.value = UpdateState.Found(release)
        }
    }

    /** 「새 판 확인」을 누름. 결과를 늘 알림 */
    fun check() =
        work(UpdateState.Checking, UpdateStep.CHECK, UpdateProblem.CONNECT) {
            mutableState.value = newer()?.let(UpdateState::Found) ?: UpdateState.Latest
        }

    private suspend fun newer(): Release? {
        val now = Version.of(versionName) ?: throw UpdateException(UpdateProblem.RELEASE)
        return withContext(Dispatchers.IO) { gitHub.latest() }?.takeIf { it.version > now }
    }

    private fun blocker(): UpdateBlock? =
        when {
            isRecording() -> UpdateBlock.RECORDING
            hasUnsaved() -> UpdateBlock.UNSAVED
            else -> null
        }

    /** 「받아서 설치」를 누르거나 허락 화면에서 돌아옴 */
    fun install(release: Release) {
        val block = blocker()
        when {
            block != null -> mutableState.value = UpdateState.Blocked(block)
            !installer.allowed -> mutableState.value = UpdateState.NeedsPermission(release)
            else -> download(release)
        }
    }

    private fun download(release: Release) =
        work(UpdateState.Downloading(0, release.size), UpdateStep.DOWNLOAD, UpdateProblem.DOWNLOAD) {
            val id =
                withApk { apk ->
                    gitHub.download(release, apk) { bytes ->
                        ensureActive()
                        mutableState.update { if (it is UpdateState.Downloading) it.copy(bytes = bytes) else it }
                    }
                    if (!installer.isUpdate(apk)) throw UpdateException(UpdateProblem.NOT_OURS)
                    installing { installer.prepare(apk) }
                }
            // 받는 동안 녹화를 시작했을 수 있음
            val block = blocker()
            if (block != null) {
                installer.abandon(id)
                mutableState.value = UpdateState.Blocked(block)
            } else {
                mutableState.value = UpdateState.Installing(id)
                installing { installer.commit(id) }
            }
        }

    /** 받은 뒤 시스템 설치에 넘기다 멈춘 것은 받기가 아니라 설치의 실패임 */
    private inline fun <T> installing(act: () -> T): T =
        try {
            act()
        } catch (_: IOException) {
            throw UpdateException(UpdateProblem.INSTALL)
        }

    /** 받을 빈 파일로 [use]를 하고, 어떻게 끝나든 파일을 지움 */
    private suspend fun <T> withApk(use: CoroutineScope.(File) -> T): T =
        withContext(Dispatchers.IO) {
            folder.mkdirs()
            val apk = File.createTempFile("new", ".apk", folder)
            try {
                use(apk)
            } finally {
                apk.delete()
            }
        }

    private fun work(
        first: UpdateState,
        step: UpdateStep,
        problem: UpdateProblem,
        block: suspend CoroutineScope.() -> Unit,
    ) {
        if (job?.isActive == true) return
        mutableState.value = first
        job =
            scope.launch {
                try {
                    block()
                } catch (e: IOException) {
                    ensureActive()
                    val why = (e as? UpdateException)?.problem ?: problem
                    mutableState.value = UpdateState.Failed(if (why == UpdateProblem.INSTALL) UpdateStep.INSTALL else step, why)
                }
            }
    }

    /** 창을 닫음. 하던 일이 있으면 그만둠 */
    fun dismiss() {
        job?.cancel()
        (state.value as? UpdateState.Installing)?.let { installer.abandon(it.session) }
        mutableState.value = UpdateState.Idle
    }

    /** 시스템 설치가 보낸 결과. [confirmation]은 사용자에게 물을 시스템 창 */
    internal fun onInstall(
        id: Int,
        status: Int,
        confirmation: Intent?,
    ) {
        val now = (state.value as? UpdateState.Installing)?.takeIf { it.session == id } ?: return
        mutableState.value = now.after(status, confirmation)
        openInstaller()
    }

    /** 시스템 설치 창을 엶. 앱이 뒤에 있으면 시스템이 말없이 막으므로, 창의 단추로 다시 부를 수 있게 둠 */
    fun openInstaller() {
        val confirmation = (state.value as? UpdateState.Installing)?.confirmation ?: return
        context.startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** 시스템 설치의 결과 [status]를 받은 뒤 */
internal fun UpdateState.Installing.after(
    status: Int,
    confirmation: Intent?,
): UpdateState =
    when {
        status == PackageInstaller.STATUS_PENDING_USER_ACTION && confirmation != null -> copy(confirmation = confirmation)
        status == PackageInstaller.STATUS_SUCCESS || status == PackageInstaller.STATUS_FAILURE_ABORTED -> UpdateState.Idle
        else -> UpdateState.Failed(UpdateStep.INSTALL, UpdateProblem.INSTALL)
    }
