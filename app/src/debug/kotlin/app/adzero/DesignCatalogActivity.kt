package app.adzero

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.adzero.design.AdZeroTheme
import app.adzero.design.AzBadge
import app.adzero.design.AzBanner
import app.adzero.design.AzButton
import app.adzero.design.AzButtonKind
import app.adzero.design.AzDayStrip
import app.adzero.design.AzDialog
import app.adzero.design.AzEmpty
import app.adzero.design.AzGroup
import app.adzero.design.AzIconTile
import app.adzero.design.AzLeadIcon
import app.adzero.design.AzLedger
import app.adzero.design.AzPickCard
import app.adzero.design.AzPillButton
import app.adzero.design.AzPowerRow
import app.adzero.design.AzRow
import app.adzero.design.AzSheetHeader
import app.adzero.design.AzSnackbar
import app.adzero.design.AzSwitchRow
import app.adzero.design.LedgerItem
import app.adzero.design.MarkState
import app.adzero.design.Space
import app.adzero.design.Tone
import app.adzero.design.ZeroMark
import app.adzero.design.ZeroMarkWatermark
import app.adzero.design.azFilterChipColors
import app.adzero.design.azNavigationItemColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.adzero.design.R as D

/**
 * Debug-only catalog of the design system. All data here is sample data.
 * adb shell am start -n app.adzero/.DesignCatalogActivity
 */
class DesignCatalogActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            var dark by remember { mutableStateOf(intent.getBooleanExtra("light", false).not()) }
            AdZeroTheme(darkTheme = dark) { Catalog(dark) { dark = it } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Catalog(dark: Boolean, onDark: (Boolean) -> Unit) {
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(MarkState.On) }
    var sheet by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf(0) }
    var tab by remember { mutableStateOf(0) }
    LaunchedEffect(state) {
        if (state == MarkState.Starting) {
            delay(1600)
            state = MarkState.On
        }
    }
    val settings = painterResource(D.drawable.ic_settings)
    val check = painterResource(D.drawable.ic_check)
    val close = painterResource(D.drawable.ic_close)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snack) { AzSnackbar(it) } },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.background) {
                listOf("Home", "Protection", "Apps", "Insights").forEachIndexed { i, label ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(if (i == 0) check else settings, null) },
                        label = { Text(label) },
                        colors = azNavigationItemColors(),
                    )
                }
            }
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Space.xl),
        ) {
            // Home hero
            Box(Modifier.fillMaxWidth()) {
                ZeroMarkWatermark(
                    Modifier
                        .height(266.dp)
                        .align(androidx.compose.ui.Alignment.TopEnd)
                        .offset(x = 46.dp, y = (-20).dp),
                    faded = state == MarkState.Off,
                )
                Column(Modifier.padding(start = Space.l, end = Space.l, top = 28.dp)) {
                    ZeroMark(state, Modifier.height(56.dp), glow = true)
                    Spacer(Modifier.height(22.dp))
                    Text(
                        when (state) {
                            MarkState.On -> "Protected"
                            MarkState.Starting -> "Starting"
                            MarkState.Off -> "Not protected"
                        },
                        style = MaterialTheme.typography.displayMedium,
                        color = if (state == MarkState.On) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Sample data · Encrypted DNS via Cloudflare · 2 lists",
                        Modifier.padding(top = 10.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(26.dp))
            AzPowerRow(
                "Protection",
                when (state) {
                    MarkState.On -> "On since 8:02"
                    MarkState.Starting -> "Starting…"
                    MarkState.Off -> "Off"
                },
                checked = state != MarkState.Off,
                onCheckedChange = { state = if (it) MarkState.Starting else MarkState.Off },
            )
            if (state == MarkState.On) {
                Spacer(Modifier.height(28.dp))
                AzLedger(listOf(LedgerItem(1284, "blocked today", accent = true), LedgerItem(18906, "lookups checked")))
                Spacer(Modifier.height(20.dp))
                AzDayStrip(
                    listOf(38L, 22, 9, 6, 11, 47, 162, 241, 318, 196),
                    "Blocked per hour today, busiest at 8 am",
                    listOf("12 am", "6", "12 pm", "6", "Now"),
                )
            }

            AzGroup(label = "Rows", note = "Footnote under a group.") {
                row { AzSwitchRow("Theme: dark", dark, onDark, detail = "Switches this catalog between dark and light", lead = { AzLeadIcon(settings) }) }
                row { AzRow("Encrypted DNS", detail = "Cloudflare · DNS over HTTPS", lead = { AzLeadIcon(check) }, chevron = true, onClick = {}) }
                row { AzRow("Version", value = "0.8.0", lead = { AzLeadIcon(settings) }) }
                row { AzRow("Protection tile", lead = { AzLeadIcon(settings) }, trailing = { AzPillButton("Add", {}) }) }
            }
            AzGroup(label = "Icon tiles", dividerInset = 66.dp) {
                row { AzRow("Always-on VPN is off", detail = "Android may start apps before AdZero.", lead = { AzIconTile(close, tone = Tone.Warn, size = 36.dp) }, trailing = { AzPillButton("Fix", {}) }) }
                row { AzRow("Lookups are encrypted", lead = { AzIconTile(check, size = 36.dp) }) }
                row { AzRow("Restore from a file", lead = { AzIconTile(settings, tone = Tone.Neutral, size = 36.dp) }, chevron = true, onClick = {}) }
            }
            Spacer(Modifier.height(Space.m))
            AzBanner(
                "Private DNS is set in Android",
                "Lookups fail while AdZero is on. Set Private DNS to Off or Automatic.",
                icon = close,
                actionLabel = "Open Android settings",
                onAction = {},
            )
            AzEmpty("Nothing is being filtered", body = "Turn protection on to see each decision here as it happens.", icon = check)

            Text("Buttons", Modifier.padding(start = Space.l, top = Space.l, bottom = Space.s), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.padding(horizontal = Space.m), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                AzButton("Allow", { sheet = true })
                AzButton("Close", {}, kind = AzButtonKind.Ghost)
                AzButton("Tonal", {}, kind = AzButtonKind.Tonal)
            }
            Row(Modifier.padding(Space.m), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                AzButton("Dialog", { dialog = 1 }, kind = AzButtonKind.Ghost)
                AzButton("Remove", { dialog = 2 }, kind = AzButtonKind.Danger)
                AzButton("Snackbar", {
                    scope.launch {
                        if (snack.showSnackbar("Protection off. Lookups are not filtered.", "Undo") == SnackbarResult.ActionPerformed) state = MarkState.On
                    }
                }, kind = AzButtonKind.Ghost)
            }
            Row(Modifier.padding(horizontal = Space.m), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                listOf("Today", "7 days", "30 days").forEachIndexed { i, t ->
                    var on by remember { mutableStateOf(i == 0) }
                    FilterChip(on, { on = !on }, { Text(t) }, colors = azFilterChipColors())
                }
            }
            Row(Modifier.padding(Space.m), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                AzBadge("Blocked")
                AzBadge("Allowed", tone = Tone.Neutral)
                AzBadge("Failed", tone = Tone.Bad)
            }
        }
    }

    if (sheet) {
        var pick by remember { mutableStateOf("Default") }
        ModalBottomSheet({ sheet = false }, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            AzSheetHeader("Profile", subtitle = "Switching takes effect at once.", icon = settings)
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                listOf("Default" to "4 app rules · 1 domain rule", "Work" to "6 app rules · 3 domain rules", "Night" to "9 app rules · 0 domain rules").forEach { (n, d) ->
                    AzPickCard(n, pick == n, { pick = n }, detail = d, icon = if (n == "Default") check else settings)
                }
            }
            Spacer(Modifier.height(Space.l))
        }
    }
    when (dialog) {
        1 -> AzDialog(
            "Export settings", "Save", { dialog = 0 }, { dialog = 0 },
            text = "Protect the file with a password? Anyone with the file can read an unprotected backup.",
            icon = settings, dismissLabel = "Save without password",
        )
        2 -> AzDialog(
            "Remove StevenBlack hosts?", "Remove", { dialog = 0 }, { dialog = 0 },
            text = "91,974 names stop being blocked. You can add it again later.",
            icon = close, dismissLabel = "Cancel", destructive = true,
        )
    }
}
