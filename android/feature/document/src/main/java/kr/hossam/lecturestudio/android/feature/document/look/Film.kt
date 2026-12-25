package kr.hossam.lecturestudio.android.feature.document.look

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.KeyButton
import kr.hossam.lecturestudio.android.core.ui.LocalBarUpright
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.feature.document.ink.InkSession
import kr.hossam.lecturestudio.android.feature.document.organize.PageThumb
import kr.hossam.lecturestudio.android.feature.document.pageChipText
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState
import kr.hossam.lecturestudio.android.feature.document.reader.PageThumbs
import kr.hossam.lecturestudio.android.feature.document.reader.rememberPageColors

/** 「12 / 48」. 쪽이 바뀔 때만 다시 그림. [open]은 펴고 접는 단추일 때만 있고 앞에 쪽 그림을 붙임 */
@Composable
internal fun PageKey(
    canvas: PageCanvasState,
    pageCount: Int,
    open: Boolean? = null,
    onClick: () -> Unit,
) {
    val page = canvas.page
    KeyButton(stringResource(R.string.s5_page_label, page + 1, pageCount), selected = open, onClick = onClick) {
        // 세로로 선 막대에서는 폭을 아낌
        if (open != null && !LocalBarUpright.current) {
            Icon(painterResource(R.drawable.ic_pages), contentDescription = null, Modifier.padding(start = 10.dp))
        }
        Text(pageChipText(page, pageCount), Modifier.padding(horizontal = 10.dp), fontSize = 13.sp, maxLines = 1)
    }
}

/** 무대의 도구 위에 펴는 작은 쪽 줄. 처음 펼 때 지금 쪽이 보이게 둠 */
@Composable
internal fun PageFilm(
    document: OpenDocument,
    thumbs: PageThumbs,
    canvas: PageCanvasState,
    ink: InkSession,
    theme: ReadTheme,
    onGoTo: () -> Unit,
) {
    val colorsOf = rememberPageColors(theme, document)
    val list = rememberLazyListState(Snapshot.withoutReadObservation { (canvas.page - 2).coerceAtLeast(0) })
    Surface(shape = MaterialTheme.shapes.medium, shadowElevation = 4.dp) {
        Row(Modifier.padding(10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f, fill = false), list, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(document.pageCount, key = document::pageId) { page ->
                    val shown by remember(canvas, page) { derivedStateOf { canvas.page == page } }
                    val size = document.pageSize(page)
                    val label = stringResource(R.string.s9_page, page + 1)
                    val go = { canvas.jumpTo(page) }
                    val spoken =
                        Modifier.clickable(onClick = go).clearAndSetSemantics {
                            contentDescription = label
                            selected = shown
                            onClick {
                                go()
                                true
                            }
                        }
                    PageThumb(
                        thumbs,
                        colorsOf(page),
                        page,
                        document.pageId(page),
                        ink.pageVersion(page),
                        size.width / size.height,
                        selected = shown,
                        checked = false,
                        faded = false,
                        spoken.width(FILM_WIDTH),
                    )
                }
            }
            ActionButton(R.drawable.ic_search, R.string.s5_go_title, onClick = onGoTo)
        }
    }
}

private val FILM_WIDTH = 66.dp
