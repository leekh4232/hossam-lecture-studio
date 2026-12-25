package kr.hossam.lecturestudio.android

import android.app.Application
import kr.hossam.lecturestudio.android.engine.lesson.VideoMakerOwner
import kr.hossam.lecturestudio.android.feature.record.RecorderOwner
import kr.hossam.lecturestudio.android.feature.update.UpdaterOwner

class HossamApp :
    Application(),
    RecorderOwner,
    UpdaterOwner,
    VideoMakerOwner {
    val container by lazy { AppContainer(this) }
    override val recorder get() = container.recorder
    override val videoMaker get() = container.videoMaker
    override val updater get() = container.updater
}
