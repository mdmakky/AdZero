package app.adzero.feature.privacy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.data.DomainStat
import app.adzero.design.Space
import app.adzero.engine.AID_DNS
import app.adzero.engine.Category
import java.text.NumberFormat
import app.adzero.design.R as DesignR

/** The ranges the privacy screens read from `domain_stat`. Today counts as one day. */
enum class PrivacyRange(val days: Int) { TODAY(1), WEEK(7), MONTH(30) }

/** Live counts from the running firewall since it started (`FirewallStatus`). Exact counts, not lower bounds. */
data class FirewallNow(val openFlows: Int, val allowed: Long, val refused: Long, val notAttributed: Long)

/** Loads an app icon off the main thread; the same shape as the firewall screen's loader. */
typealias AppIconLoader = suspend (packageName: String) -> ImageBitmap?

/** Stable test tags for the privacy screens. */
object PrivacyTags {
    const val LISTED_IN = "privacy_listed_in"
    const val RANGE = "privacy_range"
    const val HERO = "privacy_hero"
    const val EMPTY = "privacy_empty"
    const val ACTIVITY_OFF = "privacy_activity_off"
    const val PROTECTION_OFF = "privacy_protection_off"
    const val CHECKLIST = "privacy_checklist"
    const val SCORE = "privacy_score"
    const val TRACKERS = "privacy_trackers"
    const val APPS = "privacy_apps"
    const val DOMAINS = "privacy_domains"
    const val FIREWALL = "privacy_firewall"
    const val FOOTNOTE = "privacy_footnote"
    const val DAYS = "privacy_days"
    const val WEIGHTS = "privacy_weights"
    fun check(id: app.adzero.engine.CheckId) = "check_${id.name}"
}

internal fun Long.formatted(): String = NumberFormat.getIntegerInstance().format(this)

/** Never guesses: an unrecorded UID and the resolver have their own names, and an unknown UID says so. */
@Composable
internal fun appLabel(uid: Int, appName: (uid: Int) -> String?): String = when (uid) {
    DomainStat.NO_UID -> stringResource(R.string.privacy_app_not_recorded)
    AID_DNS -> stringResource(R.string.privacy_app_resolver)
    else -> appName(uid) ?: stringResource(R.string.privacy_app_unknown, uid)
}

/** What blocked a lookup; null is a user rule. */
@Composable
internal fun blockedBy(category: Category?): String = stringResource(
    when (category) {
        Category.TRACKERS -> R.string.privacy_cat_trackers
        Category.ADS -> R.string.privacy_cat_ads
        Category.MALWARE -> R.string.privacy_cat_malware
        Category.GENERAL -> R.string.privacy_cat_general
        null -> R.string.privacy_cat_rules
    },
)

/** The category chip on a domain: null means no enabled list contains it. */
@Composable
internal fun listedAs(category: Category?): String = stringResource(
    when (category) {
        Category.TRACKERS -> R.string.privacy_listed_tracker
        Category.ADS -> R.string.privacy_listed_ads
        Category.MALWARE -> R.string.privacy_listed_malware
        Category.GENERAL -> R.string.privacy_cat_general
        null -> R.string.privacy_listed_none
    },
)

/** Fixed order for the split, most specific first, as the filter checks them. */
internal val SPLIT_ORDER = listOf(Category.TRACKERS, Category.ADS, Category.MALWARE, Category.GENERAL, null)

@Composable
internal fun RangeChips(range: PrivacyRange, onRangeChange: (PrivacyRange) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.l).testTag(PrivacyTags.RANGE),
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        PrivacyRange.entries.forEach {
            FilterChip(
                selected = range == it,
                onClick = { onRangeChange(it) },
                label = {
                    Text(
                        when (it) {
                            PrivacyRange.TODAY -> stringResource(R.string.privacy_range_today)
                            PrivacyRange.WEEK -> stringResource(R.string.privacy_range_week)
                            PrivacyRange.MONTH -> stringResource(R.string.privacy_range_month)
                        },
                    )
                },
            )
        }
    }
}

/**
 * One stacked bar of blocked lookups by category, in violet shades only. Decorative: the same split is
 * always written out beside it.
 */
@Composable
internal fun CategoryBar(parts: List<Long>) {
    val c = MaterialTheme.colorScheme
    val shades = listOf(c.primary, c.primaryContainer, c.secondary, c.outline, c.outlineVariant)
    val total = parts.sum().toFloat()
    Canvas(Modifier.fillMaxWidth().height(10.dp).padding(horizontal = Space.l)) {
        drawRoundRect(c.surfaceContainerHighest, cornerRadius = CornerRadius(size.height / 2))
        var x = 0f
        parts.forEachIndexed { i, n ->
            if (n == 0L) return@forEachIndexed
            val w = size.width * n / total
            drawRect(shades[i % shades.size], Offset(x, 0f), Size(w, size.height))
            x += w
        }
    }
}

/** A tappable list row: title, detail and a chevron. Merged, so TalkBack reads the numbers with the name. */
@Composable
internal fun LinkRow(title: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .heightIn(min = 56.dp)
            .padding(horizontal = Space.l, vertical = Space.s),
        horizontalArrangement = Arrangement.spacedBy(Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(painterResource(DesignR.drawable.ic_next), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun Body(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = Space.l, vertical = Space.xs),
    )
}
