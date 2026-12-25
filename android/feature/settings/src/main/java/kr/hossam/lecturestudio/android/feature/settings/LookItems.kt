package kr.hossam.lecturestudio.android.feature.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R

/** 화면 모양 고르기. 고르면 바로 바뀜 */
@Composable
internal fun LookItems(
    selected: Look,
    update: Update,
) {
    Note(stringResource(R.string.set_look_note))
    FlowRow(Modifier.selectableGroup(), Arrangement.spacedBy(18.dp), Arrangement.spacedBy(18.dp)) {
        for (look in Look.entries) LookCard(look, look == selected) { update { it.copy(look = look) } }
    }
}

@Composable
private fun LookCard(
    look: Look,
    selected: Boolean,
    onPick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val label = look.label
    Column(
        Modifier.width(200.dp).selectable(selected, role = Role.RadioButton, onClick = onPick).padding(4.dp),
        Arrangement.spacedBy(2.dp),
    ) {
        Image(
            look.picture,
            contentDescription = null,
            Modifier
                .fillMaxWidth()
                // 그림의 바탕색과 상관없이 테두리가 보이게 띄움
                .then(if (selected) Modifier.border(3.dp, colors.primary) else Modifier)
                .padding(6.dp)
                .border(1.dp, colors.outline)
                .aspectRatio(WIDTH / HEIGHT),
        )
        Text(stringResource(label.first), Modifier.padding(top = 4.dp), fontWeight = FontWeight.SemiBold)
        Note(stringResource(label.second))
    }
}

/** 이름과 한 줄 설명 */
private val Look.label: Pair<Int, Int>
    get() =
        when (this) {
            Look.LINE -> R.string.look_line to R.string.look_line_note
            Look.STAGE -> R.string.look_stage to R.string.look_stage_note
            Look.CASE -> R.string.look_case to R.string.look_case_note
        }

private const val WIDTH = 160f
private const val HEIGHT = 100f

/** 배치만 줄여 그린 그림(시안 android.html의 LOOKS) */
private val PICTURES =
    mapOf(
        Look.LINE to
            picture(
                "M0 0h160v100H0z" to 0xFFDCE1E9,
                "M0 0h160v19H0z" to 0xFFF4F6F9,
                "M0 0h44v9H0z" to 0xFF0B5CC7,
                dashes(8..95 step 10, 12.5f, 6, 3) to 0xFF1A1E26,
                "M4 23h152v77H4z" to 0xFFFFFFFF,
            ),
        Look.STAGE to
            picture(
                "M0 0h160v100H0z" to 0xFFD4D6D9,
                "M4 4h152v96H4z" to 0xFFFFFFFF,
                "M5 5h34v8H5zM121 5h34v8h-34zM30 82h100v12H30z" to 0xFF26282C,
                dashes(38..120 step 10, 86f, 5, 4) to 0xFFFFFFFF,
            ),
        Look.CASE to
            picture(
                "M0 0h160v100H0z" to 0xFFE6E0F7,
                "M0 0h160v10H0z" to 0xFFFFFFFF,
                "M56 2h48v7H56z" to 0xFFFFB3C9,
                "M4 14h152v86H4z" to 0xFFFFFFFF,
                "M32 100V84q0-4 4-4h88q4 0 4 4v16z" to 0xFFFFD873,
                "M52 100V72l5-9 5 9v28z" to 0xFFD92D20,
                "M68 100V78h11v22z" to 0xFFF2A900,
                "M85 100V80h11v20z" to 0xFFFFB3C9,
            ),
    )

private val Look.picture get() = PICTURES.getValue(this)

private fun picture(vararg shapes: Pair<String, Long>): ImageVector =
    ImageVector
        .Builder(defaultWidth = WIDTH.dp, defaultHeight = HEIGHT.dp, viewportWidth = WIDTH, viewportHeight = HEIGHT)
        .apply { for ((path, color) in shapes) addPath(addPathNodes(path), fill = SolidColor(Color(color))) }
        .build()

/** 단추 줄을 나타내는 끊긴 선 */
private fun dashes(
    starts: IntProgression,
    top: Float,
    length: Int,
    thick: Int,
) = starts.joinToString("") { "M$it ${top}h${length}v${thick}h-${length}z" }
