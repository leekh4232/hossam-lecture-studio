package kr.hossam.lecturestudio.android.feature.record

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.IBinder
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.ui.R

/** 수업을 저장하는 동안 다른 앱으로 나가거나 화면이 꺼져도 녹음하게 하는 서비스와 그 알림. 하는 일은 모두 [ClassKeeper]에 있음 */
class ClassService : Service() {
    private val keeper get() = (application as ClassKeeperOwner).classKeeper
    private val manager get() = getSystemService(NotificationManager::class.java)
    private val scope = MainScope()
    private var watching: Job? = null

    // 마지막 알림의 글. 시간은 알림이 스스로 셈
    private var shown: Int? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL, getString(R.string.class_title), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(LOST_CHANNEL, getString(R.string.class_lost_title), NotificationManager.IMPORTANCE_HIGH),
            ),
        )
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            START -> {
                try {
                    startForeground(NOTIFICATION, notification(CHANNEL, R.string.class_starting).build())
                } catch (_: SecurityException) {
                    // 그 사이에 마이크 권한을 거둠. 마이크를 열지 못해 시작하지 않음
                } catch (_: IllegalStateException) {
                    // 그 사이에 앱이 뒤로 감. 뒤에서는 마이크가 막히고, 그러면 저절로 멈춤
                }
                watch()
            }
            PAUSE -> keeper.togglePause()
            FINISH -> keeper.end()
        }
        // 「끝내기」가 수업이 끝난 뒤에 와서 서비스가 새로 떴음
        if (watching == null) stopSelf()
        return START_NOT_STICKY
    }

    private fun watch() {
        if (watching != null) return
        watching =
            scope.launch {
                keeper.state.collect { state ->
                    when (state) {
                        ClassState.Idle, is ClassState.Told -> stopSelf()
                        ClassState.Starting -> Unit
                        is ClassState.Keeping -> show(state)
                        ClassState.Finishing -> show(R.string.class_finishing) { it }
                    }
                }
            }
    }

    private fun show(state: ClassState.Keeping) =
        when {
            state.paused && state.notice != null ->
                show(R.string.class_lost, LOST_CHANNEL) { it.addAction(R.drawable.ic_record, R.string.class_resume, PAUSE).addFinish() }
            state.paused -> show(R.string.class_paused) { it.addAction(R.drawable.ic_record, R.string.class_resume, PAUSE).addFinish() }
            else ->
                show(R.string.class_running) {
                    it
                        .setShowWhen(true)
                        .setUsesChronometer(true)
                        .setWhen(System.currentTimeMillis() - state.seconds * 1_000)
                        .addAction(R.drawable.ic_pause, R.string.class_pause, PAUSE)
                        .addFinish()
                }
        }

    private fun show(
        text: Int,
        channel: String = CHANNEL,
        more: (Notification.Builder) -> Notification.Builder,
    ) {
        if (shown == text) return
        shown = text
        manager.notify(NOTIFICATION, more(notification(channel, text)).build())
    }

    private fun notification(
        channel: String,
        text: Int,
    ): Notification.Builder {
        val open = packageManager.getLaunchIntentForPackage(packageName)
        return Notification
            .Builder(this, channel)
            .setSmallIcon(R.drawable.ic_record)
            .setContentTitle(getString(R.string.class_title))
            .setContentText(getString(text))
            .setStyle(Notification.BigTextStyle().bigText(getString(text)))
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(open?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) })
    }

    private fun Notification.Builder.addAction(
        icon: Int,
        label: Int,
        action: String,
    ): Notification.Builder {
        val intent = Intent(this@ClassService, ClassService::class.java).setAction(action)
        val pending = PendingIntent.getService(this@ClassService, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return addAction(Notification.Action.Builder(Icon.createWithResource(this@ClassService, icon), getString(label), pending).build())
    }

    private fun Notification.Builder.addFinish() = addAction(R.drawable.ic_stop, R.string.class_finish, FINISH)

    override fun onTaskRemoved(rootIntent: Intent?) = keeper.end()

    override fun onDestroy() = scope.cancel()

    internal companion object {
        private const val CHANNEL = "class"
        private const val LOST_CHANNEL = "class_lost"
        private const val NOTIFICATION = 3
        private const val START = "start"
        private const val PAUSE = "pause"
        private const val FINISH = "finish"

        fun start(context: Context): Intent = Intent(context, ClassService::class.java).setAction(START)
    }
}
