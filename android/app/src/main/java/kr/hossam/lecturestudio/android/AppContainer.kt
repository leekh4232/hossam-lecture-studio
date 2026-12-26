package kr.hossam.lecturestudio.android

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.AppStores
import kr.hossam.lecturestudio.android.core.data.files.ClassFolders
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.DraftApprovals
import kr.hossam.lecturestudio.android.core.data.files.LessonSaving
import kr.hossam.lecturestudio.android.core.data.files.SharedStorage
import kr.hossam.lecturestudio.android.core.data.recent.Thumbnails
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.media.MovieFile
import kr.hossam.lecturestudio.android.core.model.NotePage
import kr.hossam.lecturestudio.android.core.ui.KOREAN_FONT
import kr.hossam.lecturestudio.android.engine.api.DocumentEngine
import kr.hossam.lecturestudio.android.engine.lesson.LessonOpener
import kr.hossam.lecturestudio.android.engine.lesson.VideoMaker
import kr.hossam.lecturestudio.android.engine.pdf.PdfEngine
import kr.hossam.lecturestudio.android.feature.document.lesson.WebStage
import kr.hossam.lecturestudio.android.feature.document.output.Captures
import kr.hossam.lecturestudio.android.feature.document.output.WorkFiles
import kr.hossam.lecturestudio.android.feature.document.save.DocumentSaver
import kr.hossam.lecturestudio.android.feature.document.save.withPdfExtension
import kr.hossam.lecturestudio.android.feature.feedback.Feedback
import kr.hossam.lecturestudio.android.feature.record.ClassKeeper
import kr.hossam.lecturestudio.android.feature.record.ScreenRecorder
import kr.hossam.lecturestudio.android.feature.update.Updater
import java.io.File
import java.io.IOException

/** 저장소와 엔진을 앱에서 한 번만 만들어 화면에 넘김(ARCHITECTURE 「모듈」, DI 라이브러리 없음) */
class AppContainer(
    context: Context,
) {
    val storage = SharedStorage(context)
    val files = DocumentFiles(context.contentResolver, storage)
    private val stores = AppStores(context, files)
    val recent = stores.recent
    val drafts = stores.drafts
    val bookmarks = stores.bookmarks
    val signatures = stores.signatures
    val thumbnails = Thumbnails(File(context.cacheDir, "covers"))
    val settings = AppSettings(context)
    val engine: DocumentEngine = PdfEngine { koreanFont(context) }
    val saver = DocumentSaver(files, stores.pendingSaves, engine)
    val workFiles = WorkFiles(File(context.cacheDir, "work"))
    val recorder = ScreenRecorder(context)
    val classKeeper = ClassKeeper(context, ClassFolders(storage, File(context.noBackupFilesDir, "class")))

    /** 연 강의가 쓰는 그림과 음성은 시스템이 비울 수 있는 캐시에 두지 않음 */
    val lessons = LessonOpener(files, engine, WebStage(context, settings), File(context.noBackupFilesDir, "lesson"))
    val lessonSaving = LessonSaving(files, storage)

    /** 다른 기기로 옮겨지지 않게 백업에서 빠지는 자리에 둠 */
    val approvals = DraftApprovals(files, File(context.noBackupFilesDir, "approvals"))
    val videoMaker = VideoMaker(context, lessons, CoroutineScope(SupervisorJob() + Dispatchers.Default))
    val updater = Updater(context, settings) { recorder.state.value.busy || classKeeper.busy || videoMaker.busy }

    /** 화면을 처음 열 때 만듦. 그 전에는 쓴 글과 로그인 정보를 읽지 않음 */
    val feedback by lazy { Feedback.create(context) }

    /** 폴더 이름은 `res/xml/shared_files.xml`과 같아야 함 */
    val captures = Captures(File(context.cacheDir, "captures"))

    /** 화면이 사라진 뒤에도 끝내야 하는 일(문서 닫기, 읽던 자리 쓰기) */
    val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 화면 모양. 설정을 읽기 전에는 null이고, 화면은 다른 모양이 잠깐 보이지 않게 그때까지 그리지 않음 */
    val look = settings.all.map { it.look }.stateIn(closeScope, SharingStarted.Eagerly, null)

    /** 노트 한 쪽짜리 새 PDF를 사본과 같은 폴더에 만들고 주소를 돌려줌. 만들지 못했으면 null */
    suspend fun makeNote(
        page: NotePage,
        name: String,
    ): Uri? {
        val made = workFiles.newFile()
        try {
            if (engine.writeNote(page, made) != null) return null
            val target = withContext(Dispatchers.IO) { files.newCopy(withPdfExtension(name)) } ?: return null
            return target.takeIf { saver.saveMade(made, it) }
        } finally {
            made.delete()
        }
    }

    init {
        // 문서 화면이 새 파일을 만들거나 새 판을 받기 전에 끝나야 하므로 여기서 바로 지움
        workFiles.clean()
        lessons.clean()
        updater.clean()
        classKeeper.finishLeft()
        closeScope.launch {
            captures.clean()
            // 앞 판은 암호로 연 문서의 그림도 여기에 두었음
            File(context.cacheDir, "thumbnails").deleteRecursively()
            MovieFile.tidy(context.contentResolver)
        }
    }
}

/** 앱에 넣은 나눔고딕. 엔진은 파일만 읽으므로 처음에 한 번 풀어 둠. 풀지 못하면 null이고 기기 글꼴로 보임 */
private fun koreanFont(context: Context): File? {
    val file = File(context.noBackupFilesDir, KOREAN_FONT)
    if (file.exists()) return file
    // 쓰다가 꺼져도 반쪽 파일이 남지 않게 다 쓴 뒤 이름을 바꿈
    val part = File(file.path + ".part")
    return try {
        file.parentFile?.mkdirs()
        context.assets.open(KOREAN_FONT).use { from -> part.outputStream().use(from::copyTo) }
        file.takeIf(part::renameTo)
    } catch (_: IOException) {
        null
    }
}
