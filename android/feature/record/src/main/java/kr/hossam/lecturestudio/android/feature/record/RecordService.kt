package kr.hossam.lecturestudio.android.feature.record

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.ui.R

/** 녹화하는 동안 앱을 앞쪽에 붙들어 두는 서비스와 그 알림. 하는 일은 모두 [ScreenRecorder]에 있음 */
class RecordService : Service() {
    private val recorder get() = (application as RecorderOwner).recorder
    private val scope = MainScope()
    private var watching: Job? = null

    // 마지막 알림의 글. 시간은 알림이 스스로 셈
    private var shown: Int? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        val channel = NotificationChannel(CHANNEL, getString(R.string.record_title), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** 녹화가 끝나면 서비스도 끝냄. 앞쪽으로 올리기 전에 끝내면 앱이 꺼지므로 그 뒤에 부름 */
    private fun watch() {
        if (watching != null) return
        watching =
            scope.launch {
                recorder.state.collect { state ->
                    when (state) {
                        RecordState.Idle, is RecordState.Done -> stopSelf()
                        is RecordState.Recording -> show(state)
                        else -> Unit
                    }
                }
            }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            START -> start(intent)
            FINISH -> recorder.finish()
        }
        // 「끝」이 녹화가 끝난 뒤에 와서 서비스가 새로 떴음
        if (watching == null) stopSelf()
        return START_NOT_STICKY
    }

    private fun start(intent: Intent) {
        // 기기 소리도 마이크 권한으로 받으므로 소리가 있으면 마이크 종류를 더함
        val mic = intent.getBooleanExtra(SOUND, false) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        try {
            startForeground(NOTIFICATION, notification(getString(R.string.record_preparing)).build(), type)
            val manager = getSystemService(MediaProjectionManager::class.java)
            val projection = intent.projection()?.let { manager.getMediaProjection(intent.getIntExtra(CODE, 0), it) }
            if (projection == null) recorder.fail() else recorder.start(projection)
        } catch (_: SecurityException) {
            recorder.fail()
        } catch (_: IllegalStateException) {
            recorder.fail()
        }
        watch()
    }

    private fun show(state: RecordState.Recording) {
        val text =
            when {
                state.paused -> R.string.record_paused
                state.away -> R.string.record_away
                else -> R.string.record_running
            }
        if (shown == text) return
        shown = text
        val notification = notification(getString(text))
        if (text == R.string.record_running) {
            notification
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setWhen(System.currentTimeMillis() - state.seconds * 1_000)
        }
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification.build())
    }

    private fun notification(text: String): Notification.Builder {
        val end = Intent(this, RecordService::class.java).setAction(FINISH)
        val finish = PendingIntent.getService(this, 0, end, PendingIntent.FLAG_IMMUTABLE)
        val open = packageManager.getLaunchIntentForPackage(packageName)
        val icon = Icon.createWithResource(this, R.drawable.ic_stop)
        return Notification
            .Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_record)
            .setContentTitle(getString(R.string.record_title))
            .setContentText(text)
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(open?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) })
            .addAction(Notification.Action.Builder(icon, getString(R.string.record_finish), finish).build())
    }

    override fun onTaskRemoved(rootIntent: Intent?) = recorder.finish()

    override fun onDestroy() = scope.cancel()

    internal companion object {
        private const val CHANNEL = "record"
        private const val NOTIFICATION = 1
        private const val START = "start"
        private const val FINISH = "finish"
        private const val CODE = "code"
        private const val DATA = "data"
        private const val SOUND = "sound"

        fun start(
            context: Context,
            code: Int,
            data: Intent,
            sound: Boolean,
        ): Intent =
            Intent(context, RecordService::class.java)
                .setAction(START)
                .putExtra(CODE, code)
                .putExtra(DATA, data)
                .putExtra(SOUND, sound)

        private fun Intent.projection(): Intent? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                getParcelableExtra(DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                getParcelableExtra(DATA)
            }
    }
}
