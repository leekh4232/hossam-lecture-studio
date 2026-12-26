package kr.hossam.lecturestudio.android.core.data.recent

import android.graphics.Bitmap
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * 최근 카드 위 작은 그림(ARCHITECTURE 「Home(S1~S3)」). 문서를 닫을 때 쓰고 첫 화면이 읽음.
 * 앱 캐시 폴더에 문서 URI마다 PNG 하나를 둠. 시스템이 캐시를 비우면 빈 종이로 보임.
 * 쓰거나 지운 뒤에는 최근 목록(Room)을 바꿔 첫 화면이 다시 읽게 함(닫을 때 읽던 자리 쓰기, 목록에서 빼기)
 */
class Thumbnails(
    private val dir: File,
) {
    fun fileFor(uri: String): File = File(dir, MessageDigest.getInstance("SHA-256").digest(uri.toByteArray()).toHexString() + ".png")

    /** IO 스레드에서 부름. 다 쓴 뒤 이름을 바꿔 읽는 쪽이 반쯤 쓴 파일을 보지 않게 함. 쓰지 못하면 앞서 둔 그림을 그대로 둠 */
    fun write(
        uri: String,
        bitmap: Bitmap,
    ) {
        dir.mkdirs()
        val target = fileFor(uri)
        val partial = File(dir, target.name + ".part")
        val written =
            try {
                partial.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } catch (_: IOException) {
                false
            }
        if (written) partial.renameTo(target) else partial.delete()
    }

    fun delete(uri: String) {
        fileFor(uri).delete()
    }
}
