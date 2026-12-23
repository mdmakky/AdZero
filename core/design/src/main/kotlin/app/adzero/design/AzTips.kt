package app.adzero.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource

const val TIPS_TAG = "az_tips"

/**
 * A lightbulb for a [ScreenHeader]'s actions: the screen keeps one short line, and how it works lives here, one tip
 * per paragraph, for whoever wants it.
 */
@Composable
fun AzTips(tips: List<String>, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    IconButton({ open = true }, modifier.testTag(TIPS_TAG)) {
        Icon(painterResource(R.drawable.ic_tip), stringResource(R.string.tips), tint = AdZero.colors.accentText)
    }
    if (open) {
        AzDialog(
            title = stringResource(R.string.tips),
            confirmLabel = stringResource(R.string.tips_ok),
            onConfirm = { open = false },
            onDismiss = { open = false },
            icon = painterResource(R.drawable.ic_tip),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                tips.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}
