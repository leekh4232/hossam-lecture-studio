package kr.hossam.lecturestudio.android.feature.document.lock

import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.api.Access
import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.engine.api.SecurityChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LockRulesTest {
    private fun problem(
        user: String,
        owner: String,
    ) = passwordProblem(user, user, owner, owner)

    @Test
    fun passwordsThatOpenElsewhereAreTaken() {
        assertNull(problem("", "주인 암호 1"))
        assertNull(problem("a,b\"c", "가".repeat(42)))
    }

    @Test
    fun badPasswordsAreRefused() {
        assertEquals(R.string.lock_need_owner, problem("a", ""))
        assertEquals(R.string.lock_same, problem("a", "a"))
        assertEquals(R.string.lock_bad_character, problem("", "a\uD83D\uDE00"))
        assertEquals(R.string.lock_bad_character, problem("", "ㅋㅋ"))
        assertEquals(R.string.lock_too_long, problem("", "가".repeat(43)))
        assertEquals(R.string.lock_mismatch, passwordProblem("", "", "a", "b"))
    }

    @Test
    fun onlyTheOwnerChangesTheLock() {
        val reader = Access(encrypted = true, limits = setOf(Permission.COPY))
        assertEquals(listOf(LockChoice.NEXT), lockChoices(reader, next = null))
        assertEquals(
            listOf(LockChoice.NEXT, LockChoice.NEW, LockChoice.REMOVE),
            lockChoices(reader.copy(owner = true), next = null),
        )
        assertEquals(listOf(LockChoice.NEXT, LockChoice.NEW), lockChoices(Access(), next = null))
        assertEquals(
            listOf(LockChoice.NEXT, LockChoice.KEEP, LockChoice.NEW),
            lockChoices(reader.copy(owner = true), SecurityChange.Remove),
        )
    }

    @Test
    fun limitsNameWhatCannotBeDone() {
        val low = Access(encrypted = true, limits = setOf(Permission.PRINT_HQ, Permission.FORM))
        assertEquals(listOf(R.string.lock_print_hq), limitNames(low))
        assertEquals(emptyList<Int>(), limitNames(low.copy(owner = true)))
        assertEquals(
            listOf(R.string.lock_annotate, R.string.lock_print),
            limitNames(Access(encrypted = true, limits = setOf(Permission.ANNOTATE, Permission.PRINT, Permission.PRINT_HQ))),
        )
    }
}
