package kr.hossam.viewer.android

import android.app.Application
import kr.hossam.viewer.android.feature.record.RecorderOwner
import kr.hossam.viewer.android.feature.update.UpdaterOwner

class HossamApp :
    Application(),
    RecorderOwner,
    UpdaterOwner {
    val container by lazy { AppContainer(this) }
    override val recorder get() = container.recorder
    override val updater get() = container.updater
}
