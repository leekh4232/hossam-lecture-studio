package kr.hossam.lecturestudio.android.core.ui

import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.dp

/** 손가락이 화면 가장자리에 닿았는지. 가장자리에서 미는 손짓은 시스템이 가로채 갈 수 있어 닿을 때 바로 봄 */
fun PointerInputScope.isFingerOnEdge(down: PointerInputChange): Boolean {
    val edge = EDGE.toPx()
    val at = down.position
    val inside = at.x in edge..size.width - edge && at.y in edge..size.height - edge
    return down.type == PointerType.Touch && !inside
}

private val EDGE = 24.dp
