package kr.hossam.lecturestudio.android.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kr.hossam.lecturestudio.android.core.model.classroom.ClassTelling
import java.io.File

/** 강의로 저장할 수 있는 문서(docs/LESSON.md 「수업을 강의로 저장하기」). 문서 화면이 만들고 수업 저장이 부름. 메인 스레드에서 부름 */
interface ClassView {
    /** 파일의 이름 */
    val name: String

    /** 강의 폴더에 함께 복사할 옆 파일. 문서 하나뿐이면 null. 저장할 수 없는 문서면 [ClassRefused] */
    suspend fun beside(): ClassBeside?

    /**
     * 문서를 강의 폴더 [folder]에 [title]로 복사하고, 이때부터 있던 일을 [tell]에 말함. 강의에서 부를 문서의 경로를 돌려줌.
     * 할 수 없으면 [ClassRefused]나 [java.io.IOException]
     */
    suspend fun begin(
        folder: File,
        title: String,
        tell: ClassTelling,
    ): String

    /** 하던 말을 마치고 그만 말함 */
    suspend fun end()
}

/** 강의에 복사할 덱 옆의 파일들 */
data class ClassBeside(
    val folder: String,
    val files: Int,
    val bytes: Long,
)

/** 강의로 저장할 수 없는 까닭. [reason]은 문자열 자원 */
class ClassRefused(
    val reason: Int,
) : Exception()

/** 강의로 저장할 수 있는, 지금 화면에 있는 문서 [view]. 없으면 null */
class ClassStage {
    var view by mutableStateOf<ClassView?>(null)
        private set

    /** 수업을 저장하는 중인지. 이때 녹화 단추의 자리에 시간과 일시 정지, 끝내기가 있음 */
    var keeping by mutableStateOf(false)

    fun enter(view: ClassView) {
        this.view = view
    }

    fun leave(view: ClassView) {
        if (this.view === view) this.view = null
    }
}

val LocalClassStage = staticCompositionLocalOf { ClassStage() }

/** 이것이 있는 동안 [view]가 화면의 문서임 */
@Composable
fun ShownForClass(view: ClassView) {
    val stage = LocalClassStage.current
    DisposableEffect(stage, view) {
        stage.enter(view)
        onDispose { stage.leave(view) }
    }
}
