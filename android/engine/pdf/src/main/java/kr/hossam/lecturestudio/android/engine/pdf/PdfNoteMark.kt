package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.PDFObject
import java.security.MessageDigest

// 앱이 만든 노트 쪽 알아보기(ARCHITECTURE 「노트와 플래너」). 모두 엔진 스레드에서만 부름

/** 쪽 사전에 두는 앱 전용 표시. 저장하고 쪽을 옮기거나 추출해도 남지만 `graftPage`는 옮기지 않으므로 그 뒤에 다시 적음 */
private const val NOTE_KEY = "HVA_Note"

internal fun PDFObject.markNote() = put(NOTE_KEY, true)

/** 앱이 만든 노트나 플래너 쪽인지 */
internal fun PDFObject.isNote(): Boolean = get(NOTE_KEY).asBoolean() || isOldNote()

/** 표시가 없던 0.1.4~0.1.6의 노트인지. 쪽마다 내용을 읽으면 느리므로 쪽의 크기와 자원부터 봄 */
private fun PDFObject.isOldNote(): Boolean {
    val (_, _, width, height) = get("MediaBox").items().map { it.asFloat() }.takeIf { it.size == 4 } ?: return false
    val wide = width > height
    val resources = get("Resources")
    val contents = get("Contents")
    if (width != A4_WIDTH && height != A4_WIDTH || !resources.isDictionary || resources.size() > 1 || !contents.isStream) return false
    return try {
        isOldNote(contents.readStream().decodeToString(), wide)
    } catch (_: RuntimeException) {
        // 깨진 내용. 문서는 그대로 열림
        false
    }
}

/** 쪽의 내용이 0.1.4~0.1.6이 적은 것과 똑같은지. 플래너는 날짜마다 다르므로 제목 줄만 봄. 빈 노트는 내용이 없어 알 수 없음 */
internal fun isOldNote(
    content: String,
    wide: Boolean,
): Boolean = sha256(content) in OLD_NOTES || OLD_TITLES.getValue(wide).matches(content.substringBefore('\n'))

/** 줄·모눈·점 노트와 리갈패드(세로형, 가로형)의 옛 내용. 지금의 모양을 바꿔도 옛 노트를 알아보게 SHA-256으로 적어 둠 */
private val OLD_NOTES =
    setOf(
        "457dc3db5d1f6909f4dd9a6aabf3e00b1adb9fe275bdcc8711b312f77a289963",
        "bc4a79d02861f17d837bca902e211643ada3c0514ed08f48a1cf79dd13cb815f",
        "8edf9fb2d0ee6f8479fa4c7b8515767c0084c1b0f35cdf61eab276601b58b593",
        "800b9494e48a2fcc3ed718a41762508554c832554c80c15e4884b4fdae0bb59e",
        "4a611b99960ecb022e0365e9e5d8b79a45544049c3dbebca329ff5ee8bdd6fbf",
        "e9209fb2703ab1a7195b9207f8839f4e57a97ac34c382be5659dae8c4ec5884a",
        "3543754b09174431af1939db498d5de599439ad88305eaf7c1218ecaff7bb699",
        "53d0a338e41689b3ea1c0dc54e997dddad0fc5dcc79fbf91eeffc2c8d5772d32",
    )

/** 옛 플래너의 첫 줄(제목). 글자 번호만 다름. 열쇠는 가로형인지 */
private val OLD_TITLES =
    mapOf(false to "787.98", true to "540.98").mapValues { (_, y) ->
        Regex("BT 0\\.275 0\\.322 0\\.357 rg /F0 22\\.00 Tf 34\\.02 ${Regex.escape(y)} Td <([0-9A-F]{4})+> Tj ET")
    }

private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).toHexString()

private const val A4_WIDTH = 595f
