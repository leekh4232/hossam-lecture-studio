package kr.hossam.lecturestudio.android.core.data.settings

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kr.hossam.lecturestudio.android.core.model.BarEdge
import kr.hossam.lecturestudio.android.core.model.BarPlace
import kr.hossam.lecturestudio.android.core.model.BodyWidth
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.model.NoteKind
import kr.hossam.lecturestudio.android.core.model.NoteSize
import kr.hossam.lecturestudio.android.core.model.NoteStyle
import kr.hossam.lecturestudio.android.core.model.PageLayout
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.core.model.ToolPresets

/** 설정 화면(S31~S32)에서 바꾸는 값(ARCHITECTURE 「설정」의 표). 바꾼 적이 없는 값은 처음 값 */
data class Settings(
    /** 화면 모양. 바꾸면 열린 문서를 그대로 둔 채 바로 바뀜 */
    val look: Look = Look.LINE,
    /** 화면 모양마다 도구 막대를 둔 자리 */
    val bars: Map<Look, BarPlace> = Look.entries.associateWith { it.firstBar },
    /** PDF의 쪽 보기 방식. 문서의 「더 보기」에서 바꾼 것도 여기에 남음 */
    val layout: PageLayout = PageLayout.SINGLE,
    val readTheme: ReadTheme = ReadTheme.LIGHT,
    /** 「손가락으로도 그리기」. 거짓이면 「S펜으로만 그리기」 */
    val fingerDraws: Boolean = false,
    /** S펜 옆 단추를 누르고 있는 동안 지우개 */
    val sideButton: Boolean = true,
    /** 거짓이면 앱을 켤 때 도구 값을 처음 값으로 돌림 */
    val rememberTools: Boolean = true,
    /** 지워지는 펜의 마지막 획이 남아 있는 시간(초) */
    val fadeSeconds: Int = 3,
    val presets: ToolPresets = ToolPresets(),
    /** 저장하지 않은 변경을 임시 보관할지 */
    val drafts: Boolean = true,
    val shortcuts: Shortcuts = Shortcuts(),
    /** md 본문의 폭과 글자 크기 배율. md 화면의 「더 보기」에서 바꿈 */
    val bodyWidth: BodyWidth = BodyWidth.NORMAL,
    val textScale: Float = 1f,
    /** 문서마다 탭을 엶. 거짓이면 문서 하나를 바꿔 엶 */
    val tabs: Boolean = true,
    val maxTabs: Int = 5,
    /** 녹화에 마이크와 기기 소리를 넣을지. 녹화 시작 창에서 바꿈 */
    val recordMic: Boolean = true,
    val recordDevice: Boolean = true,
    /** 이 설치에서 녹화에 쓰는 권한을 물은 적이 있는지 */
    val recordAsked: Boolean = false,
    /** 이 설치에서, 쓸 수 없는 파일을 저장할 때 「모든 파일에 대한 접근」을 물은 적이 있는지 */
    val storageAsked: Boolean = false,
    /** 폴더 트리에서 마지막으로 본 폴더의 경로. 연 적이 없으면 빈 글 */
    val lastFolder: String = "",
    /** 폴더 트리의 파일을 날짜순으로 보일지. 거짓이면 이름순 */
    val filesByDate: Boolean = false,
    /** 앱을 켤 때 새 판을 확인할지 */
    val updateCheck: Boolean = true,
    /** 켤 때 마지막으로 확인한 때(epoch ms) */
    val updateCheckedAt: Long = 0,
    /** 노트를 고르는 창에서 마지막에 고른 것 */
    val note: NoteStyle = NoteStyle(),
) {
    /** 화면 모양 [look]의 도구 막대를 [to]로 옮긴 값 */
    fun withBar(
        look: Look,
        to: BarPlace,
    ) = copy(bars = bars + (look to to))

    companion object {
        val TEXT_SCALES = listOf(0.7f, 0.8f, 0.9f, 1f, 1.1f, 1.2f, 1.35f, 1.5f, 1.75f, 2f)
        val FADE_SECONDS = 1..10
        val MAX_TABS = 2..10
    }
}

// 키 이름은 이미 저장된 값과 이어지므로 바꾸지 않음
private val LOOK = stringPreferencesKey("look")
private val LAYOUT = stringPreferencesKey("layout")
private val READ_THEME = stringPreferencesKey("readTheme")
private val FINGER_DRAWS = booleanPreferencesKey("fingerDraws")
private val SIDE_BUTTON = booleanPreferencesKey("sideButton")
private val REMEMBER_TOOLS = booleanPreferencesKey("rememberTools")
private val FADE_SECONDS = intPreferencesKey("fadeSeconds")
private val DRAFTS = booleanPreferencesKey("drafts")
private val BODY_WIDTH = stringPreferencesKey("web.width")
private val TEXT_SCALE = floatPreferencesKey("web.textScale")
private val TABS = booleanPreferencesKey("tabs")
private val MAX_TABS = intPreferencesKey("maxTabs")

