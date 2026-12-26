package kr.hossam.lecturestudio.android.feature.update

import android.content.Intent
import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class InstallingTest {
    private val installing = UpdateState.Installing(session = 7)

    /** 뒤에 있는 앱은 설치 창을 열지 못하므로, 돌아와 다시 열 수 있게 들고 있음 */
    @Test
    fun keepsTheConfirmationToOpenAgain() {
        val confirmation = Intent()
        val asked = installing.after(PackageInstaller.STATUS_PENDING_USER_ACTION, confirmation) as UpdateState.Installing
        assertEquals(7, asked.session)
        assertSame(confirmation, asked.confirmation)
        assertEquals(UpdateState.Idle, asked.after(PackageInstaller.STATUS_FAILURE_ABORTED, null))
    }

    @Test
    fun failsWhenThereIsNothingToOpen() {
        val failed = UpdateState.Failed(UpdateStep.INSTALL, UpdateProblem.INSTALL)
        assertEquals(failed, installing.after(PackageInstaller.STATUS_PENDING_USER_ACTION, null))
        assertEquals(failed, installing.after(PackageInstaller.STATUS_FAILURE_STORAGE, null))
        assertEquals(UpdateState.Idle, installing.after(PackageInstaller.STATUS_SUCCESS, null))
    }
}
