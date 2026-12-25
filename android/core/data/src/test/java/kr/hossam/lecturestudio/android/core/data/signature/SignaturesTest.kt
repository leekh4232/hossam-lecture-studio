package kr.hossam.lecturestudio.android.core.data.signature

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.data.AppDatabase
import kr.hossam.lecturestudio.android.core.data.Kept
import kr.hossam.lecturestudio.android.core.model.Pt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SignaturesTest {
    private lateinit var db: AppDatabase
    private lateinit var signatures: Signatures

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
        signatures = Signatures(db.signatureDao())
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun keepsLinesFromCornerNewestFirst() =
        runBlocking {
            val line = signatures.save(listOf(listOf(Pt(10f, 20f), Pt(40f, 30f))))
            val dot = signatures.save(listOf(listOf(Pt(5f, 5f), Pt(5f, 5f))))
            assertEquals(listOf(listOf(Pt(0f, 0f), Pt(30f, 10f))), line.lines)
            assertEquals(1f, dot.width, 0f)
            assertEquals(listOf(dot, line), signatures.all.first())
            signatures.delete(dot.id)
            assertEquals(listOf(line), signatures.all.first())
            assertEquals(1, signatures.kept().count)
            signatures.deleteAll()
            assertEquals(Kept(count = 0, bytes = 0), signatures.kept())
        }
}
