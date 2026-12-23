package app.adzero.data

import kotlinx.coroutines.flow.MutableStateFlow
import app.adzero.engine.HttpStatusException
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import app.adzero.engine.Category
import app.adzero.engine.RuleCheck
import app.adzero.engine.RuleNote
import app.adzero.engine.DomainSet
import app.adzero.engine.Domains
import app.adzero.engine.FetchResult
import app.adzero.engine.Filter
import app.adzero.engine.ListFetch
import app.adzero.engine.ListTooLargeException
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** [SHRANK]: an update had under half the domains of the list in use, so it was not installed (M5, D4). */
/** [DUPLICATE] (M8): the same address, or the same content, is already one of your lists. */
enum class ImportError { BAD_URL, DOWNLOAD_FAILED, UNREADABLE, TOO_LARGE, NO_DOMAINS, SHRANK, DUPLICATE, REFUSED }

/** A download in progress: [total] is -1 when the server didn't say; [read] == [total] once it is being checked. */
data class Download(val name: String, val read: Long, val total: Long)

/** 401, 403 and 429 mean the site turned the request away (e.g. rate limits), not a broken connection. */
private fun downloadError(e: IOException) =
    if (e is HttpStatusException && e.code in setOf(401, 403, 429)) ImportError.REFUSED else ImportError.DOWNLOAD_FAILED

class ImportException(val error: ImportError, cause: Throwable? = null) : Exception(error.name, cause)

/**
 * A list the user can add with one tap. Data only: nothing is bundled, the list is downloaded when added (D1).
 * [licence] and [source] are shown beside it.
 */
data class BlocklistPreset(
    val name: String,
    val url: String,
    val category: Category,
    val licence: String,
    val source: String,
    /** M8: rough number of names when last checked, so the user can weigh coverage against memory. */
    val size: String = "",
)

