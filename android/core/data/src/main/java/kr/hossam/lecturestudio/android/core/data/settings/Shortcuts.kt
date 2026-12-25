package kr.hossam.lecturestudio.android.core.data.settings

import android.view.KeyEvent

/** 블루투스 자판의 단축키로 하는 일. [key]는 설정에 남으므로 바꾸지 않음. [first]는 처음 키([KeyEvent]의 키 번호)이고 PC판과 같음 */
enum class ShortcutAction(
    internal val key: String,
    internal vararg val first: Int,
) {
    PEN("pen", KeyEvent.KEYCODE_P),
    MARKER("marker", KeyEvent.KEYCODE_H),
    ERASER("eraser", KeyEvent.KEYCODE_D),
    CLEAR("clear", KeyEvent.KEYCODE_C),
    TEXT("text", KeyEvent.KEYCODE_T),

    /** 고른 것을 놓거나 「보기」로 감. 발표 모드에서는 끝냄 */
    VIEW("view", KeyEvent.KEYCODE_ESCAPE),
    NEXT("next", KeyEvent.KEYCODE_RIGHT_BRACKET, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PAGE_DOWN),
    PREVIOUS("prev", KeyEvent.KEYCODE_LEFT_BRACKET, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_PAGE_UP),
    PRESENT("present", KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_F4),

    /** 지워지는 펜과 빈 칠판 쪽은 발표 모드에서만 함 */
    FADING("fade", KeyEvent.KEYCODE_L),
    BOARD("board", KeyEvent.KEYCODE_W),
    BLANK("blank", KeyEvent.KEYCODE_INSERT),

    /** 녹화를 시작하거나 끝냄 */
    RECORD("record", KeyEvent.KEYCODE_R),
    RECORD_PAUSE("recordPause", KeyEvent.KEYCODE_K),
    COLOR_1("color1", KeyEvent.KEYCODE_1),
    COLOR_2("color2", KeyEvent.KEYCODE_2),
    COLOR_3("color3", KeyEvent.KEYCODE_3),
    COLOR_4("color4", KeyEvent.KEYCODE_4),
    COLOR_5("color5", KeyEvent.KEYCODE_5),
    COLOR_6("color6", KeyEvent.KEYCODE_6),
    COLOR_7("color7", KeyEvent.KEYCODE_7),
    COLOR_8("color8", KeyEvent.KEYCODE_8),
    COLOR_9("color9", KeyEvent.KEYCODE_9),
    COLOR_10("color10", KeyEvent.KEYCODE_0),
    ;

    /** 고를 색의 자리. 색을 고르는 키가 아니면 음수 */
    val color get() = ordinal - COLOR_1.ordinal
}

/** 동작마다의 키. 키가 없는 동작은 빈 목록이고, 한 키는 한 동작에만 있음 */
data class Shortcuts(
    val keys: Map<ShortcutAction, List<Int>> = ShortcutAction.entries.associateWith { it.first.toList() },
) {
    fun of(action: ShortcutAction): List<Int> = keys[action].orEmpty()

    fun actionOf(keyCode: Int): ShortcutAction? = keys.entries.firstOrNull { keyCode in it.value }?.key

    fun with(
        action: ShortcutAction,
        codes: List<Int>,
    ) = Shortcuts(keys + (action to codes))
}

/** 단축키로 쓸 수 있는 키의 이름: 글자, 숫자, Esc, 대괄호, 화살표, Page Up·Down, Insert, F4. 그 밖의 키면 null */
fun shortcutName(keyCode: Int): String? =
    when (keyCode) {
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> ('A' + (keyCode - KeyEvent.KEYCODE_A)).toString()
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> (keyCode - KeyEvent.KEYCODE_0).toString()
        KeyEvent.KEYCODE_ESCAPE -> "Esc"
        KeyEvent.KEYCODE_LEFT_BRACKET -> "["
        KeyEvent.KEYCODE_RIGHT_BRACKET -> "]"
        KeyEvent.KEYCODE_DPAD_UP -> "↑"
        KeyEvent.KEYCODE_DPAD_DOWN -> "↓"
        KeyEvent.KEYCODE_DPAD_LEFT -> "←"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "→"
        KeyEvent.KEYCODE_PAGE_UP -> "Page Up"
        KeyEvent.KEYCODE_PAGE_DOWN -> "Page Down"
        KeyEvent.KEYCODE_INSERT -> "Insert"
        KeyEvent.KEYCODE_F4 -> "F4"
        else -> null
    }
