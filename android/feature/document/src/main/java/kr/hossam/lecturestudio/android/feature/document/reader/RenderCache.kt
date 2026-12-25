package kr.hossam.lecturestudio.android.feature.document.reader

import android.content.ComponentCallbacks2

/** 캐시에 든 쪽 그림 하나. [level]은 폭 맞춤 대비 배율 */
internal sealed interface RenderKey {
    val page: Int
    val level: Float

    /** 쪽 전체 바탕 그림 */
    data class Base(
        override val page: Int,
        override val level: Float,
    ) : RenderKey

    /** 512×512 타일 */
    data class Tile(
        override val page: Int,
        override val level: Float,
        val column: Int,
        val row: Int,
    ) : RenderKey
}

/**
 * 바이트 수로 상한을 두는 LRU(ARCHITECTURE 「캐시와 메모리 상한」). 넘으면 오래 안 쓴 것부터 버리고 [onEvict]로 넘김.
 * [protect]한 것은 상한을 넘어도 버리지 않음. 쪽 판은 [RenderKey], 작은 쪽은 쪽 번호를 열쇠로 씀. 메인 스레드에서만 씀
 */
internal class RenderCache<K : Any, V : Any>(
    private val maxBytes: Long,
    private val sizeOf: (V) -> Long,
    private val onEvict: (V) -> Unit,
) {
    // 읽은 차례로 늘어섬: 맨 앞이 가장 오래 안 쓴 것
    private val entries = LinkedHashMap<K, V>(64, 0.75f, true)

    private var kept: Set<K> = emptySet()

    var bytes = 0L
        private set

    val keys: Set<K> get() = entries.keys

    operator fun get(key: K): V? = entries[key]

    operator fun contains(key: K) = key in entries

    /** 넣은 것 자신은 상한을 넘어도 버리지 않음. 바로 버리면 같은 그림을 끝없이 다시 그리게 됨 */
    fun put(
        key: K,
        value: V,
    ) {
        entries.put(key, value)?.let(::forget)
        bytes += sizeOf(value)
        evict(newest = key)
    }

    /** 지금 필요한 것을 [keys]로 바꿈. 필요한 것끼리 서로 밀어내 끝없이 다시 그리는 일을 막음 */
    fun protect(keys: Set<K>) {
        kept = keys
        evict()
    }

    private fun evict(newest: K? = null) {
        val oldest = entries.entries.iterator()
        while (bytes > maxBytes && oldest.hasNext()) {
            val entry = oldest.next()
            if (entry.key == newest || entry.key in kept) continue
            oldest.remove()
            forget(entry.value)
        }
    }

    fun removeIf(predicate: (K) -> Boolean) {
        val all = entries.entries.iterator()
        while (all.hasNext()) {
            val entry = all.next()
            if (predicate(entry.key)) {
                all.remove()
                forget(entry.value)
            }
        }
    }

    private fun forget(value: V) {
        bytes -= sizeOf(value)
        onEvict(value)
    }
}

/**
 * `onTrimMemory` 단계별로 버림: [ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW] 이상이면 [visible] 밖 바탕 그림,
 * [ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN] 이상이면 타일 전부
 */
internal fun RenderCache<RenderKey, *>.trimMemory(
    level: Int,
    visible: IntRange,
) {
    val dropTiles = level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
    val dropHiddenBases = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
    removeIf { (dropTiles && it is RenderKey.Tile) || (dropHiddenBases && it is RenderKey.Base && it.page !in visible) }
}
