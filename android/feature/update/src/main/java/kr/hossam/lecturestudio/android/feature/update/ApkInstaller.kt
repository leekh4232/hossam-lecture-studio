package kr.hossam.lecturestudio.android.feature.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.os.Build
import java.io.File

/** 받은 APK를 살펴보고 시스템 설치(PackageInstaller)에 넘김 */
internal class ApkInstaller(
    private val context: Context,
) {
    private val packages = context.packageManager
    private val installer = packages.packageInstaller

    /** 「알 수 없는 앱 설치」를 허락받았는지 */
    val allowed get() = packages.canRequestPackageInstalls()

    /** 이 앱의 새 판인지: 앱 ID와 서명이 같고 versionCode가 높음 */
    fun isUpdate(apk: File): Boolean {
        // GET_SIGNATURES가 없으면 옛 안드로이드가 파일의 서명을 읽지 않음
        @Suppress("DEPRECATION")
        val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        val next = packages.getPackageArchiveInfo(apk.path, flags) ?: return false
        val now = packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signers = next.signers()
        return next.packageName == now.packageName &&
            next.longVersionCode > now.longVersionCode &&
            signers.isNotEmpty() &&
            signers == now.signers()
    }

    private fun PackageInfo.signers() =
        signingInfo
            ?.apkContentsSigners
            .orEmpty()
            .map { it.toCharsString() }
            .toSet()

    /** [apk]를 담은 세션의 번호. 담다가 멈추면 세션을 버림 */
    fun prepare(apk: File): Int {
        // 담은 뒤 넘기기 전에 그만둔 세션
        installer.mySessions.forEach { abandon(it.sessionId) }
        val params = SessionParams(SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        val id = installer.createSession(params)
        var written = false
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { to ->
                    apk.inputStream().use { it.copyTo(to) }
                    session.fsync(to)
                }
            }
            written = true
        } finally {
            if (!written) abandon(id)
        }
        return id
    }

    /** 결과와 시스템 설치 창은 [InstallReceiver]로 옴 */
    fun commit(id: Int) {
        val result = Intent(context, InstallReceiver::class.java)
        // 시스템이 결과를 채워 보내므로 바꿀 수 있어야 함
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pending = PendingIntent.getBroadcast(context, id, result, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
        installer.openSession(id).use { it.commit(pending.intentSender) }
    }

    fun abandon(id: Int) {
        try {
            installer.abandonSession(id)
        } catch (_: SecurityException) {
            // 이미 끝난 세션
        }
    }
}

/** [InstallReceiver]가 결과를 넘길 곳. Application이 구현함 */
interface UpdaterOwner {
    val updater: Updater
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        (context.applicationContext as UpdaterOwner).updater.onInstall(id, status, intent.confirmation())
    }

    private fun Intent.confirmation(): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(Intent.EXTRA_INTENT)
        }
}
