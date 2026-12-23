package app.adzero.feature.network

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.adzero.data.AppUsage
import app.adzero.data.DayUsage
import app.adzero.data.Usage
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import java.text.DateFormat
import java.util.Date

/** What the data usage screens show. [Ready] holds one load for the selected range. */
sealed interface UsageState {
    /** The user has not granted Usage access; nothing can be read. */
    data object NoAccess : UsageState
    data object Loading : UsageState
    data class Ready(val usage: Usage) : UsageState
}

object UsageTags {
    const val GRANT = "usage_grant"
    const val TOTAL = "usage_total"
}

@Composable
fun DataUsageScreen(
    state: UsageState,
    range: NetRange,
    appName: (uid: Int) -> String?,
    onRangeChange: (NetRange) -> Unit,
    onGrant: () -> Unit,
    onOpenApp: (uid: Int) -> Unit,
    onBack: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { ScreenHeader(stringResource(R.string.usage_title), onBack) }
        when (state) {
            UsageState.NoAccess -> item { NoAccess(onGrant) }
            UsageState.Loading -> item { Loading() }
            is UsageState.Ready -> {
                item { RangeChips(range, onRangeChange) }
                val u = state.usage
                item { Totals(u.total, Modifier.testTag(UsageTags.TOTAL)) }
                if (range != NetRange.TODAY) item { DayBars(u.days()) }
                if (u.apps.isEmpty()) {
                    item { Body(stringResource(R.string.usage_empty)) }
                } else {
                    item { SectionTitle(stringResource(R.string.usage_apps)) }
                    val top = u.apps.first().total.toFloat()
                    items(u.apps, key = { it.uid }) { a ->
                        ValueRow(
                            uidLabel(a.uid, appName),
                            stringResource(R.string.usage_split, bytes(a.wifiRx + a.wifiTx), bytes(a.mobileRx + a.mobileTx)),
                            bytes(a.total),
                            onClick = { onOpenApp(a.uid) },
                        )
                        Share(a.total / top)
                    }
                }
                item { Body(stringResource(R.string.usage_source), Modifier.padding(vertical = Space.m)) }
            }
        }
    }
}

@Composable
fun AppUsageScreen(
    uid: Int,
    state: UsageState,
    range: NetRange,
    appName: (uid: Int) -> String?,
    onRangeChange: (NetRange) -> Unit,
    onGrant: () -> Unit,
    onBack: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item { ScreenHeader(uidLabel(uid, appName), onBack) }
        when (state) {
            UsageState.NoAccess -> item { NoAccess(onGrant) }
            UsageState.Loading -> item { Loading() }
            is UsageState.Ready -> {
                item { RangeChips(range, onRangeChange) }
                val app = state.usage.apps.find { it.uid == uid }
                if (app == null) {
                    item { Body(stringResource(R.string.usage_app_none)) }
                } else {
                    item { Totals(app) }
                    item { AppDetails(app, state.usage.days(uid), range) }
                }
            }
        }
    }
}

@Composable
private fun Totals(u: AppUsage, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.m), horizontalArrangement = Arrangement.spacedBy(Space.l)) {
        Figure(bytes(u.total), stringResource(R.string.usage_total))
        Figure(bytes(u.rx), stringResource(R.string.usage_down))
        Figure(bytes(u.tx), stringResource(R.string.usage_up))
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.l)) {
        Figure(bytes(u.wifiRx + u.wifiTx), stringResource(R.string.usage_wifi))
        Figure(bytes(u.mobileRx + u.mobileTx), stringResource(R.string.usage_mobile))
    }
}

@Composable
private fun AppDetails(app: AppUsage, days: List<DayUsage>, range: NetRange) {
    if (range != NetRange.TODAY) DayBars(days)
    SectionTitle(stringResource(R.string.usage_when))
    val fg = app.foreground
    if (fg == null) {
        Body(stringResource(R.string.usage_no_split))
    } else {
        ValueRow(stringResource(R.string.usage_foreground), null, bytes(fg))
        ValueRow(stringResource(R.string.usage_background), null, bytes((app.total - fg).coerceAtLeast(0)))
    }
    app.lastActive?.let {
        val at = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
        ValueRow(stringResource(R.string.usage_last_active), stringResource(R.string.usage_last_active_detail), at)
    }
    Body(stringResource(R.string.usage_source), Modifier.padding(vertical = Space.m))
}

@Composable
private fun NoAccess(onGrant: () -> Unit) {
    Body(stringResource(R.string.usage_access_body))
    Button(onGrant, Modifier.padding(horizontal = Space.l, vertical = Space.m).testTag(UsageTags.GRANT)) {
        androidx.compose.material3.Text(stringResource(R.string.usage_access_button))
    }
    Body(stringResource(R.string.usage_access_private))
}

@Composable
internal fun Loading() {
    Box(Modifier.fillMaxWidth().padding(Space.xl), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}
