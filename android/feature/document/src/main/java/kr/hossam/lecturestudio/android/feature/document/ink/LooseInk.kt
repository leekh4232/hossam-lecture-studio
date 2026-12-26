package kr.hossam.lecturestudio.android.feature.document.ink

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.model.BarPlace
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.InkTools
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.model.PenKind

/** 파일에 저장하지 않는 판서의 도구. 도구 값은 PDF와 함께 씀. 그은 선과 되돌리기는 이것을 잇는 쪽이 들고 있음 */
@Stable
internal abstract class LooseInk(
    private val settings: AppSettings,
    private val scope: CoroutineScope,
) : InkTarget {
    abstract val canUndo: Boolean
    abstract val canRedo: Boolean

    abstract fun undo()

    abstract fun redo()

    /** 모두 지움 */
    abstract fun clear()

    /** 지워지는 펜이 있는 문서인지 */
    abstract val hasFading: Boolean

    /** 「메모·펜」 모드. 거짓이면 「보기」 */
    var markup by mutableStateOf(false)
        private set
    var tools by mutableStateOf(InkTools())
        private set

    /** 지워지는 펜을 쥐고 있는지 */
    var fading by mutableStateOf(false)
        private set
    var fadingPen by mutableStateOf(firstFadingPen(tools.presets))
        private set

    /** 고른 도구를 한 번 더 눌러 연 투명도 줄 */
    var moreOptions by mutableStateOf(false)
        private set
    final override var options by mutableStateOf(Settings())
        private set

    override var drawing by mutableStateOf(false)

    // PDF에서 고른 펜 종류. 여기서는 쓰지 않지만 도구 값을 저장할 때 잃지 않게 함
    private var pdfPen = PenKind.BALL

    init {
        scope.launch {
            settings.tools.collect {
                pdfPen = it.penKind
                tools = it.copy(penKind = PenKind.BALL)
            }
        }
    }

    /** 설정이 바뀌었음. 고른 색과 굵기는 새 목록에 맞춤 */
    fun follow(next: Settings) {
        val presets = next.presets
        if (presets != options.presets) {
            fadingPen = firstFadingPen(presets)
            tools = tools.withPresets(presets)
        }
        options = next
    }

    // ---------- 모드와 도구 ----------

    fun showMarkup(on: Boolean) {
        markup = on
        moreOptions = false
    }

    /** 도구 막대의 도구 단추. 고른 도구를 한 번 더 누르면 투명도 줄을 열고 닫음 */
    fun pressTool(tool: InkTool) {
        if (tool == held && !fading) moreOptions = !moreOptions else pickTool(tool)
    }

    /** 도구를 고르고 「메모·펜」 모드로 감 */
    fun pickTool(tool: InkTool) {
        showMarkup(true)
        fading = false
        change(tools.copy(tool = tool))
    }

    fun pickFading() {
        moreOptions = false
        fading = true
    }

    /** 지금 도구의 [index]번째 색. 그런 색이 없으면 거짓 */
    fun pickColor(index: Int): Boolean {
        if (index !in
            tools.presets
                .of(held)
                .colors.indices
        ) {
            return false
        }
        if (fading) fadingPen = fadingPen.copy(color = index) else change(tools.withColor(held, index))
        return true
    }

    fun pickWidth(width: Float) {
        if (fading) fadingPen = fadingPen.copy(width = width) else change(tools.withWidth(held, width))
    }

    fun change(next: InkTools) {
        if (next == tools) return
        tools = next
        scope.launch { settings.saveTools(next.copy(penKind = pdfPen)) }
    }

    fun toggleFingerDraws() {
        scope.launch { settings.update { it.copy(fingerDraws = !it.fingerDraws) } }
    }

    /** 화면 모양 [look]의 도구 막대를 옮김 */
    fun moveBar(
        look: Look,
        to: BarPlace,
    ) {
        options = options.withBar(look, to)
        scope.launch { settings.update { it.withBar(look, to) } }
    }

    // ---------- 쥔 도구 ----------

    /** 지워지는 펜은 펜으로 침. PDF에서 고른 글 상자 같은 도구는 여기에 없으므로 펜으로 봄 */
    override val held: InkTool get() = if (fading || PRESENT_TOOLS.none { it.tool == tools.tool }) InkTool.PEN else tools.tool

    /** [tool]로 그을 선의 모양. 긋지 않는 도구면 null */
    fun styleOf(tool: InkTool): InkStyle? = if (fades(tool)) fadingPen.fadingStyle(tools.presets) else tools.style(tool)

    protected fun fades(tool: InkTool) = tool == InkTool.PEN && fading

    // 길게 누르는 판과 누를 주석이 없고, 펜은 볼펜만 있음
    override val hasPanel get() = false
    override val hasPenKinds get() = false

    override fun tap(
        at: Offset,
        tolerance: Float,
    ) = Unit

    override fun openPanel(at: Offset) = Unit

    override fun settle() = Unit
}
