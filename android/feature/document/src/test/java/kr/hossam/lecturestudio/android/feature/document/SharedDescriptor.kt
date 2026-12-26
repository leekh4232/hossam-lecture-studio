package kr.hossam.lecturestudio.android.feature.document

import android.os.ParcelFileDescriptor
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowParcelFileDescriptor
import java.io.File

/** Robolectric의 `dup`은 같은 경로를 새로 열어 지워지거나 바꿔 끼운 파일을 잃음. 기기처럼 열어 둔 그 파일을 이어 씀 */
@Implements(ParcelFileDescriptor::class)
class SharedDescriptor : ShadowParcelFileDescriptor() {
    @RealObject
    private lateinit var real: ParcelFileDescriptor

    @Implementation
    override fun dup(): ParcelFileDescriptor = ParcelFileDescriptor.open(File("/dev/fd/${real.fd}"), ParcelFileDescriptor.MODE_READ_ONLY)
}
