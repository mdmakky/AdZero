package app.adzero.feature.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.adzero.design.AdZeroTheme
import app.adzero.engine.DnsProtocol
import app.adzero.engine.DnsProvider
import app.adzero.engine.Resolver
import app.adzero.engine.ResolverHealth
import app.adzero.engine.ResolverStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class EncryptedDnsScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun showsHealthFallbackInUseAndTheCheckError() {
        var checked: Pair<String, Boolean>? = null
        val primary = Resolver.preset(DnsProvider.CLOUDFLARE)
        val status = ResolverStatus(ResolverHealth(primary.label, false, "timeout"), ResolverHealth("Quad9", true, null), usingFallback = true)
        rule.setContent {
            AdZeroTheme {
                EncryptedDnsScreen(primary, Resolver.preset(DnsProvider.QUAD9), status, ResolverCheckState.Failed("No answer within 4 seconds."), { _, _ -> }, { _, a, _, f -> checked = a to f }) {}
            }
        }
        rule.onNodeWithText("Not answering: timeout").assertIsDisplayed()
        rule.onNodeWithText("In use").assertIsDisplayed()
        rule.onNodeWithTag(EncryptedDnsTags.ERROR).performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag(EncryptedDnsTags.ADDRESS).performScrollTo().performTextInput("https://dns.example/dns-query")
        rule.onNodeWithTag(EncryptedDnsTags.USE_FALLBACK).performScrollTo().performClick()
        assertEquals("https://dns.example/dns-query" to true, checked)
    }

    @Test fun choosingAPresetKeepsADifferentFallback() {
        var chosen: Pair<Resolver, Resolver?>? = null
        val quad9 = Resolver.preset(DnsProvider.QUAD9)
        rule.setContent {
            AdZeroTheme { EncryptedDnsScreen(Resolver.preset(DnsProvider.CLOUDFLARE), quad9, null, ResolverCheckState.Idle, { p, f -> chosen = p to f }, { _, _, _, _ -> }) {} }
        }
        rule.onNodeWithText("Protection is off. These choices apply when it is on.").assertIsDisplayed()
        rule.onAllNodesWithText("Cloudflare (DoT)")[0].performScrollTo().performClick() // the main list comes first
        assertEquals(Resolver.preset(DnsProvider.CLOUDFLARE, DnsProtocol.DOT) to quad9, chosen)
    }
}
