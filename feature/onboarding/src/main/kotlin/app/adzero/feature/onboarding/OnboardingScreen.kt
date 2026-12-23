package app.adzero.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.adzero.design.Space
import app.adzero.design.ZeroMark
import kotlinx.coroutines.launch

private class Page(@param:StringRes val title: Int, @param:StringRes val body: Int, @param:StringRes val action: Int)

private val pages = listOf(
    Page(R.string.onboarding_rules_title, R.string.onboarding_rules_body, R.string.onboarding_rules_action),
    Page(R.string.onboarding_how_title, R.string.onboarding_how_body, R.string.onboarding_how_action),
    Page(R.string.onboarding_limits_title, R.string.onboarding_limits_body, R.string.onboarding_limits_action),
    Page(R.string.onboarding_asks_title, R.string.onboarding_asks_body, R.string.onboarding_asks_action),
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
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.l),
                verticalArrangement = Arrangement.Bottom,
            ) {
                if (index == 0) {
                    ZeroMark(active = true, modifier = Modifier.height(168.dp))
                    Spacer(Modifier.height(Space.xl))
                }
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
        Spacer(Modifier.height(Space.xl))
        Button(
            onClick = {
                if (pager.currentPage == pages.lastIndex) {
                    onDone()
                } else {
                    scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.l).heightIn(min = 56.dp),
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        ) {
            Text(stringResource(pages[pager.currentPage].action))
        }
    }
}
