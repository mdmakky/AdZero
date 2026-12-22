package app.adzero

import android.database.sqlite.SQLiteDatabase
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue

/** Shell, probe and database helpers shared by the M3 device tests (FirewallTest keeps its own copies). */
internal object Device {
    const val A = "app.adzero.probe.a"
    const val B = "app.adzero.probe.b"

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    fun shell(command: String): String {
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
    }

    /** Runs one probe op as that probe app's UID; see testing/probe. */
    fun probe(pkg: String, args: String): String {
        val out = shell("am broadcast -f 32 -n $pkg/app.adzero.probe.Probe $args")
        return Regex("data=\"(.*)\"").find(out)?.groupValues?.get(1) ?: error("no probe result: $out")
    }

    fun uidOf(result: String) = Regex("uid=(\\d+)").find(result)!!.groupValues[1].toInt()

    /** Consent and network access for the app and both probes, as FirewallTest does. */
    fun grant() {
        shell("appops set app.adzero ACTIVATE_VPN allow") // the consent dialog belongs to Android
        shell("pm grant app.adzero android.permission.POST_NOTIFICATIONS")
        // Android 15 cuts network for cached apps (the APP_BACKGROUND chain); a broadcast does not lift it.
        for (pkg in listOf(A, B)) shell("cmd deviceidle whitelist +$pkg")
    }

    fun eventually(timeoutMs: Long = 20_000, describe: () -> String = { "" }, check: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (!runCatching(check).getOrDefault(false)) {
            assertTrue("condition not met within ${timeoutMs / 1000} s; ${describe()}", SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(300)
        }
    }

    /**
     * Reads AdZero's own database straight from SQLite, beside Room, so a test compares the screens' numbers
     * with the stored rows and not with the code that produced them.
     */
    fun <T> query(sql: String, vararg args: String, row: (android.database.Cursor) -> T): List<T> =
        SQLiteDatabase.openDatabase(context.getDatabasePath("adzero.db").path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(row(c)) } }
        }

    /** The UIDs stored for [domain] in `event` and in `domain_stat`. */
    fun eventUids(domain: String) = query("SELECT uid FROM event WHERE domain = ?", domain) { if (it.isNull(0)) null else it.getInt(0) }
    fun statUids(domain: String) = query("SELECT uid FROM domain_stat WHERE domain = ?", domain) { it.getInt(0) }

    /** The VPN network and its interface name, to prove a change did not rebuild the tunnel. */
    @Suppress("DEPRECATION") // allNetworks: a one-off check
    fun vpnNetwork(): Pair<Long, String?>? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val vpn = cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
        return vpn?.let { it.networkHandle to cm.getLinkProperties(it)?.interfaceName }
    }
}
