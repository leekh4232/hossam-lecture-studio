package kr.hossam.lecturestudio.android.engine.lesson

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.ui.R

/** 영상을 만드는 동안 앱이 뒤로 가도 끊기지 않게 붙드는 서비스와 그 알림. 하는 일은 모두 [VideoMaker]에 있음 */
class MakeService : Service() {
    private val maker get() = (application as VideoMakerOwner).videoMaker
    private val notifications get() = getSystemService(NotificationManager::class.java)
    private val scope = MainScope()
    private var watching: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.make_title), NotificationManager.IMPORTANCE_LOW),
        )
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == CANCEL) {
            maker.cancel()
            // 끝난 뒤에 눌러 서비스가 새로 떴음
            if (watching == null) stopSelf()
            return START_NOT_STICKY
        }
        val type =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
        notifications.cancel(ENDED)
        startForeground(MAKING, making(getString(R.string.make_checking), percent = null), type)
        if (watching == null) watching = scope.launch { maker.state.collect { show(it) } }
        return START_NOT_STICKY
    }

    private suspend fun show(state: MakeState) {
        when (state) {
            is MakeState.Making -> {
                val percent = state.percent ?: return
                notifications.notify(MAKING, making(getString(R.string.make_progress, state.title, percent, state.scenesLeft), percent))
                // 너무 자주 고치면 시스템이 알림을 버림. 그사이의 것은 건너뜀
                delay(UPDATE_MS)
            }
            is MakeState.Done -> end(R.string.make_done, state.name)
            is MakeState.Failed -> end(R.string.make_failed, state.reason)
            MakeState.Cancelled, MakeState.Idle -> stopSelf()
        }
    }

    /** 다른 앱에 가 있어도 끝난 것을 알게 함 */
    private fun end(
        title: Int,
        text: String,
    ) {
        notifications.notify(ENDED, notification(title, text).setAutoCancel(true).build())
        stopSelf()
    }

    private fun making(
        text: String,
        percent: Int?,
    ): Notification {
        val cancel = Intent(this, MakeService::class.java).setAction(CANCEL)
        val pending = PendingIntent.getService(this, 0, cancel, PendingIntent.FLAG_IMMUTABLE)
        val icon = Icon.createWithResource(this, R.drawable.ic_close)
        return notification(R.string.make_running, text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent ?: 0, percent == null)
            .addAction(Notification.Action.Builder(icon, getString(R.string.action_cancel), pending).build())
            .build()
    }

    private fun notification(
        title: Int,
        text: String,
    ): Notification.Builder {
        val open = packageManager.getLaunchIntentForPackage(packageName)
        return Notification
            .Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_record)
            .setContentTitle(getString(title))
            .setContentText(text)
            .setShowWhen(false)
            .setContentIntent(open?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) })
    }

    /** 안드로이드 15부터 하루에 이어 할 수 있는 시간이 정해져 있음 */
    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        val reason = getString(R.string.make_timeout)
        maker.stop(reason)
        // 만들기가 다 멈추기를 기다리면 서비스가 먼저 사라져 알리지 못함
        end(R.string.make_failed, reason)
    }

    override fun onDestroy() = scope.cancel()

    internal companion object {
        private const val CHANNEL = "make"
        private const val MAKING = 2
        private const val ENDED = 3
        private const val CANCEL = "cancel"
        private const val UPDATE_MS = 500L

        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, MakeService::class.java))
            } catch (_: IllegalStateException) {
                // 누르자마자 앱이 뒤로 갔음. 앱이 살아 있는 동안은 서비스 없이도 만듦
            }
        }

        /** 끝난 것을 앱에서 보았으므로 알림을 거둠 */
        fun clear(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ENDED)
    }
}
