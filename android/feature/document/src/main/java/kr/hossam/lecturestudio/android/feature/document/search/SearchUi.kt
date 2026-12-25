package kr.hossam.lecturestudio.android.feature.document.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.ink.onScreen
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState
import kr.hossam.lecturestudio.android.feature.document.reader.placedPages

/** 보이는 쪽의 찾은 곳을 칠함. 지금 보는 곳만 진하게 칠하고 테두리를 두름 */
@Composable
internal fun SearchHighlights(
    session: SearchSession,
    canvas: PageCanvasState,
    modifier: Modifier,
) {
    if (session.query == null) return
    Canvas(modifier.clipToBounds()) {
        val g = canvas.geometry ?: return@Canvas
        for ((page, view) in g.placedPages(canvas.views)) {
            session.found[page]?.forEachIndexed { index, areas ->
                val isCurrent = session.current == Place(page, index)
                for (area in areas) {
                    val box = g.onScreen(page, area, view)
                    drawRect(FOUND.copy(alpha = if (isCurrent) 0.45f else 0.2f), box.topLeft, box.size)
                    if (isCurrent) drawRect(FOUND, box.topLeft, box.size, style = Stroke(2.dp.toPx()))
                }
            }
        }
    }
}

/** 쪽이 있는 문서의 찾기 막대 */
@Composable
internal fun SearchBar(
    session: SearchSession,
    modifier: Modifier,
) {
    val query = session.query ?: return
    FindBar(session, query, session.current != null, session::search, session::move, session::close, modifier) { SearchCount(session) }
}

/** 찾기 막대가 문서 위쪽에서 차지하는 높이 */
internal val FIND_SPACE = 80.dp

/** 문서 위에 뜨는 찾기 막대(S11). [target]이 바뀌면 글 칸을 다시 고르고, [count]는 찾은 수를 보임 */
@Composable
internal fun FindBar(
    target: Any,
    query: String,
    hasPlace: Boolean,
    onSearch: (String) -> Unit,
    onMove: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
    count: @Composable () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(target) { focus.requestFocus() }
    BackHandler(onBack = onClose)
    Surface(
        modifier = modifier.padding(12.dp).widthIn(max = 560.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
    ) {
        Row(Modifier.height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_search), contentDescription = null, Modifier.padding(start = 8.dp))
            TextField(
                value = query,
                onValueChange = onSearch,
                modifier = Modifier.weight(1f).focusRequester(focus),
                placeholder = { Text(stringResource(R.string.s11_field)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                colors =
                    TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
            )
            count()
            IconButton(onClick = { onMove(-1) }, enabled = hasPlace) {
                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.s11_previous), Modifier.rotate(90f))
            }
            IconButton(onClick = { onMove(1) }, enabled = hasPlace) {
                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.s11_next), Modifier.rotate(-90f))
            }
            IconButton(onClick = onClose) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.action_close))
            }
        }
    }
}

/** 「3 / 17 · 120쪽까지 찾는 중」 */
@Composable
private fun SearchCount(session: SearchSession) {
    if (session.query.isNullOrBlank()) return
    val current = session.current
    val scanning = session.scanning
    val count =
        when {
            current != null -> stringResource(R.string.s11_count, session.found.numberOf(current), session.found.values.sumOf { it.size })
            scanning != null -> stringResource(R.string.s11_count, 0, 0)
            else -> stringResource(R.string.s11_none)
        }
    Text(
        if (scanning == null) count else stringResource(R.string.s11_scanning, count, scanning + 1),
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

/** 시안 .found의 주황 */
private val FOUND = Color(0xFFFF9500)
