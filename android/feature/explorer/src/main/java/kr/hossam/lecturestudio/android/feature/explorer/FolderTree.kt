package kr.hossam.lecturestudio.android.feature.explorer

import java.io.File

/** 트리의 뿌리. [label]은 볼륨의 이름이고, 자주 쓰는 곳은 이름이 정해져 있어 null */
internal data class Place(
    val kind: PlaceKind,
    val folder: File,
    val label: String? = null,
)

internal enum class PlaceKind { DOWNLOADS, DOCUMENTS, VOLUME }

/** 트리의 폴더 하나. 다운로드 폴더처럼 뿌리이면서 내장 저장공간 안에도 있는 폴더가 있어 어느 뿌리 아래인지 함께 가짐 */
internal data class Node(
    val place: Place,
    val folder: File,
)

/** 화면에 보일 트리 한 줄. [expandable]은 아직 읽지 않았거나 안에 폴더가 있음 */
internal data class TreeRow(
    val node: Node,
    val depth: Int,
    val expanded: Boolean,
    val expandable: Boolean,
)

/** 펼친 폴더만 따라가 위에서 아래로 늘어놓음. [children]은 읽어 둔 폴더의 하위 폴더 */
internal fun treeRows(
    places: List<Place>,
    expanded: Set<Node>,
    children: Map<File, List<File>>,
): List<TreeRow> =
    buildList {
        fun add(
            node: Node,
            depth: Int,
        ) {
            val inside = children[node.folder]
            val open = node in expanded
            add(TreeRow(node, depth, open, expandable = inside == null || inside.isNotEmpty()))
            if (open) inside?.forEach { add(Node(node.place, it), depth + 1) }
        }
        places.forEach { add(Node(it, it.folder), depth = 0) }
    }

/** [folder]를 트리의 어디에 보일지. 지금 보던 뿌리 [now] 안이면 그대로 두고, 아니면 먼저 나오는 뿌리. 어느 뿌리에도 없으면 null */
internal fun nodeFor(
    folder: File,
    places: List<Place>,
    now: Place?,
): Node? {
    val place = (listOfNotNull(now?.takeIf { it in places }) + places).firstOrNull { folder.startsWith(it.folder) }
    return place?.let { Node(it, folder) }
}

/** 뿌리부터 [node]의 바로 위 폴더까지. 이 폴더들을 펼치면 [node]가 보임 */
internal fun ancestors(node: Node): List<Node> = trail(node.folder, node.place.folder).dropLast(1).map { Node(node.place, it) }

/** [top]부터 [folder]까지의 폴더. 위쪽 자리 줄에도 보임 */
internal fun trail(
    folder: File,
    top: File,
): List<File> = generateSequence(folder) { it.parentFile }.takeWhile { it.startsWith(top) }.toList().asReversed()
