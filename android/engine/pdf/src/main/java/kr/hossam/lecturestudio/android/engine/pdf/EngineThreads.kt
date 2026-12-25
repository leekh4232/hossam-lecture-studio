@file:OptIn(DelicateCoroutinesApi::class)

package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Page
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.newFixedThreadPoolContext
import kotlinx.coroutines.newSingleThreadContext

// ARCHITECTURE 「스레드 모델」: 한 문서를 두 스레드가 동시에 부르면 안 되므로 Document·Page는 이 스레드에서만 부름
internal val engineDispatcher = newSingleThreadContext("mupdf-engine")

// DisplayList는 여러 스레드에서 동시에 돌려도 됨. 그리기 장치는 스레드마다 따로 써야 하므로 일마다 새로 만듦.
// 스레드 이름은 mupdf-render-1, -2
internal val renderDispatcher = newFixedThreadPoolContext(2, "mupdf-render")

/** MuPDF 객체는 자바 힙 밖 메모리를 잡으므로 다 쓰면 바로 놓음 */
internal inline fun <R> Page.fitzUse(block: (Page) -> R): R =
    try {
        block(this)
    } finally {
        destroy()
    }
