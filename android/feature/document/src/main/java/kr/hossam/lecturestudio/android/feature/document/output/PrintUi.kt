package kr.hossam.lecturestudio.android.feature.document.output

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.ui.InputDialog
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.SwitchRow
import kr.hossam.lecturestudio.android.feature.document.save.Choice
import kr.hossam.lecturestudio.android.feature.document.save.GroupTitle

private enum class PrintRange { ALL, PAGE, PICKED }

/** S34. [page]는 지금 쪽(0부터). [onPrint]는 인쇄할 쪽과 메모·판서를 함께 인쇄할지를 받음 */
@Composable
internal fun PrintDialog(
    page: Int,
    pageCount: Int,
    onCancel: () -> Unit,
    onPrint: (List<Int>, Boolean) -> Unit,
) {
    var range by rememberSaveable { mutableStateOf(PrintRange.ALL) }
    var text by rememberSaveable { mutableStateOf("") }
    var marks by rememberSaveable { mutableStateOf(true) }
    val typed = pageRange(text, pageCount)
    val pages =
        when (range) {
            PrintRange.ALL -> List(pageCount) { it }
            PrintRange.PAGE -> listOf(page)
            PrintRange.PICKED -> typed.orEmpty()
        }
    InputDialog(
        title = stringResource(R.string.print_title),
        onDismiss = onCancel,
        confirm = {
            Button(onClick = { onPrint(pages, marks) }, enabled = pages.isNotEmpty()) { Text(stringResource(R.string.print_next)) }
        },
        icon = R.drawable.ic_print,
    ) {
        GroupTitle(R.string.print_range)
        Column(Modifier.selectableGroup()) {
            Choice(stringResource(R.string.print_all, pageCount), range == PrintRange.ALL) { range = PrintRange.ALL }
            Choice(stringResource(R.string.print_page, page + 1), range == PrintRange.PAGE) { range = PrintRange.PAGE }
            Choice(stringResource(R.string.print_picked), range == PrintRange.PICKED) { range = PrintRange.PICKED }
        }
        if (range == PrintRange.PICKED) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                label = { Text(stringResource(R.string.s5_go_field)) },
                supportingText = { Text(stringResource(R.string.print_picked_note, pageCount)) },
                isError = typed == null,
                singleLine = true,
            )
        }
        SwitchRow(R.string.print_marks, marks) { marks = it }
    }
}
