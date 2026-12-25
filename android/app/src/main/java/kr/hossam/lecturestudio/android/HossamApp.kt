package kr.hossam.lecturestudio.android

import android.app.Application
import kr.hossam.lecturestudio.android.engine.lesson.VideoMakerOwner
import kr.hossam.lecturestudio.android.feature.record.ClassKeeperOwner
import kr.hossam.lecturestudio.android.feature.record.RecorderOwner
import kr.hossam.lecturestudio.android.feature.update.UpdaterOwner

class HossamApp :
    Application(),
    ClassKeeperOwner,
    RecorderOwner,
    UpdaterOwner,
    VideoMakerOwner {
    val container by lazy { AppContainer(this) }
    override val classKeeper get() = container.classKeeper
    override val recorder get() = container.recorder
    override val videoMaker get() = container.videoMaker
    override val updater get() = container.updater
}
