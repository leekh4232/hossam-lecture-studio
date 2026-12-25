package kr.hossam.lecturestudio.android.core.model

/** 화면 모양. 단추의 자리와 꾸밈만 다르고 상태와 기능은 같음. 이름은 설정에 저장되므로 바꾸지 않음 */
enum class Look {
    /** 한 줄 정리: 탭과 도구를 위 한 줄에 모음 */
    LINE,

    /** 무대: 문서가 화면 전체를 쓰고 도구는 겹쳐 뜸 */
    STAGE,

    /** 필통: 도구를 필통에서 집어 씀 */
    CASE,
    ;

    /** 도구 막대를 옮기기 전의 자리. 한 줄 정리의 위는 문서에 겹치지 않고 위의 줄에 들어감 */
    val firstBar get() = BarPlace(if (this == LINE) BarEdge.TOP else BarEdge.BOTTOM)
}
