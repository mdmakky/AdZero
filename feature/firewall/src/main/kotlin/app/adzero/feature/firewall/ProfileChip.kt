package app.adzero.feature.firewall

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.adzero.data.ProfileSummary
import app.adzero.design.AzButton
import app.adzero.design.AzButtonKind
import app.adzero.design.AzPickCard
import app.adzero.design.AzSheetHeader
import app.adzero.design.Space
import app.adzero.design.R as DesignR

/**
 * "Profile: Work ▾". Opens a sheet for one-tap switching. Hidden until the profiles load.
 * The host screen shows [snackbar] in a SnackbarHost.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileChip(
    profiles: List<ProfileSummary>,
    onSwitch: (id: Long) -> Unit,
    onManage: () -> Unit,
    snackbar: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val active = profiles.find { it.active } ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    val switch = switchWithNotice(snackbar, onSwitch)
    FilterChip(
        selected = open,
        onClick = { open = true },
        label = { Text(stringResource(R.string.profile_chip, active.name)) },
        trailingIcon = { Icon(painterResource(DesignR.drawable.ic_next), null, Modifier.rotate(90f)) },
        modifier = modifier.testTag(ProfileTags.CHIP),
    )
    if (open) {
        ModalBottomSheet(
            onDismissRequest = { open = false },
            modifier = Modifier.testTag(ProfileTags.SHEET),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Space.l)) {
                AzSheetHeader(
                    stringResource(R.string.profiles_title),
                    Modifier.semantics { heading() },
                    icon = painterResource(DesignR.drawable.ic_user),
                )
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    profiles.forEach { p ->
                        AzPickCard(
                            title = p.name,
                            selected = p.active,
                            onClick = { open = false; switch(p) },
                            modifier = Modifier.testTag(ProfileTags.row(p.id)),
                            detail = counts(p),
                            icon = painterResource(p.template.icon),
                        )
                    }
                }
                AzButton(
                    stringResource(R.string.profile_manage),
                    { open = false; onManage() },
                    Modifier.fillMaxWidth().padding(horizontal = Space.m).padding(top = Space.m),
                    kind = AzButtonKind.Ghost,
                )
            }
        }
    }
}
