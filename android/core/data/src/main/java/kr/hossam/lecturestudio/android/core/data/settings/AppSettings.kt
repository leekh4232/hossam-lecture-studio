package kr.hossam.lecturestudio.android.core.data.settings

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.model.InkTools
import java.io.IOException

/**
 * 앱 설정 파일(ARCHITECTURE 「설정」) 하나. 설정 화면의 값과 도구 막대에서 고른 값을 함께 둠. 읽지 못하면 처음 값으로 씀.
 * 앱에서 한 번만 만듦. 같은 파일을 두 번 열면 DataStore가 예외를 던짐
 */
class AppSettings(
    context: Context,
) {
    private val installedAt = context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
    private val troubles = Channel<SettingsTrouble>(Channel.CONFLATED)

    /** 사용자에게 알릴 일. 화면이 뜨기 전에 생긴 것도 한 번 나옴 */
    val trouble: Flow<SettingsTrouble> = troubles.receiveAsFlow()

    // 깨진 파일을 그대로 두면 그 뒤로 아무것도 저장되지 않으므로 새 파일로 바꿈
    private val corrupted =
        ReplaceFileCorruptionHandler {
            troubles.trySend(SettingsTrouble.RESET)
            emptyPreferences()
        }
    private val store = PreferenceDataStoreFactory.create(corrupted) { context.preferencesDataStoreFile("settings") }
    private val preferences = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }

    /** 바뀔 때마다 새 값이 나옴 */
    val all: Flow<Settings> = preferences.map { it.toSettings(installedAt) }.distinctUntilChanged()

    // 앱을 켠 뒤 읽은 적이 없으면 null
    private val sharedTools = MutableStateFlow<InkTools?>(null)

    /**
     * 도구 막대에서 마지막에 고른 것. 열린 문서가 모두 이 값 하나를 함께 봄.
     * 문서마다 따로 들고 있으면 먼저 연 문서가 저장할 때, 나중 문서에서 고른 다른 펜의 굵기와 색을 옛 값으로 덮어씀
     */
    val tools: Flow<InkTools> = sharedTools.filterNotNull().onStart { loadTools() }

    suspend fun update(change: (Settings) -> Settings) {
        val saved =
            edit {
                val old = it.toSettings(installedAt)
                val new = change(old)
                // 색 목록과 굵기가 바뀌면 고른 자리도 함께 옮겨야 다음에 읽을 때 같은 색
                if (new.presets != old.presets) {
                    it.put(it.toTools().withPresets(new.presets))
                    sharedTools.update { tools -> tools?.withPresets(new.presets) }
                }
                it.put(old, new, installedAt)
            }
        if (!saved) troubles.trySend(SettingsTrouble.NOT_SAVED)
    }

    /** 기억하지 않게 했으면 앱을 켠 뒤 처음 읽을 때 처음 값으로 돌림 */
    private suspend fun loadTools() {
        if (sharedTools.value != null) return
        if (!all.first().rememberTools) edit { it.forgetTools() }
        // 읽는 사이에 다른 문서가 먼저 읽고 바꾼 값을 되돌리지 않음
        sharedTools.compareAndSet(null, preferences.first().toTools())
    }

    suspend fun saveTools(tools: InkTools) {
        sharedTools.value = tools
        // 적지 못하면 다음에 열 때 전에 고른 값으로 시작할 뿐이라 알리지 않음
        edit { it.put(tools) }
    }

    /** 화면이 사라져도 바꾸던 것은 끝까지 적음. 적지 못하면 false */
    private suspend fun edit(change: (MutablePreferences) -> Unit): Boolean =
        withContext(NonCancellable) {
            try {
                store.edit { change(it) }
                true
            } catch (_: IOException) {
                false
            }
        }
}

enum class SettingsTrouble {
    /** 설정 파일이 깨져 모두 처음 값으로 되돌림 */
    RESET,

    /** 바꾼 설정을 적지 못함 */
    NOT_SAVED,
}
