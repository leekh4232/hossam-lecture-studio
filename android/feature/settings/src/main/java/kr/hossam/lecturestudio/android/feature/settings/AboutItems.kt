package kr.hossam.lecturestudio.android.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.SwitchRow
import kr.hossam.lecturestudio.android.core.ui.appVersion

@Composable
internal fun AboutItems(
    settings: Settings,
    update: Update,
    onCheckUpdate: () -> Unit,
    onFeedback: () -> Unit,
) {
    val context = LocalContext.current
    val version = remember(context) { context.appVersion }
    var reading by remember { mutableStateOf<License?>(null) }
    Column {
        Text(stringResource(R.string.app_name))
        Note(stringResource(R.string.set_version, version))
        Note(stringResource(R.string.set_copyright))
        Note(stringResource(R.string.set_source))
        TextButton(onClick = { reading = License.AGPL }) { Text(stringResource(R.string.set_app_license)) }
        TextButton(onFeedback) { Text(stringResource(R.string.fb_title)) }
    }
    SwitchRow(R.string.set_update, settings.updateCheck, R.string.set_update_note) { on -> update { it.copy(updateCheck = on) } }
    TextButton(onCheckUpdate) { Text(stringResource(R.string.set_update_now)) }
    Text(stringResource(R.string.set_licenses))
    for (part in PARTS) {
        Column(Modifier.fillMaxWidth().clickable { reading = part.license }.padding(vertical = 4.dp)) {
            Text("${part.name} ${part.version}")
            Note(part.license.title)
        }
    }
    reading?.let { LicenseDialog(it) { reading = null } }
}

@Composable
private fun LicenseDialog(
    license: License,
    onClose: () -> Unit,
) {
    val assets = LocalContext.current.assets
    val text by produceState("", license) {
        value = withContext(Dispatchers.IO) { assets.open(license.file).use { it.reader().readText() } }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(license.title) },
        text = { Text(text, Modifier.verticalScroll(rememberScrollState()), fontSize = 12.sp) },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) } },
    )
}

/** [file]은 assets 안 자리. 나눔고딕의 것은 글꼴과 함께 `:core:ui`에 있음 */
private enum class License(
    val title: String,
    val file: String,
) {
    AGPL("GNU Affero General Public License 3.0", "licenses/AGPL-3.0.txt"),
    OFL("SIL Open Font License 1.1", "fonts/OFL.txt"),
    APACHE("Apache License 2.0", "licenses/Apache-2.0.txt"),
    BSD("BSD 3-Clause License", "licenses/protobuf-BSD-3-Clause.txt"),
    HIGHLIGHT_JS("BSD 3-Clause License", "licenses/highlight.js-BSD-3-Clause.txt"),
    MD_VIEWER("MIT License", "licenses/hossam-md-viewer-MIT.txt"),
    MARKED("MIT License", "licenses/marked-MIT.txt"),
    KATEX("MIT License", "licenses/KaTeX-MIT.txt"),
}

private class Part(
    val name: String,
    val version: String,
    val license: License,
)

/** 앱에 든 다른 이의 것. 이름, 판, 라이선스는 받아 온 의존성의 POM과 글꼴 파일에서 읽음. `libs.versions.toml`이나 `assets/web`의 `md-viewer`나 `katex`를 고치면 함께 고침 */
private val PARTS =
    listOf(
        Part("MuPDF (com.artifex.mupdf:fitz)", "1.28.5", License.AGPL),
        Part("나눔고딕 (NanumGothic)", "3.020", License.OFL),
        Part("AndroidX Compose", "1.13.1", License.APACHE),
        Part("AndroidX Compose Material 3", "1.5.0", License.APACHE),
        Part("AndroidX Activity", "1.13.1", License.APACHE),
        Part("AndroidX Lifecycle", "2.11.1", License.APACHE),
        Part("AndroidX Navigation 3", "1.2.2", License.APACHE),
        Part("AndroidX Room", "2.8.5", License.APACHE),
        Part("AndroidX DataStore", "1.3.0", License.APACHE),
        Part("AndroidX Ink", "1.0.0", License.APACHE),
        Part("AndroidX WebKit", "1.18.0", License.APACHE),
        Part("Kotlin", "2.5.0", License.APACHE),
        Part("kotlinx.coroutines", "1.11.0", License.APACHE),
        Part("kotlinx.serialization", "1.13.0", License.APACHE),
        Part("Okio", "3.17.0", License.APACHE),
        Part("Protocol Buffers (datastore-preferences-external-protobuf)", "1.3.0", License.BSD),
        Part("Hossam MD Viewer", "0.1.12", License.MD_VIEWER),
        Part("marked", "12.0.2", License.MARKED),
        Part("KaTeX", "0.19.2", License.KATEX),
        Part("highlight.js", "11.11.1", License.HIGHLIGHT_JS),
        Part("DOMPurify", "3.5.1", License.APACHE),
    )
