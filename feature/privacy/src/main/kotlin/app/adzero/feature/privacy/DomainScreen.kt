package app.adzero.feature.privacy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.data.DomainDay
import app.adzero.design.AzLoading
import app.adzero.design.AdZero
import app.adzero.design.AzPillButton
import app.adzero.design.ScreenHeader
import app.adzero.design.SectionTitle
import app.adzero.design.Space
import app.adzero.design.azGroupItem
import app.adzero.engine.Category
import app.adzero.engine.Outcome
import app.adzero.engine.Verdict
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * One domain: its list category, the verdict now and why, lookups per day and the apps that asked.
 *
 * @param category the category of the enabled list that contains it; null when none does.
 * @param verdict `Filter.decide(domain)` now; null while loading.
 * @param days this domain's rows over [range]; null while loading.
 * @param activeProfile the active profile's name, for the profile-only actions; null hides them.
 * @param today days since the epoch in local time, as `domain_stat.day`.
 */
@Composable
fun DomainScreen(
    domain: String,
    category: Category?,
    verdict: Verdict?,
    days: List<DomainDay>?,
    range: PrivacyRange,
    activityOn: Boolean,
    activeProfile: String?,
    appName: (uid: Int) -> String?,
    onRangeChange: (PrivacyRange) -> Unit,
    onOpenApp: (uid: Int) -> Unit,
    onSetRule: (allow: Boolean, profileOnly: Boolean) -> Unit,
    onBack: () -> Unit,
    today: Int = LocalDate.now().toEpochDay().toInt(),
    /** M7: names of the enabled lists that contain this domain or a parent; null while they are being read. */
    listedIn: List<String>? = null,
) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            ScreenHeader(stringResource(R.string.privacy_domain_title), onBack)
            SelectionContainer(Modifier.padding(horizontal = Space.l)) {
                Text(domain, style = MaterialTheme.typography.titleLarge)
            }
            Text(
                listedAs(category),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = Space.l, vertical = Space.s)
                    .background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.small)
                    .padding(horizontal = Space.s, vertical = Space.xs),
            )
            verdict?.let { Verdict(it) }
            if (!listedIn.isNullOrEmpty()) {
                Text(
                    stringResource(R.string.privacy_listed_in, listedIn.joinToString(", ")),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = Space.l, vertical = Space.xs).testTag(PrivacyTags.LISTED_IN),
                )
                if (verdict?.category == Category.MALWARE) {
                    Text(
                        stringResource(R.string.privacy_threat_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Space.l),
                    )
                }
            }
        }
        verdict?.let { item { Actions(it.outcome.blocked, activeProfile, onSetRule) } }
        if (!activityOn) {
            item { Notice(R.string.privacy_activity_off, PrivacyTags.ACTIVITY_OFF) }
        } else {
            item { RangeChips(range, onRangeChange) }
            when {
                days == null -> item { AzLoading() }
                days.isEmpty() -> item { Notice(R.string.privacy_domain_empty, PrivacyTags.EMPTY) }
                else -> {
                    item {
                        SectionTitle(stringResource(R.string.privacy_per_day))
                        DayBars(days, range, today)
                    }
                    val apps = days.groupBy { it.uid }.map { (uid, rows) -> uid to rows.sumOf { it.count } }.sortedByDescending { it.second }
                    item { Section(R.string.privacy_domain_apps, PrivacyTags.APPS) }
                    itemsIndexed(apps, key = { _, it -> "a-${it.first}" }) { i, (uid, count) ->
                        LinkRow(appLabel(uid, appName), atLeast(count), { onOpenApp(uid) }, Modifier.azGroupItem(i, apps.size))
                    }
                }
            }
        }
    }
}

@Composable
private fun Verdict(verdict: Verdict) {
    val text = when (verdict.outcome) {
        Outcome.ALLOWED -> R.string.privacy_verdict_allowed
        Outcome.ALLOWED_BY_RULE -> R.string.privacy_verdict_allowed_rule
        Outcome.ALLOWED_BY_ALLOWANCE -> R.string.privacy_verdict_allowed_allowance
        Outcome.BLOCKED_BY_RULE -> R.string.privacy_verdict_blocked_rule
        Outcome.BLOCKED_ALIAS -> R.string.privacy_verdict_blocked_alias
        Outcome.FAILED -> return
        Outcome.BLOCKED_BY_LIST -> when (verdict.category) {
            Category.TRACKERS -> R.string.privacy_verdict_blocked_trackers
            Category.ADS -> R.string.privacy_verdict_blocked_ads
            Category.MALWARE -> R.string.privacy_verdict_blocked_malware
            Category.GENERAL, null -> R.string.privacy_verdict_blocked_general
        }
    }
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyLarge,
        color = AdZero.colors.accentText,
        modifier = Modifier.padding(horizontal = Space.l),
    )
}

/** Each action says whether it is a global rule or one for the active profile only. */
@Composable
private fun Actions(blocked: Boolean, activeProfile: String?, onSetRule: (allow: Boolean, profileOnly: Boolean) -> Unit) {
    val allow = blocked
    Column(Modifier.padding(horizontal = Space.l, vertical = Space.sm), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        AzPillButton(stringResource(if (allow) R.string.privacy_allow_everywhere else R.string.privacy_block_everywhere), { onSetRule(allow, false) })
        if (activeProfile != null) {
            AzPillButton(stringResource(if (allow) R.string.privacy_allow_profile else R.string.privacy_block_profile, activeProfile), { onSetRule(allow, true) })
        }
    }
}

/** Lookups per day over the range, oldest first. The numbers are in the content description. */
@Composable
private fun DayBars(days: List<DomainDay>, range: PrivacyRange, today: Int) {
    val perDay = days.groupBy { it.day }.mapValues { (_, rows) -> rows.sumOf { it.count } }
    val span = (today - range.days + 1..today).map { it to (perDay[it] ?: 0L) }
    val max = span.maxOf { it.second }.coerceAtLeast(1)
    val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    val description = atLeast(span.sumOf { it.second }) + ". " + span.filter { it.second > 0 }.joinToString(", ") { (day, n) -> "${LocalDate.ofEpochDay(day.toLong()).format(format)}: ${n.formatted()}" }
    val bar = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceContainerLow
    Canvas(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Space.l)
            .testTag(PrivacyTags.DAYS)
            .semantics { contentDescription = description },
    ) {
        val slot = size.width / span.size
        val w = (slot * 0.6f).coerceAtMost(24.dp.toPx())
        span.forEachIndexed { i, (_, n) ->
            val h = size.height * n / max
            val x = slot * i + (slot - w) / 2
            drawRoundRect(track, Offset(x, 0f), Size(w, size.height), CornerRadius(w / 4))
            if (n > 0) drawRoundRect(bar, Offset(x, size.height - h), Size(w, h), CornerRadius(w / 4))
        }
    }
}
