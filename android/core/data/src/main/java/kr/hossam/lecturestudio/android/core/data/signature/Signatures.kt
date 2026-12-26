package kr.hossam.lecturestudio.android.core.data.signature

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kr.hossam.lecturestudio.android.core.data.Kept
import kr.hossam.lecturestudio.android.core.data.keepReading
import kr.hossam.lecturestudio.android.core.data.recorded
import kr.hossam.lecturestudio.android.core.model.InkMath
import kr.hossam.lecturestudio.android.core.model.Pt

/** 한 번 써 두고 아무 문서에나 넣는 서명. 앱 안에만 두고 백업에도 넣지 않음 */
class Signatures(
    private val dao: SignatureDao,
) {
    /** 새것부터 */
    val all: Flow<List<Signature>> =
        dao
            .observe()
            .map { rows ->
                rows.map { Signature(it.id, Json.decodeFromString<List<List<Pt>>>(it.strokes), it.width, it.height) }
            }.keepReading()

    /** 적어 두지 못해도 이번에 쓸 서명은 돌려줌 */
    suspend fun save(lines: List<List<Pt>>): Signature {
        val box = InkMath.bounds(lines.flatten())
        val moved = lines.map { line -> line.map { Pt(it.x - box.left, it.y - box.top) } }
        // 점 하나나 곧은 선 하나인 서명도 크기가 있게 함
        val width = box.width.coerceAtLeast(1f)
        val height = box.height.coerceAtLeast(1f)
        val row = SignatureRow(strokes = Json.encodeToString(moved), width = width, height = height, savedAt = System.currentTimeMillis())
        return Signature(recorded(0) { dao.add(row) }, moved, width, height)
    }

    suspend fun delete(id: Long) = recorded(Unit) { dao.delete(id) }

    suspend fun deleteAll() = recorded(Unit) { dao.deleteAll() }

    suspend fun kept(): Kept = recorded(Kept(0, 0)) { dao.kept() }
}
