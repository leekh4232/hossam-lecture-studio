package kr.hossam.lecturestudio.android

/** 목적지(ARCHITECTURE 「목적지」) */
sealed interface Destination {
    data object Home : Destination

    /** 열린 문서. 어느 문서를 보일지는 [OpenTabs.shown]이 정함 */
    data object Document : Destination

    /** 폴더 트리로 파일 열기. 첫 화면이나 문서 위에 열고, 파일을 고르면 닫힘 */
    data object Explorer : Destination

    /** 첫 화면이나 문서 위에 열고, 뒤로 가면 그 화면이 그대로 있음 */
    data object Settings : Destination

    /** 「불편한 점 보내기」. 설정이나 문서 위에 엶 */
    data object Feedback : Destination
}

/** 문서를 보여 줌. 뒤로 가기 묶음은 늘 「첫 화면, 문서」로 두어 뒤로 가면 첫 화면. 그 위에 열린 화면은 닫음 */
fun MutableList<Destination>.showDocument() {
    removeAll { it != Destination.Home && it != Destination.Document }
    if (isEmpty()) add(Destination.Home)
    if (Destination.Document !in this) add(Destination.Document)
}

fun MutableList<Destination>.showSettings() {
    if (lastOrNull() != Destination.Settings) add(Destination.Settings)
}

fun MutableList<Destination>.showExplorer() {
    if (lastOrNull() != Destination.Explorer) add(Destination.Explorer)
}

fun MutableList<Destination>.showFeedback() {
    if (lastOrNull() != Destination.Feedback) add(Destination.Feedback)
}

/** 프로세스가 죽어도 뒤로 가기 묶음을 되살리려고 글자로 바꿈 */
fun Destination.encode(): String =
    when (this) {
        Destination.Home -> HOME
        Destination.Document -> DOCUMENT
        Destination.Settings -> SETTINGS
        Destination.Explorer -> EXPLORER
        Destination.Feedback -> FEEDBACK
    }

fun decodeDestination(text: String): Destination? =
    when (text) {
        HOME -> Destination.Home
        DOCUMENT -> Destination.Document
        SETTINGS -> Destination.Settings
        EXPLORER -> Destination.Explorer
        FEEDBACK -> Destination.Feedback
        else -> null
    }

private const val HOME = "home"
private const val SETTINGS = "settings"
private const val EXPLORER = "explorer"
private const val FEEDBACK = "feedback"
private const val DOCUMENT = "document"
