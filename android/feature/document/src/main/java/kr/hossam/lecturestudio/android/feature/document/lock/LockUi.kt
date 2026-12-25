package kr.hossam.lecturestudio.android.feature.document.lock

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.DangerButton
import kr.hossam.lecturestudio.android.core.ui.InputDialog
import kr.hossam.lecturestudio.android.core.ui.Pill
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.SwitchRow
import kr.hossam.lecturestudio.android.core.ui.maskedPassword
import kr.hossam.lecturestudio.android.engine.api.Access
import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.engine.api.SecurityChange

/** 문서가 막아 둔 기능의 자물쇠(S27) */
@Composable
internal fun LockMark(modifier: Modifier = Modifier) {
    Icon(painterResource(R.drawable.ic_lock), stringResource(R.string.lock_mark), modifier.padding(end = 4.dp).size(16.dp))
}

/** 권한 제한 띠. 닫아도 제한은 그대로임 */
@Composable
internal fun LimitsBanner(
    access: Access,
    onUnlock: () -> Unit,
    onClose: () -> Unit,
) {
    val names = limitNames(access).map { stringResource(it) }
    if (names.isEmpty()) return
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .padding(start = 16.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_lock), contentDescription = null, modifier = Modifier.size(18.dp))
        Text(stringResource(R.string.lock_limits, names.joinToString(", ")), Modifier.weight(1f), fontSize = 13.sp)
        TextButton(onClick = onUnlock) { Text(stringResource(R.string.lock_lift)) }
        ActionButton(R.drawable.ic_close, R.string.action_close, onClick = onClose)
    }
}

/**
 * 「암호와 권한…」. 여기서 정한 것은 다음에 저장할 때 걸림. [next]는 앞서 정해 둔 것.
 * 넣은 암호는 화면 안에만 두고 저장하지 않음(회전하면 비움)
 */
@Composable
internal fun SecurityDialog(
    access: Access,
    next: SecurityChange?,
    onCancel: () -> Unit,
    onApply: (SecurityChange?) -> Unit,
) {
    val user = remember { TextFieldState() }
    val userAgain = remember { TextFieldState() }
    val owner = remember { TextFieldState() }
    val ownerAgain = remember { TextFieldState() }
    var allow by remember { mutableStateOf(firstGrants(access, next)) }
    var tried by remember { mutableStateOf(false) }
    val problem = passwordProblem(user.typed, userAgain.typed, owner.typed, ownerAgain.typed)
    InputDialog(
        title = stringResource(R.string.lock_title),
        onDismiss = onCancel,
        confirm = {
            Button(
                onClick = {
                    tried = true
                    if (problem == null) onApply(SecurityChange.Lock(user.typed, owner.typed, allow))
                },
            ) { Text(stringResource(R.string.lock_apply)) }
        },
        dismiss = {
            if (access.encrypted) DangerButton(R.string.lock_remove) { onApply(SecurityChange.Remove) }
            if (next != null) TextButton(onClick = { onApply(null) }) { Text(stringResource(R.string.lock_undo)) }
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
        },
        icon = R.drawable.ic_lock,
        spacing = 8.dp,
    ) {
        Text(stringResource(if (next == null) R.string.lock_body else R.string.lock_body_again))
        PasswordField(user, R.string.lock_user, R.string.lock_user_note)
        if (user.text.isNotEmpty()) PasswordField(userAgain, R.string.lock_user_again)
        PasswordField(owner, R.string.lock_owner, R.string.lock_owner_note)
        PasswordField(ownerAgain, R.string.lock_owner_again)
        if (tried && problem != null) Text(stringResource(problem), color = MaterialTheme.colorScheme.error)
        Text(stringResource(R.string.lock_allow), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
        PrintGrants(allow) { allow = it }
        for ((permission, label) in GRANTS) {
            SwitchRow(label, permission in allow) { allow = if (it) allow + permission else allow - permission }
        }
    }
}

private val TextFieldState.typed get() = text.toString()

/** 처음 켜 둘 권한. 앞서 정한 것, 파일에 걸린 것 순서로 따르고, 암호가 없는 파일이면 원본의 처음 값 */
private fun firstGrants(
    access: Access,
    next: SecurityChange?,
): Set<Permission> =
    when {
        next is SecurityChange.Lock -> next.allow
        access.encrypted -> Permission.entries.toSet() - access.limits
        else -> setOf(Permission.PRINT, Permission.PRINT_HQ, Permission.ANNOTATE, Permission.FORM)
    }

@Composable
private fun PasswordField(
    state: TextFieldState,
    @StringRes label: Int,
    @StringRes note: Int? = null,
) = OutlinedSecureTextField(
    state = state,
    modifier = Modifier.fillMaxWidth().maskedPassword(state),
    label = { Text(stringResource(label)) },
    supportingText =
        if (note == null) {
            null
        } else {
            { Text(stringResource(note)) }
        },
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
)

@Composable
private fun PrintGrants(
    allow: Set<Permission>,
    onChange: (Set<Permission>) -> Unit,
) {
    val now = allow intersect PRINT_GRANTS.keys.last()
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Text(stringResource(R.string.lock_print), Modifier.weight(1f))
        for ((grants, label) in PRINT_GRANTS) {
            Pill(label, now == grants) { onChange(allow - now + grants) }
        }
    }
}

private val GRANTS =
    listOf(
        Permission.COPY to R.string.lock_grant_copy,
        Permission.ANNOTATE to R.string.lock_grant_annotate,
        Permission.FORM to R.string.lock_form,
        Permission.ASSEMBLE to R.string.lock_grant_assemble,
        Permission.MODIFY to R.string.lock_grant_modify,
    )

private val PRINT_GRANTS =
    mapOf(
        emptySet<Permission>() to R.string.lock_print_none,
        setOf(Permission.PRINT) to R.string.lock_print_low,
        setOf(Permission.PRINT, Permission.PRINT_HQ) to R.string.lock_print_high,
    )