/** 화면 모양 하나에서 도구 막대를 둔 자리의 키. 「도구의 색과 굵기 기억하기」를 끄면 지우는 `tools.` 키와 섞이지 않게 함 */
private class BarKeys(
    name: String,
) {
    val edge = stringPreferencesKey("$name.edge")
    val x = floatPreferencesKey("$name.x")
    val y = floatPreferencesKey("$name.y")
}

private val BARS = Look.entries.associateWith { BarKeys("toolbar.${it.name.lowercase()}") }
private val RECORD_MIC = booleanPreferencesKey("record.mic")
private val RECORD_DEVICE = booleanPreferencesKey("record.device")

// 권한은 백업되지 않으므로 물은 설치의 때를 적음. 백업에서 되살린 값은 지금 설치와 달라 다시 물음
private val RECORD_ASKED = longPreferencesKey("record.askedIn")
private val STORAGE_ASKED = longPreferencesKey("storage.askedIn")
private val LAST_FOLDER = stringPreferencesKey("files.folder")
private val FILES_BY_DATE = booleanPreferencesKey("files.byDate")
private val UPDATE_CHECK = booleanPreferencesKey("update.check")
private val UPDATE_CHECKED_AT = longPreferencesKey("update.checkedAt")
private val NOTE_KIND = stringPreferencesKey("note.kind")
private val NOTE_WIDE = booleanPreferencesKey("note.wide")
private val NOTE_MONDAY_FIRST = booleanPreferencesKey("note.mondayFirst")
private val NOTE_SIZE = stringPreferencesKey("note.size")
private val PEN_COLORS = stringPreferencesKey("colors.pen")
private val MARKER_COLORS = stringPreferencesKey("colors.marker")
private val PEN_WIDTHS = stringPreferencesKey("widths.pen")
private val MARKER_WIDTHS = stringPreferencesKey("widths.marker")
private val ERASER_WIDTHS = stringPreferencesKey("widths.eraser")
private val FADING_WIDTHS = stringPreferencesKey("widths.fading")
private val ShortcutAction.preference get() = stringPreferencesKey("shortcuts.$key")

/** [installedAt]은 지금 설치의 때(epoch ms) */
internal fun Preferences.toSettings(installedAt: Long): Settings {
    val first = Settings()
    return Settings(
        look = Look.entries.firstOrNull { it.name == this[LOOK] } ?: first.look,
        bars = BARS.mapValues { (look, keys) -> toBar(keys, look.firstBar) },
        layout = PageLayout.entries.firstOrNull { it.name == this[LAYOUT] } ?: first.layout,
        readTheme = ReadTheme.entries.firstOrNull { it.name == this[READ_THEME] } ?: first.readTheme,
        fingerDraws = this[FINGER_DRAWS] ?: first.fingerDraws,
        sideButton = this[SIDE_BUTTON] ?: first.sideButton,
        rememberTools = this[REMEMBER_TOOLS] ?: first.rememberTools,
        fadeSeconds = this[FADE_SECONDS]?.coerceIn(Settings.FADE_SECONDS) ?: first.fadeSeconds,
        presets = toPresets(),
        drafts = this[DRAFTS] ?: first.drafts,
        shortcuts = toShortcuts(),
        bodyWidth = BodyWidth.entries.firstOrNull { it.name == this[BODY_WIDTH] } ?: first.bodyWidth,
        textScale = this[TEXT_SCALE]?.takeIf { it in Settings.TEXT_SCALES } ?: first.textScale,
        tabs = this[TABS] ?: first.tabs,
        maxTabs = this[MAX_TABS]?.coerceIn(Settings.MAX_TABS) ?: first.maxTabs,
        recordMic = this[RECORD_MIC] ?: first.recordMic,
        recordDevice = this[RECORD_DEVICE] ?: first.recordDevice,
        recordAsked = this[RECORD_ASKED] == installedAt,
        storageAsked = this[STORAGE_ASKED] == installedAt,
        lastFolder = this[LAST_FOLDER] ?: first.lastFolder,
        filesByDate = this[FILES_BY_DATE] ?: first.filesByDate,
        updateCheck = this[UPDATE_CHECK] ?: first.updateCheck,
        updateCheckedAt = this[UPDATE_CHECKED_AT] ?: first.updateCheckedAt,
        note =
            NoteStyle(
                kind = NoteKind.entries.firstOrNull { it.name == this[NOTE_KIND] } ?: first.note.kind,
                wide = this[NOTE_WIDE] ?: first.note.wide,
                mondayFirst = this[NOTE_MONDAY_FIRST] ?: first.note.mondayFirst,
                size = NoteSize.entries.firstOrNull { it.name == this[NOTE_SIZE] } ?: first.note.size,
            ),
    )
}

