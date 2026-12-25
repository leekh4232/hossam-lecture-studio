package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Font
import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFDocument
import java.io.File
import kotlin.math.roundToInt

/**
 * 앱에 넣은 나눔고딕을 MuPDF가 한국어 글꼴로 쓰게 함(ARCHITECTURE 「글 상자와 나눔고딕」). 글꼴이 들어 있지 않은 PDF의
 * 한글도 이 글꼴로 보임. MuPDF의 글꼴 고리는 앱에 하나뿐이라 문서마다 두지 않음. 엔진 스레드에서만 부름
 */
internal object KoreanFont {
    /** PDF에 적는 글꼴 이름 */
    const val NAME = "NanumGothic"

    private var font: Font? = null
    private var file: File? = null

    // U+0020~007E의 너비(1/1000em)
    private var widths = emptyList<Int>()

    /**
     * PDF에 넣을 나눔고딕을 새로 엶. 다 쓴 쪽이 닫음. [font]는 MuPDF가 대신 쓰는 글꼴로 표시해 둘 수 있고,
     * 그런 글꼴은 PDF에 넣어 주지 않음
     */
    fun openToEmbed(): Font = Font(checkNotNull(file) { "no Korean font" }.path)

    /** 처음 한 번만 함. [find]가 null을 주거나 글꼴을 읽지 못하면 기기의 글꼴을 그대로 씀 */
    fun install(find: () -> File?) {
        if (font != null) return
        val found = find() ?: return
        val korean =
            try {
                Font(found.path)
            } catch (_: RuntimeException) {
                return
            }
        file = found
        font = korean
        widths = (0x20..0x7E).map { (korean.advanceGlyph(korean.encodeCharacter(it)) * 1000).roundToInt() }
        Font.installFontLoader { _, script, _, _ -> if (script == "KR") korean else systemFont(script) }
    }

    /**
     * [annot] 외형의 한국어 글꼴에 숫자·빈칸·기호의 너비를 적음(원본 `addKoreanWidths`). MuPDF는 글꼴 이름(Batang)만 적고
     * 너비를 적지 않아, 그대로 두면 한글 사이의 숫자와 빈칸이 한 글자 폭으로 벌어짐
     */
    fun addWidths(
        pdf: PDFDocument,
        annot: PDFAnnotation,
    ) {
        if (widths.isEmpty()) return
        val look = annot.`object`.get("AP")?.get("N")
        val fonts = look?.get("Resources")?.get("Font")
        if (fonts?.isDictionary != true) return
        for (name in fonts) {
            val entry = fonts.get(name) ?: continue
            if (entry.get("BaseFont")?.asName() != "Batang" || entry.get("Encoding")?.asName() != "UniKS-UTF16-H") continue
            val cid = entry.get("DescendantFonts")?.get(0) ?: continue
            if (cid.get("W")?.isArray == true) continue
            val list = pdf.newArray()
            widths.forEach { list.push(it) }
            // 이 인코딩에서 U+0020~007E는 1~95번 글자
            val entries = pdf.newArray()
            entries.push(1)
            entries.append(list)
            cid.put("W", entries)
        }
    }

    /** 다른 문자는 MuPDF의 안드로이드 기본 고리(`androidfonts.c`)처럼 기기의 Noto 글꼴로 씀. [script]는 한자권이면 나라, 아니면 Noto 파일 이름의 문자 이름 */
    private fun systemFont(script: String): Font? {
        val index = CJK.indexOf(script)
        val names =
            when {
                index >= 0 -> listOf("NotoSerifCJK-Regular", "NotoSansCJK-Regular", "DroidSansFallback")
                script == "Arabic" ->
                    listOf(
                        "NotoNaskh-Regular",
                        "NotoNaskhArabic-Regular",
                        "NotoSerifArabic-Regular",
                        "NotoSansArabic-Regular",
                    )
                script == "undefined" -> return null
                else -> listOf("NotoSerif$script-Regular", "NotoSerif$script-VF", "NotoSans$script-Regular", "NotoSans$script-VF")
            }
        for (name in names) {
            val file = EXTENSIONS.map { File("/system/fonts/$name.$it") }.firstOrNull(File::exists) ?: continue
            try {
                return Font(file.path, if (file.extension == "ttc") index.coerceAtLeast(0) else 0)
            } catch (_: RuntimeException) {
                // 다음 이름으로 해 봄
            }
        }
        return null
    }

    // Noto CJK 묶음 파일 안의 차례
    private val CJK = listOf("JP", "KR", "SC", "TC")
    private val EXTENSIONS = listOf("ttf", "otf", "ttc")
}