/** User rules, the active profile's domain rules and blocklists, and the [Filter] compiled from them. */
@Singleton
class FilterRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ruleDao: RuleDao,
    private val listDao: BlocklistDao,
    private val profiles: ProfileRepository,
) {
    private val http by lazy { OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build() }
    private val dir get() = File(context.filesDir, "blocklists").apply { mkdirs() }

    val rules: Flow<List<Rule>> = ruleDao.all()
    /** The download running now, for a progress bar; null when none. */
    val progress = MutableStateFlow<Download?>(null)

    val blocklists: Flow<List<Blocklist>> = listDao.all()

    /**
     * The compiled set of each category, keyed by its lists' (id, updatedAt). Shared by every collector of [filter]
     * (the service, and the privacy and reward screens while shown), so a set is compiled once per change of its
     * category, not once per collector or per tunnel start (M5 LP, spike S-F).
     * ponytail: strong references for the life of the process; the service holds the same sets while it runs.
     */
    private class Compiled(val key: List<Pair<Long, Long>>, val set: DomainSet)
    private val compiled = HashMap<Category, Compiled>()
    private val compileLock = Mutex()

    /** Number of category compiles since start. For tests. */
    internal val compiles = AtomicInteger()

    /**
     * Emits a new filter whenever a rule, the active profile or an enabled list changes. Only the categories whose
     * enabled lists changed are compiled again; a profile switch or rule change reuses the compiled sets.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val filter: Flow<Filter> = combine(
        profiles.activeDomainRules,
        rules.map { all -> all.associate { it.domain to it.allow } },
        blocklists.map { all -> all.filter(Blocklist::enabled).map { Triple(it.id, it.updatedAt, it.category) } }
            .distinctUntilChanged()
            .mapLatest { lists ->
                compileLock.withLock {
                    val byCategory = lists.groupBy({ it.third }, { it.first to it.second })
                    compiled.keys.retainAll(byCategory.keys)
                    byCategory.mapValues { (category, lists) ->
                        val key = lists.sortedBy { it.first }
                        compiled[category]?.takeIf { it.key == key }?.set
                            ?: compile(key.map { it.first }).also {
                                compiled[category] = Compiled(key, it)
                                compiles.incrementAndGet()
                                Log.i("AdZero", "Compiled $category: ${it.size} domains from ${key.size} lists")
                            }
                    }
                }
            },
        ::Filter,
    ).flowOn(Dispatchers.IO)

    /** M8: notes on the user's own rules against the lists in use ([RuleCheck]). */
    val ruleNotes: Flow<Map<String, RuleNote>> =
        combine(rules, filter) { all, f -> RuleCheck.check(all.associate { it.domain to it.allow }, f) }.flowOn(Dispatchers.Default)

    /**
     * M8, on request only: for each enabled list, how many of its names the other enabled lists already block.
     * ponytail: one temporary set of the other lists per list (8 bytes a name) and a count of covered lines, so a
     * name repeated inside one list counts twice; capped at the list's unique count.
     */
    suspend fun overlap(): Map<Long, Int> = withContext(Dispatchers.IO) {
        val on = blocklists.first().filter { it.enabled }
        on.associate { list ->
            val others = compile(on.map { it.id }.filter { it != list.id })
            val covered = try {
                open(list.id).use { input -> domains(input).count(others::covers) }
            } catch (e: IOException) {
                0
            }
            list.id to minOf(covered, list.domains)
        }
    }

    suspend fun setRule(domain: String, allow: Boolean) = ruleDao.put(Rule(domain, allow))

    suspend fun deleteRule(domain: String) = ruleDao.delete(domain)

    suspend fun setEnabled(id: Long, enabled: Boolean) = listDao.setEnabled(id, enabled)

    suspend fun delete(id: Long) {
        listDao.delete(id)
        withContext(Dispatchers.IO) { file(id).delete() }
    }

    suspend fun addFromUrl(url: String, category: Category = Category.GENERAL) {
        val full = url.trim().let { if ("://" in it) it else "https://$it" }
        val parsed = full.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: throw ImportException(ImportError.BAD_URL)
        val name = parsed.host + "/" + parsed.pathSegments.last { it.isNotEmpty() || parsed.pathSegments.size == 1 }
        if (blocklists.first().any { it.url?.toHttpUrlOrNull() == parsed }) throw ImportException(ImportError.DUPLICATE)
        add(name.trimEnd('/'), parsed.toString(), category) { download(parsed.toString(), name.trimEnd('/')) }
    }

    suspend fun addFromFile(uri: Uri, category: Category = Category.GENERAL) = add(displayName(uri), null, category) {
        stage { context.contentResolver.openInputStream(uri) ?: throw IOException("no stream") }
    }

    /** Downloads [preset] now. As with any add, a failed download leaves no list behind. */
    /**
     * M7: the enabled lists whose file names [domain] or a parent of it, read on demand off the lookup path, for the
     * "why was this blocked" explanation. ponytail: a linear read of each file; fine for one domain on a detail screen.
     */
    suspend fun listsContaining(domain: String): List<Blocklist> = withContext(Dispatchers.IO) {
        val names = generateSequence(domain.lowercase().trimEnd('.')) { it.substringAfter('.', "").ifEmpty { null } }.toSet()
        blocklists.first().filter { it.enabled }.filter { list ->
            runCatching { open(list.id).use { domains(it).any(names::contains) } }.getOrDefault(false)
        }
    }

    suspend fun addPreset(preset: BlocklistPreset) = add(preset.name, preset.url, preset.category) { download(preset.url, preset.name) }

    /** Held by every [update], manual or from [ListUpdater], so two updates (and their counts) never overlap. */
    private val updateLock = Mutex()

    /**
     * Checks list [id] for a new version with a conditional request (M5). The current copy stays in use on any
     * failure, on 304, on a download identical to it (same SHA-256: nothing is compiled), and when the download has
     * under half its domains ([ImportError.SHRANK], D4). [acceptSmaller] is the user's explicit choice to take such a
     * download, for this call only; nothing passes it automatically. Every call records `checkedAt`, and the error
     * if there was one, then throws it.
     */
    suspend fun update(id: Long, acceptSmaller: Boolean = false): Unit = updateLock.withLock {
        val list = blocklists.first().find { it.id == id }
        val url = list?.url ?: return
        try {
            // Validators only describe a file we still have; the bundled default has none until its first update.
            val cached = withContext(Dispatchers.IO) { file(id).exists() }
            val result = try {
                runInterruptible(Dispatchers.IO) {
                    ListFetch.fetch(http, url, list.etag.takeIf { cached }, list.lastModified.takeIf { cached }, dir, MAX_BYTES) { read, total ->
                        progress.value = Download(list.name, read, total)
                    }
                }
            } catch (e: ListTooLargeException) {
                throw ImportException(ImportError.TOO_LARGE, e)
            } catch (e: IOException) {
                throw ImportException(downloadError(e), e)
            } catch (e: IllegalArgumentException) {
                throw ImportException(ImportError.BAD_URL, e)
            }
            progress.value = Download(list.name, 1, 1) // downloaded: now checking
            if (result !is FetchResult.Fetched || (cached && result.sha256 == list.sha256)) {
                if (result is FetchResult.Fetched) {
                    withContext(Dispatchers.IO) { result.file.delete() }
                    // Same content, but keep the server's new validators so the next check can get a 304.
                    listDao.setValidators(id, result.etag, result.lastModified)
                }
                listDao.setChecked(id, System.currentTimeMillis(), null)
                return
            }
            val count = try {
                runInterruptible(Dispatchers.IO) { count(result.file) }.also {
                    if (!acceptSmaller && it * 2L < list.domains) throw ImportException(ImportError.SHRANK)
                }
            } catch (e: Exception) {
                result.file.delete()
                throw if (e is IOException) ImportException(ImportError.UNREADABLE, e) else e
            }
            replaceContent(id, result.file, count, result.etag, result.lastModified, result.sha256)
        } catch (e: ImportException) {
            listDao.setChecked(id, System.currentTimeMillis(), e.error.name)
            throw e
        } finally {
            progress.value = null
        }
    }

    /**
     * M5 shared contract for lane LU: puts a validated [staged] file (in this repository's list directory) in place
     * of list [id] and records its validators, in one row update. On failure the staged file is deleted and the
     * current list stays in use.
     */
    internal suspend fun replaceContent(id: Long, staged: File, count: Int, etag: String?, lastModified: String?, sha256: String?) {
        install(staged, id)
        listDao.setUpdated(id, count, System.currentTimeMillis(), etag, lastModified, sha256)
    }

    private suspend fun add(name: String, url: String?, category: Category, fetch: suspend () -> Staged) {
        if (url != null && blocklists.first().any { it.url == url }) throw ImportException(ImportError.DUPLICATE)
        val (file, count, sha256) = fetch()
        // M8: the same content under another name or address adds nothing but memory.
        if (blocklists.first().any { it.sha256 == sha256 }) {
            withContext(Dispatchers.IO) { file.delete() }
            throw ImportException(ImportError.DUPLICATE)
        }
        // Inserted disabled, so the list is never compiled before its file is in place.
        val id = listDao.insert(
            Blocklist(
                name = name, url = url, enabled = false, domains = count, updatedAt = System.currentTimeMillis(), category = category,
                sha256 = sha256,
            ),
        )
        install(file, id)
        listDao.setEnabled(id, true)
    }

    private data class Staged(val file: File, val count: Int, val sha256: String)

    private suspend fun download(url: String, name: String): Staged = try {
        var total = -1L
        stage({ read -> progress.value = Download(name, read, total) }) {
            val response = http.newCall(Request.Builder().url(url).build()).execute()
            if (!response.isSuccessful) {
                response.close()
                throw HttpStatusException(response.code)
            }
            total = response.body.contentLength()
            response.body.byteStream()
        }
    } catch (e: ImportException) {
        // stage() reports any read failure as UNREADABLE; for a download it is a download error.
        throw if (e.error == ImportError.UNREADABLE) ImportException((e.cause as? IOException)?.let(::downloadError) ?: ImportError.DOWNLOAD_FAILED, e) else e
    } finally {
        progress.value = null
    }

    /** Copies a list to a temporary file and validates it. */
    private suspend fun stage(onProgress: (Long) -> Unit = {}, open: () -> InputStream): Staged = runInterruptible(Dispatchers.IO) {
        val tmp = File.createTempFile("import", null, dir)
        try {
            val sha256 = open().use { ListFetch.copy(it, tmp, MAX_BYTES, onProgress) }
            Staged(tmp, count(tmp), sha256)
        } catch (e: Exception) {
            tmp.delete()
            throw when (e) {
                is ListTooLargeException -> ImportException(ImportError.TOO_LARGE, e)
                // SecurityException: the document provider withdrew access.
                is IOException, is SecurityException -> ImportException(ImportError.UNREADABLE, e)
                else -> e
            }
        }
    }

    /**
     * Unique domains in [file]; throws [ImportError.NO_DOMAINS] for none. Builds a set only to count it (LP-3 kept:
     * see docs/m5/lane-lu.md). [update] skips this for a download identical to the list in use.
     */
    private fun count(file: File): Int =
        file.inputStream().use { DomainSet.of(domains(it)).size }.also { if (it == 0) throw ImportException(ImportError.NO_DOMAINS) }

    private suspend fun install(staged: File, id: Long) = withContext(Dispatchers.IO) {
        if (!staged.renameTo(file(id))) {
            staged.delete()
            throw ImportException(ImportError.UNREADABLE)
        }
    }

    private fun compile(ids: List<Long>): DomainSet = DomainSet.of(
        sequence {
            for (id in ids) {
                try {
                    open(id).use { yieldAll(domains(it)) }
                } catch (e: IOException) {
                    Log.e("AdZero", "Blocklist $id could not be read", e)
                }
            }
        },
    )

    private fun open(id: Long): InputStream {
        val file = file(id)
        return if (id == DefaultBlocklist.ID && !file.exists()) context.assets.open(DefaultBlocklist.ASSET) else file.inputStream()
    }

    private fun domains(input: InputStream): Sequence<String> =
        input.bufferedReader().lineSequence().flatMap(Domains::fromHostsLine)

    private fun file(id: Long) = File(dir, "$id.txt")

    private suspend fun displayName(uri: Uri): String = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "Imported list"
    }

    companion object {
        private const val MAX_BYTES = 32L * 1024 * 1024

        private const val HAGEZI = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/"
        private const val HAGEZI_LICENCE = "GPL-3.0, HaGeZi"
        private const val HAGEZI_SOURCE = "https://github.com/hagezi/dns-blocklists"

        private fun hagezi(name: String, file: String, category: Category, size: String = "") =
            BlocklistPreset(name, "$HAGEZI$file-onlydomains.txt", category, HAGEZI_LICENCE, HAGEZI_SOURCE, size)

        /** Licence checked 2026-12-22 (docs/m3/README.md, D1); every URL answered 200 that day. */
        val PRESETS = listOf(
            hagezi("HaGeZi Light", "light", Category.ADS),
            // M8, licence and URLs checked 2026-12-23 (docs/m8/research.md). Bigger lists block more and break more.
            hagezi("HaGeZi Multi Normal", "multi", Category.ADS, "~197k"),
            hagezi("HaGeZi Multi Pro", "pro", Category.ADS, "~240k"),
            hagezi("HaGeZi Pop-Up Ads", "popupads", Category.ADS, "~72k"),
            hagezi("HaGeZi Threat Intelligence Feeds (mini)", "tif.mini", Category.MALWARE),
            // M7, licences checked 2026-12-23 (docs/m7/research.md). Medium is ~288k names, more memory than mini.
            hagezi("HaGeZi Threat Intelligence Feeds (medium)", "tif.medium", Category.MALWARE, "~288k"),
            // ~393k phishing names, 11 MB: opt-in, and it overlaps with TIF.
            BlocklistPreset(
                "Phishing.Database (active phishing)",
                "https://phish.co.za/latest/phishing-domains-ACTIVE.txt",
                Category.MALWARE,
                "MIT, © Mitchell Krog, Nissar Chababy and Phishing.Database contributors",
                "https://github.com/Phishing-Database/Phishing.Database",
                "~393k",
            ),
            hagezi("HaGeZi Native Tracker: Samsung", "native.samsung", Category.TRACKERS),
            hagezi("HaGeZi Native Tracker: Xiaomi", "native.xiaomi", Category.TRACKERS),
            hagezi("HaGeZi Native Tracker: Huawei", "native.huawei", Category.TRACKERS),
            hagezi("HaGeZi Native Tracker: Oppo and Realme", "native.oppo-realme", Category.TRACKERS),
            hagezi("HaGeZi Native Tracker: Vivo", "native.vivo", Category.TRACKERS),
            hagezi("HaGeZi Native Tracker: Apple", "native.apple", Category.TRACKERS),
            hagezi("HaGeZi Native Tracker: Amazon", "native.amazon", Category.TRACKERS),
            hagezi("HaGeZi Native Tracker: Windows and Office", "native.winoffice", Category.TRACKERS),
            hagezi("HaGeZi Native Tracker: TikTok", "native.tiktok", Category.TRACKERS),
            hagezi("HaGeZi Native Tracker: LG webOS", "native.lgwebos", Category.TRACKERS),
            hagezi("HaGeZi Native Tracker: Roku", "native.roku", Category.TRACKERS),
        )
    }
}
