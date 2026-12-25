package kr.hossam.lecturestudio.android.feature.document.output

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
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
import kr.hossam.lecturestudio.android.core.ui.sizeText
import kr.hossam.lecturestudio.android.feature.document.save.PickPlaceButton
import kr.hossam.lecturestudio.android.feature.document.save.SaveDialog

/** S33의 결과. [name]은 처음 넣어 둘 새 파일 이름 */
@Composable
internal fun CompressedDialog(
    made: SaveDialog.Compressed,
    name: String,
    onCancel: () -> Unit,
    onPick: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(name) }
    InputDialog(
        title = stringResource(R.string.zip_title),
        onDismiss = onCancel,
        confirm = { PickPlaceButton(text, onPick) },
        icon = R.drawable.ic_zip,
        spacing = 12.dp,
    ) {
        Text(stringResource(R.string.zip_result, sizeText(made.from), sizeText(made.to), savedPercent(made.from, made.to)))
        if (made.signed) Text(stringResource(R.string.zip_signed), color = MaterialTheme.colorScheme.error)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.zip_name)) },
            singleLine = true,
        )
    }
}

/** [from]바이트가 [to]바이트로 몇 % 줄었는지. 1%가 안 되거나 늘었으면 0 */
internal fun savedPercent(
    from: Long,
    to: Long,
): Int = if (to >= from) 0 else ((from - to) * 100 / from).toInt()