private fun Preferences.toBar(
    keys: BarKeys,
    first: BarPlace,
) = BarPlace(
    edge = BarEdge.entries.firstOrNull { it.name == this[keys.edge] } ?: first.edge,
    x = this[keys.x] ?: first.x,
    y = this[keys.y] ?: first.y,
)

internal fun Preferences.toPresets(): ToolPresets {
    val first = ToolPresets()
    return ToolPresets(
        penColors = colors(PEN_COLORS) ?: first.penColors,
        markerColors = colors(MARKER_COLORS) ?: first.markerColors,
        penWidths = widths(PEN_WIDTHS) ?: first.penWidths,
        markerWidths = widths(MARKER_WIDTHS) ?: first.markerWidths,
        eraserWidths = widths(ERASER_WIDTHS) ?: first.eraserWidths,
        fadingWidths = widths(FADING_WIDTHS) ?: first.fadingWidths,
    )
}

private fun Preferences.colors(key: Preferences.Key<String>) =
    this[key]?.split(',')?.mapNotNull { it.toIntOrNull(16) }?.takeIf { it.size in 1..ToolPresets.MAX_COLORS }

private fun Preferences.widths(key: Preferences.Key<String>) =
    this[key]?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == WIDTH_COUNT }

/** 저장한 적이 없는 동작은 처음 키를 씀. 다른 동작에 이미 준 키는 뺌 */
private fun Preferences.toShortcuts(): Shortcuts {
    val saved =
        ShortcutAction.entries.associateWith { action ->
            this[action.preference]?.split(',')?.mapNotNull { it.toIntOrNull() }
        }
    val taken = saved.values.filterNotNull().flatten()
    return Shortcuts(saved.mapValues { (action, keys) -> keys ?: action.first.filter { it !in taken } })
}

/** [old]와 달라진 값만 적음. 바꾸지 않은 값은 적지 않아 앱의 처음 값을 계속 따름 */
internal fun MutablePreferences.put(
    old: Settings,
    new: Settings,
    installedAt: Long,
) {
    fun <T, S> put(
        key: Preferences.Key<S>,
        value: Settings.() -> T,
        text: (T) -> S,
    ) {
        if (old.value() != new.value()) this[key] = text(new.value())
    }
    put(LOOK, { look }) { it.name }
    for ((look, keys) in BARS) {
        put(keys.edge, { bars.getValue(look).edge }) { it.name }
        put(keys.x, { bars.getValue(look).x }) { it }
        put(keys.y, { bars.getValue(look).y }) { it }
    }
    put(LAYOUT, { layout }) { it.name }
    put(READ_THEME, { readTheme }) { it.name }
    put(FINGER_DRAWS, { fingerDraws }) { it }
    put(SIDE_BUTTON, { sideButton }) { it }
    put(REMEMBER_TOOLS, { rememberTools }) { it }
    put(FADE_SECONDS, { fadeSeconds }) { it }
    put(DRAFTS, { drafts }) { it }
    put(BODY_WIDTH, { bodyWidth }) { it.name }
    put(TEXT_SCALE, { textScale }) { it }
    put(TABS, { tabs }) { it }
    put(MAX_TABS, { maxTabs }) { it }
    put(RECORD_MIC, { recordMic }) { it }
    put(RECORD_DEVICE, { recordDevice }) { it }
    put(RECORD_ASKED, { recordAsked }) { if (it) installedAt else NOT_ASKED }
    put(STORAGE_ASKED, { storageAsked }) { if (it) installedAt else NOT_ASKED }
    put(LAST_FOLDER, { lastFolder }) { it }
    put(FILES_BY_DATE, { filesByDate }) { it }
    put(UPDATE_CHECK, { updateCheck }) { it }
    put(UPDATE_CHECKED_AT, { updateCheckedAt }) { it }
    put(NOTE_KIND, { note.kind }) { it.name }
    put(NOTE_WIDE, { note.wide }) { it }
    put(NOTE_MONDAY_FIRST, { note.mondayFirst }) { it }
    put(NOTE_SIZE, { note.size }) { it.name }
    put(PEN_COLORS, { presets.penColors }, ::colorText)
    put(MARKER_COLORS, { presets.markerColors }, ::colorText)
    put(PEN_WIDTHS, { presets.penWidths }) { it.joinToString(",") }
    put(MARKER_WIDTHS, { presets.markerWidths }) { it.joinToString(",") }
    put(ERASER_WIDTHS, { presets.eraserWidths }) { it.joinToString(",") }
    put(FADING_WIDTHS, { presets.fadingWidths }) { it.joinToString(",") }
    for (action in ShortcutAction.entries) put(action.preference, { shortcuts.of(action) }) { it.joinToString(",") }
}

private fun colorText(colors: List<Int>) = colors.joinToString(",") { "%06X".format(it) }

private const val NOT_ASKED = -1L

/** 굵기 프리셋의 수 */
private const val WIDTH_COUNT = 4
