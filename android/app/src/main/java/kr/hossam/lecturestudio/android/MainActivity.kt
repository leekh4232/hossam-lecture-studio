package kr.hossam.lecturestudio.android

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.channels.Channel
import kr.hossam.lecturestudio.android.core.ui.HossamTheme
import kr.hossam.lecturestudio.android.core.ui.LocalRecordStage
import kr.hossam.lecturestudio.android.feature.document.lesson.MakePanel
import kr.hossam.lecturestudio.android.feature.record.ClassHost
import kr.hossam.lecturestudio.android.feature.record.RecordHost
import kr.hossam.lecturestudio.android.feature.update.UpdateDialogs
import java.io.File

class MainActivity : ComponentActivity() {
    // 다른 앱에서 받은 문서 URI. 화면이 받아 문서로 감
    private val incoming = Channel<String>(Channel.UNLIMITED)
    private val container get() = (application as HossamApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 회전이나 프로세스 되살리기로 다시 만들 때는 같은 인텐트를 또 받지 않음
        if (savedInstanceState == null) {
            receive(intent)
            container.updater.checkOnStart()
        }
        setContent {
            val look by container.look.collectAsStateWithLifecycle()
            HossamTheme(look ?: return@setContent) {
                val classState by container.classKeeper.state.collectAsStateWithLifecycle()
                val recordState by container.recorder.state.collectAsStateWithLifecycle()
                RecordHost(container.recorder, container.settings, blocked = classState.busy) { record, recordItem ->
                    val open: (File) -> Unit = { incoming.trySend(Uri.fromFile(it).toString()) }
                    ClassHost(container.classKeeper, recording = recordState.busy, open) { keeping, classItem ->
                        AppNavigation(container, incoming, keeping ?: record) { close ->
                            recordItem(close)
                            classItem(close)
                        }
                    }
                    // 녹화하는 문서를 덮지 않음
                    if (LocalRecordStage.current.ratio == null) MakePanel(container.videoMaker)
                }
                UpdateDialogs(container.updater)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent) {
        val uri = incomingDocument(intent.action, intent.dataString, intent.stream()?.toString(), intent.flags) ?: return
        // 영구 권한은 받은 인텐트에 FLAG_GRANT_PERSISTABLE_URI_PERMISSION이 있을 때만 받음
        container.files.keepAccess(Uri.parse(uri), intent.flags)
        incoming.trySend(uri)
    }
}

private fun Intent.stream(): Uri? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    } else {
        @Suppress("DEPRECATION")
        getParcelableExtra(Intent.EXTRA_STREAM)
    }
