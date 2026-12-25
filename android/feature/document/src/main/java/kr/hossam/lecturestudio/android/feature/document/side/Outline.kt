package kr.hossam.lecturestudio.android.feature.document.side

import kr.hossam.lecturestudio.android.engine.api.OutlineItem

/** [page]가 든 장의 자리. 첫 장보다 앞이면 -1 */
internal fun List<OutlineItem>.indexAt(page: Int): Int = indexOfLast { item -> item.page?.let { it <= page } == true }
