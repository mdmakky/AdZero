package app.adzero.feature.privacy

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.data.DayTotal
import app.adzero.data.DomainCount
import app.adzero.data.DomainStat
import app.adzero.design.AzLoading
import app.adzero.design.AzPillButton
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.design.azGroupItem
import app.adzero.engine.AID_DNS

/** An installed app as the privacy screens show it, from `InstalledApps`. [sharedBy] counts packages on the UID. */
data class PrivacyApp(val label: String, val packageName: String, val sharedBy: Int = 1)

/** Connections decided by the firewall for one app over the range, from `flow_event`. */
data class AppConnections(val allowed: Long, val refused: Long)

/**
 * One app's lookups by category and its top domains. A [uid] of [DomainStat.NO_UID] is "App not recorded":
 * the lookups are real, but no app is ever guessed for them.
 *
 * @param app null when the UID has no installed package (and always for NO_UID and the resolver).
 * @param domains the app's domains over [range]; null while loading.
 * @param connections firewall mode only; null when the firewall is off.
 * @param ownDns whether it connected to a known encrypted DNS resolver; null when unknown (firewall off).
 * @param onOpenFirewallRule null hides the link, e.g. for NO_UID.
 * @param onOpenAdActivity null hides the "Ad activity" link (M4).
 */
@Composable
fun AppPrivacyScreen(
    uid: Int,
    app: PrivacyApp?,
    domains: List<DomainCount>?,
    range: PrivacyRange,
    activityOn: Boolean,
    connections: AppConnections?,
    ownDns: Boolean?,
    icon: AppIconLoader,
    onRangeChange: (PrivacyRange) -> Unit,
    onOpenDomain: (domain: String) -> Unit,
    onOpenFirewallRule: (() -> Unit)?,
    onBack: () -> Unit,
    onOpenAdActivity: (() -> Unit)? = null,
) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            ScreenHeader(appLabel(uid) { app?.label }, onBack)
            app?.let { AppIcon(it.packageName, icon) }
            when {
                uid == DomainStat.NO_UID -> Body(stringResource(R.string.privacy_not_recorded_why))
                uid == AID_DNS -> Body(stringResource(R.string.privacy_resolver_why))
                app != null && app.sharedBy > 1 -> Body(pluralStringResource(R.plurals.privacy_shared_by, app.sharedBy, app.sharedBy))
            }
        }
        connections?.let {
            item {
                SectionTitle(stringResource(R.string.privacy_connections))
                Body(
                    stringResource(R.string.privacy_connections_counts, it.allowed.formatted(), it.refused.formatted()),
                    Modifier.semantics(mergeDescendants = true) {},
                )
            }
        }
        ownDns?.let {
            item { Body(stringResource(if (it) R.string.privacy_own_dns_yes else R.string.privacy_own_dns_no)) }
        }
        onOpenFirewallRule?.let { item { AzPillButton(stringResource(R.string.privacy_firewall_rule), it, Modifier.padding(start = Space.l, top = Space.s)) } }
        onOpenAdActivity?.let { item { AzPillButton(stringResource(R.string.privacy_ad_activity), it, Modifier.padding(start = Space.l, top = Space.s, bottom = Space.s)) } }
        if (!activityOn) {
            item { Notice(R.string.privacy_activity_off, PrivacyTags.ACTIVITY_OFF) }
        } else {
            item { RangeChips(range, onRangeChange) }
            when {
                domains == null -> item { AzLoading() }
                domains.isEmpty() -> item { Notice(R.string.privacy_app_empty, PrivacyTags.EMPTY) }
                else -> {
                    item { Hero(domains.map { DayTotal(0, it.category, it.blocked, it.count) }) }
                    item { Section(R.string.privacy_app_domains, PrivacyTags.DOMAINS) }
                    val rows = byDomain(domains)
                    itemsIndexed(rows, key = { _, it -> "d-${it.domain}" }) { i, it -> DomainRow(it, onOpenDomain, Modifier.azGroupItem(i, rows.size)) }
                    item { Body(stringResource(R.string.privacy_footnote), Modifier.padding(vertical = Space.m)) }
                }
            }
        }
    }
}

/** Decorative: the app's name is the title above it. */
@Composable
private fun AppIcon(packageName: String, icon: AppIconLoader) {
    val bitmap by produceState<ImageBitmap?>(null, packageName) { value = icon(packageName) }
    Box(
        Modifier.padding(horizontal = Space.l).size(56.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
    }
}
