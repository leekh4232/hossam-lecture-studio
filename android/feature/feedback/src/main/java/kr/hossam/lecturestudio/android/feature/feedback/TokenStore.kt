package kr.hossam.lecturestudio.android.feature.feedback

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 로그인 정보를 보관하는 곳. 시험에서는 메모리 대역으로 바꿈 */
internal interface TokenStore {
    /** 없거나 읽을 수 없으면 null */
    fun load(): String?

    /** 보관하지 못했으면 거짓 */
    fun save(text: String): Boolean

    /** 지우지 못했으면 거짓 */
    fun delete(): Boolean
}

/**
 * Android Keystore의 내보낼 수 없는 키로 암호화해 [file]에 둠. 키를 쓸 수 없으면 아무것도 쓰지 않음.
 * [file]은 백업과 기기 이전에서 빠지는 폴더(`noBackupFilesDir`)에 두어야 함
 */
internal class KeystoreTokens(
    private val file: File,
) : TokenStore {
    override fun load(): String? {
        if (!file.exists()) return null
        val text =
            guarded {
                val bytes = file.readBytes()
                val cipher = Cipher.getInstance(CIPHER)
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
                cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
            }
        // 풀 수 없는 것은 버리고 키도 새로 만들게 함
        if (text == null) {
            delete()
            guarded { keyStore().deleteEntry(ALIAS) }
        }
        return text
    }

    override fun save(text: String): Boolean =
        guarded {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val sealed = cipher.doFinal(text.toByteArray())
            file.replaceWith(cipher.iv + sealed)
        } != null

    override fun delete(): Boolean = file.delete() || !file.exists()

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun key(): SecretKey {
        (keyStore().getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec =
            KeyGenParameterSpec
                .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }

    /** Keystore나 파일을 쓸 수 없으면 null */
    private fun <T> guarded(block: () -> T): T? =
        try {
            block()
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: ProviderException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            // 잘린 파일
            null
        }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "feedback"
        const val CIPHER = "AES/GCM/NoPadding"
        const val KEY_BITS = 256
        const val TAG_BITS = 128
        const val IV_BYTES = 12
    }
}

/** 쓰다가 꺼져도 반쪽 파일이 남지 않게 다 쓴 뒤 이름을 바꿈 */
internal fun File.replaceWith(bytes: ByteArray) {
    parentFile?.mkdirs()
    val part = File("$path.part")
    part.writeBytes(bytes)
    if (!part.renameTo(this)) throw IOException()
}
