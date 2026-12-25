package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.PDFObject

// 앱이 만든 노트 쪽 알아보기(ARCHITECTURE 「노트와 플래너」). 모두 엔진 스레드에서만 부름

/** 쪽 사전에 두는 앱 전용 표시. 저장하고 쪽을 옮기거나 추출해도 남지만 `graftPage`는 옮기지 않으므로 그 뒤에 다시 적음 */
private const val NOTE_KEY = "HLS_Note"

internal fun PDFObject.markNote() = put(NOTE_KEY, true)

/** 앱이 만든 노트나 플래너 쪽인지 */
internal fun PDFObject.isNote(): Boolean = get(NOTE_KEY).asBoolean()
