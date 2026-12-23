package app.adzero.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.design.AdZero
import app.adzero.design.AzButton
import app.adzero.design.AzButtonKind
import app.adzero.design.AzIconTile
import app.adzero.design.MarkState
import app.adzero.design.Motion
import app.adzero.design.Space
import app.adzero.design.ZeroMark
import app.adzero.design.R as DesignR
import kotlinx.coroutines.launch

/** [icon]: decorative tile above the title; the first page shows the mark instead. */
private class Page(@param:StringRes val title: Int, @param:StringRes val body: Int, @param:StringRes val action: Int, val icon: Int? = null)

private val pages = listOf(
    Page(R.string.onboarding_rules_title, R.string.onboarding_rules_body, R.string.onboarding_rules_action),
    Page(R.string.onboarding_how_title, R.string.onboarding_how_body, R.string.onboarding_how_action, DesignR.drawable.ic_shield),
    Page(R.string.onboarding_limits_title, R.string.onboarding_limits_body, R.string.onboarding_limits_action, DesignR.drawable.ic_info),
    Page(R.string.onboarding_asks_title, R.string.onboarding_asks_body, R.string.onboarding_asks_action, DesignR.drawable.ic_lock),
)

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()

    BackHandler(enabled = pager.currentPage > 0) {
        scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(vertical = Space.l)) {
        HorizontalPager(pager, Modifier.weight(1f)) { index ->
            // Top-aligned with a fixed hero slot, so the title starts at the same height on every page.
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.l, vertical = Space.xl)) {
                Box(Modifier.height(HERO), contentAlignment = Alignment.BottomStart) {
                    val icon = pages[index].icon
                    if (icon == null) ZeroMark(MarkState.On, Modifier.height(HERO), glow = true) else AzIconTile(painterResource(icon), size = 72.dp)
                }
                Spacer(Modifier.height(Space.xl))
                Text(
                    stringResource(pages[index].title),
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(Space.m))
                Text(
                    stringResource(pages[index].body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(Space.l))
        Dots(pager.currentPage)
        Spacer(Modifier.height(Space.l))
        AzButton(
            stringResource(pages[pager.currentPage].action),
            onClick = {
                if (pager.currentPage == pages.lastIndex) {
                    onDone()
                } else {
                    scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.l).heightIn(min = 56.dp),
            kind = AzButtonKind.Primary,
        )
    }
}

private val HERO = 144.dp

/** Page position, decorative: the pages are read in order and the button says what comes next. */
@Composable
private fun Dots(current: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        pages.indices.forEach { i ->
            val on = i == current
            val w by animateDpAsState(if (on) 22.dp else 6.dp, tween(Motion.MEDIUM, easing = Motion.Emphasized), label = "dotWidth")
            val color by animateColorAsState(
                if (on) AdZero.colors.accentText else MaterialTheme.colorScheme.outlineVariant,
                tween(Motion.MEDIUM),
                label = "dotColor",
            )
            Box(Modifier.width(w).height(6.dp).clip(CircleShape).background(color))
        }
    }
}
