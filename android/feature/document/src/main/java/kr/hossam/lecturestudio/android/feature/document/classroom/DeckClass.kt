package kr.hossam.lecturestudio.android.feature.document.classroom

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kr.hossam.lecturestudio.android.core.data.files.LECTURES_FOLDER
import kr.hossam.lecturestudio.android.core.media.safeFileName
import kr.hossam.lecturestudio.android.core.model.classroom.ClassLine
import kr.hossam.lecturestudio.android.core.model.classroom.ClassLines
import kr.hossam.lecturestudio.android.core.model.classroom.ClassTelling
import kr.hossam.lecturestudio.android.core.model.classroom.DECK_BYTES
import kr.hossam.lecturestudio.android.core.model.classroom.DECK_FILES
import kr.hossam.lecturestudio.android.core.model.classroom.DrawnLine
import kr.hossam.lecturestudio.android.core.model.classroom.TimedLine
import kr.hossam.lecturestudio.android.core.model.classroom.isLeftOutOfDeck
import kr.hossam.lecturestudio.android.core.model.lesson.Spot
import kr.hossam.lecturestudio.android.core.ui.ClassBeside
import kr.hossam.lecturestudio.android.core.ui.ClassRefused
import kr.hossam.lecturestudio.android.core.ui.ClassView
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.ink.InkWatch
import kr.hossam.lecturestudio.android.feature.document.web.HtmlSite
import java.io.File
import java.io.IOException

/** 보이는 슬라이드와 누른 수, 화면에서의 자리(CSS px), 덱이 정한 슬라이드의 폭 */
internal data class DeckPlace(
    val page: Int,
    val click: Int,
    val left: Double,
    val top: Double,
    val width: Double,
    val height: Double,
    val ownWidth: Double,
)

/** 덱의 화면(html.js)이 수업 동안 알리는 것 */
internal interface DeckWatch {
    fun at(place: DeckPlace)

    /** [page]번 슬라이드에 있는 선. 점과 굵기는 폭이 [SLIDE_WIDTH]인 슬라이드의 것 */
    fun lines(
        page: Int,
        lines: List<ClassLine>,
    )
}

/** 판서를 재는 슬라이드의 폭. html.js의 것과 같음 */
internal const val SLIDE_WIDTH = 980.0

/**
 * 수업을 강의로 저장하는 Slidev 덱(PC판 desktop/src/html/class.ts를 옮김). 덱이 말한 슬라이드와 누른 수, 그 위의 선을 말함.
 * 이 앱은 떠난 슬라이드의 판서를 간직하므로, 떠날 때 사라졌다고 하지 않음. 메인 스레드에서만 씀
 */
