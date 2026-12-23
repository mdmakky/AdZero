package app.adzero.data

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Process
import app.adzero.engine.NetworkKind
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Bytes one app used in a range, as Android's network statistics count them. Received is "down", sent "up". */
data class AppUsage(
    val uid: Int,
    val wifiRx: Long = 0,
    val wifiTx: Long = 0,
    val mobileRx: Long = 0,
    val mobileTx: Long = 0,
    /** Bytes while the app was in the foreground; the rest is background. Null when Android did not split them. */
    val foreground: Long? = null,
    /** End of Android's newest bucket with traffic for the app: accurate to its bucket size (about 2 hours). */
    val lastActive: Long? = null,
) {
    val rx get() = wifiRx + mobileRx
    val tx get() = wifiTx + mobileTx
    val total get() = rx + tx
}

/** One local day: [epochDay] as in [java.time.LocalDate.toEpochDay]. */
data class DayUsage(val epochDay: Long, val rx: Long, val tx: Long, val wifi: Long, val mobile: Long) {
    val total get() = rx + tx
}

/** One `queryDetails` bucket, kept so a single load serves the list, the totals and every app's history. */
data class UsageRecord(val epochDay: Long, val uid: Int, val network: NetworkKind, val rx: Long, val tx: Long, val end: Long)

/** [foreground] is null when Android gave no foreground/background split at all. */
class Usage(val from: Long, val to: Long, val records: List<UsageRecord>, private val foreground: Map<Int, Long>?) {
    /** Apps by total, largest first. UIDs Android cannot tie to an app (removed apps, tethering) are included as is. */
    val apps: List<AppUsage> by lazy {
        records.groupBy { it.uid }.map { (uid, rows) ->
            AppUsage(
                uid = uid,
                wifiRx = rows.filter { it.network == NetworkKind.WIFI }.sumOf { it.rx },
                wifiTx = rows.filter { it.network == NetworkKind.WIFI }.sumOf { it.tx },
                mobileRx = rows.filter { it.network == NetworkKind.MOBILE }.sumOf { it.rx },
                mobileTx = rows.filter { it.network == NetworkKind.MOBILE }.sumOf { it.tx },
                foreground = foreground?.let { it[uid] ?: 0 },
                lastActive = rows.filter { it.rx + it.tx > 0 }.maxOfOrNull { it.end },
            )
        }.filter { it.total > 0 }.sortedByDescending { it.total }
    }

    val total: AppUsage by lazy {
        AppUsage(-1, apps.sumOf { it.wifiRx }, apps.sumOf { it.wifiTx }, apps.sumOf { it.mobileRx }, apps.sumOf { it.mobileTx })
    }

    /** Every day in the range for [uid], or for all apps when null, oldest first; days without traffic are 0. */
    fun days(uid: Int? = null): List<DayUsage> {
        val rows = if (uid == null) records else records.filter { it.uid == uid }
        val byDay = rows.groupBy { it.epochDay }
        val first = records.minOfOrNull { it.epochDay } ?: return emptyList()
        val last = records.maxOf { it.epochDay }
        return (first..last).map { d ->
            val r = byDay[d].orEmpty()
            DayUsage(
                d, r.sumOf { it.rx }, r.sumOf { it.tx },
                r.filter { it.network == NetworkKind.WIFI }.sumOf { it.rx + it.tx },
                r.filter { it.network == NetworkKind.MOBILE }.sumOf { it.rx + it.tx },
            )
        }
    }
}

/**
 * Per-app data usage from Android's own network statistics (M6). It works in DNS-only and firewall mode, keeps
 * weeks of history and needs no storage of ours. Reading other apps needs "Usage access", which only the user can
 * grant in Settings; without it Android returns only AdZero's own traffic, so [load] is not called then.
 */
@Singleton
class NetworkUsage @Inject constructor(@ApplicationContext private val context: Context) {
    private val stats get() = context.getSystemService(NetworkStatsManager::class.java)

    fun hasAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
            AppOpsManager.MODE_ALLOWED
    }

    /** Can take a few seconds on a busy phone: Android reads its own files. */
    suspend fun load(from: Long, to: Long, zone: ZoneId = ZoneId.systemDefault()): Usage = withContext(Dispatchers.IO) {
        val records = mutableListOf<UsageRecord>()
        val foreground = HashMap<Int, Long>()
        var split = false
        for ((type, kind) in listOf(ConnectivityManager.TYPE_WIFI to NetworkKind.WIFI, ConnectivityManager.TYPE_MOBILE to NetworkKind.MOBILE)) {
            // subscriberId null: every SIM for mobile, every Wi-Fi network for Wi-Fi.
            stats.safely { queryDetails(type, null, from, to) }?.use { s ->
                s.each { b ->
                    val day = Instant.ofEpochMilli(b.startTimeStamp).atZone(zone).toLocalDate().toEpochDay()
                    records += UsageRecord(day, b.uid, kind, b.rxBytes, b.txBytes, b.endTimeStamp)
                }
            }
            stats.safely { querySummary(type, null, from, to) }?.use { s ->
                s.each { b ->
                    if (b.state != NetworkStats.Bucket.STATE_ALL) split = true
                    if (b.state == NetworkStats.Bucket.STATE_FOREGROUND) foreground.merge(b.uid, b.rxBytes + b.txBytes, Long::plus)
                }
            }
        }
        Usage(from, to, records, foreground.takeIf { split })
    }

    private inline fun NetworkStatsManager.safely(query: NetworkStatsManager.() -> NetworkStats?): NetworkStats? = try {
        query()
    } catch (e: SecurityException) {
        null // access withdrawn meanwhile
    } catch (e: android.os.RemoteException) {
        null
    }

    private inline fun NetworkStats.each(block: (NetworkStats.Bucket) -> Unit) {
        val b = NetworkStats.Bucket()
        while (getNextBucket(b)) block(b)
    }

    private inline fun <T> NetworkStats.use(block: (NetworkStats) -> T): T = try {
        block(this)
    } finally {
        close()
    }
}