internal class DeckClass(
    /** 덱의 화면이 알리는 것을 들을 곳을 정함. null이면 그만 들음 */
    private val listen: (DeckWatch?) -> Unit,
    private val site: HtmlSite,
) : ClassView,
    InkWatch,
    DeckWatch {
    private class Going(
        val tell: ClassTelling,
        val lines: ClassLines,
    ) {
        val fading = mutableListOf<Int>()
    }

    private var going: Going? = null

    /** 시작을 준비할 때부터 문서를 닫은 것을 말할 곳 */
    private var telling: ClassTelling? = null
    private var place: DeckPlace? = null
    private var heard = CompletableDeferred<DeckPlace>()

    /** 수업을 시작하기 전에 들은 선 */
    private val before = mutableMapOf<Int, List<ClassLine>>()

    override val name get() = site.name

    override suspend fun beside(): ClassBeside? =
        withContext(Dispatchers.IO) {
            if (!callsFiles()) return@withContext null
            var files = 0
            var bytes = 0L
            for (file in deckFiles()) {
                files++
                bytes += file.size
                if (files > DECK_FILES || bytes > DECK_BYTES) throw ClassRefused(R.string.class_deck_big)
            }
            ClassBeside(site.folder!!.name, files, bytes)
        }

    private fun callsFiles(): Boolean {
        if (site.needsFolder) throw ClassRefused(R.string.class_deck_folder)
        return site.callsFiles()
    }

    /** 먼저 저장한 강의가 덱과 같은 폴더에 있어도 그것은 빼고 복사함 */
    private fun deckFiles() = site.folder!!.files { isLeftOutOfDeck(it) || it == LECTURES_FOLDER }

    override suspend fun begin(
        folder: File,
        title: String,
        tell: ClassTelling,
    ): String {
        telling = tell
        heard = CompletableDeferred()
        before.clear()
        listen(this)
        try {
            val place = withTimeoutOrNull(WAIT_MS) { heard.await() } ?: throw ClassRefused(R.string.class_deck_page)
            withContext(Dispatchers.IO) { copyInto(File(folder, DECK)) }
            val lines = ClassLines({ say(tell, it) }, tell::gone)
            val at = now()
            // 판서는 파일에 없으므로 이미 있는 것도 모두 말함
            before.forEach { (page, there) -> lines.now(page, there, at) }
            going = Going(tell, lines)
            val shown = this.place ?: place
            tell.place(shown.page, shown.click, at)
        } finally {
            if (going == null) listen(null)
        }
        return "$DECK/$nameInLesson"
    }

    /** 문서 제공자는 강의의 경로에 쓸 수 없는 글자가 든 이름도 줌 */
    private val nameInLesson get() = safeFileName(name)

    private fun copyInto(deck: File) {
        deck.mkdirs()
        if (!callsFiles()) return File(deck, nameInLesson).writeBytes(site.document)
        for (file in deckFiles()) {
            // 문서 제공자가 이상한 이름을 주어도 강의 폴더 밖에 쓰지 않음
            if (file.path.any { it == ".." || '/' in it }) throw IOException("a name out of the folder")
            val to = File(deck, if (file.path == listOf(name)) nameInLesson else file.path.joinToString("/"))
            to.parentFile?.mkdirs()
            val from = site.folder!!.open(file.path) ?: throw IOException("cannot read a file of the deck")
            from.use { to.outputStream().use(it::copyTo) }
        }
    }

    private fun say(
        tell: ClassTelling,
        line: TimedLine,
    ): Boolean {
        val place = place!!
        val high = SLIDE_WIDTH * place.height / place.width
        val points = line.line.points.map { Spot(it.x / SLIDE_WIDTH, it.y / high) }
        return tell.line(line, points, line.line.width * place.ownWidth / SLIDE_WIDTH)
    }

    override suspend fun end() {
        going = null
        telling = null
        listen(null)
    }

    /** 문서를 닫았거나 웹뷰가 죽음 */
    fun close() {
        telling?.closed()
    }

    // ---------- 덱의 화면이 알린 것 ----------

    override fun at(place: DeckPlace) {
        val last = this.place
        this.place = place
        heard.complete(place)
        val going = going ?: return
        if (place.page != last?.page || place.click != last.click) going.tell.place(place.page, place.click, now())
    }

    override fun lines(
        page: Int,
        lines: List<ClassLine>,
    ) {
        val going = going
        if (going == null) before[page] = lines else going.lines.now(page, lines, now())
    }

    // ---------- 판서 ----------

    /** [page]는 늘 0. 점과 굵기는 화면의 CSS px */
    override fun wrote(
        page: Int,
        line: DrawnLine,
        fades: Boolean,
    ) {
        val going = going ?: return
        val place = place ?: return
        val scale = place.width / SLIDE_WIDTH
        val onSlide = { spot: Spot -> Spot((spot.x - place.left) / scale, (spot.y - place.top) / scale) }
        val shown = line.line.copy(points = line.line.points.map(onSlide), width = line.line.width / scale)
        val drawn = DrawnLine(shown, line.raw.map(onSlide), line.at)
        if (fades) going.lines.alone(place.page, drawn)?.let(going.fading::add) else going.lines.wrote(drawn)
    }

    override fun faded() {
        val going = going ?: return
        if (going.fading.isNotEmpty()) going.tell.gone(going.fading.toList(), now())
        going.fading.clear()
    }

    private companion object {
        const val DECK = "deck"

        /** 덱이 쪽 번호를 말하기까지 기다리는 시간 */
        const val WAIT_MS = 3_000L
    }
}
