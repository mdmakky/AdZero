package app.adzero.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import app.adzero.engine.DomainSet
import app.adzero.engine.Domains
import app.adzero.engine.Category
import app.adzero.engine.Filter
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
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
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

enum class ImportError { BAD_URL, DOWNLOAD_FAILED, UNREADABLE, TOO_LARGE, NO_DOMAINS }

class ImportException(val error: ImportError, cause: Throwable? = null) : Exception(error.name, cause)

/** User rules and blocklists, and the [Filter] compiled from them. */
@Singleton
class FilterRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ruleDao: RuleDao,
    private val listDao: BlocklistDao,
) {
    private val http by lazy { OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build() }
    private val dir get() = File(context.filesDir, "blocklists").apply { mkdirs() }

    val rules: Flow<List<Rule>> = ruleDao.all()
    val blocklists: Flow<List<Blocklist>> = listDao.all()

    /** Emits a new filter whenever a rule or an enabled list changes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val filter: Flow<Filter> = combine(
        rules.map { all -> all.associate { it.domain to it.allow } },
        blocklists.map { all -> all.filter(Blocklist::enabled).map { it.id to it.updatedAt } }
            .distinctUntilChanged()
            .mapLatest { lists -> compile(lists.map { it.first }) },
        // ponytail: one GENERAL set until D3-2 compiles a set per category and adds profile rules.
        { rules, set -> Filter(globalRules = rules, lists = mapOf(Category.GENERAL to set)) },
    ).flowOn(Dispatchers.IO)

    suspend fun setRule(domain: String, allow: Boolean) = ruleDao.put(Rule(domain, allow))

    suspend fun deleteRule(domain: String) = ruleDao.delete(domain)

    suspend fun setEnabled(id: Long, enabled: Boolean) = listDao.setEnabled(id, enabled)

    suspend fun delete(id: Long) {
        listDao.delete(id)
        withContext(Dispatchers.IO) { file(id).delete() }
    }

    suspend fun addFromUrl(url: String) {
        val full = url.trim().let { if ("://" in it) it else "https://$it" }
        val parsed = full.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: throw ImportException(ImportError.BAD_URL)
        val name = parsed.host + "/" + parsed.pathSegments.last { it.isNotEmpty() || parsed.pathSegments.size == 1 }
        add(name.trimEnd('/'), parsed.toString()) { download(parsed.toString()) }
    }

    suspend fun addFromFile(uri: Uri) = add(displayName(uri), null) {
        stage { context.contentResolver.openInputStream(uri) ?: throw IOException("no stream") }
    }

    /** Downloads the list again. On any failure the current copy stays in use. */
    suspend fun update(id: Long) {
        val url = blocklists.first().find { it.id == id }?.url ?: return
        val (file, count) = download(url)
        install(file, id)
        listDao.setContent(id, count, System.currentTimeMillis())
    }

    private suspend fun add(name: String, url: String?, fetch: suspend () -> Pair<File, Int>) {
        val (file, count) = fetch()
        // Inserted disabled, so the list is never compiled before its file is in place.
        val id = listDao.insert(
            Blocklist(name = name, url = url, enabled = false, domains = count, updatedAt = System.currentTimeMillis()),
        )
        install(file, id)
        listDao.setEnabled(id, true)
    }

    private suspend fun download(url: String): Pair<File, Int> = try {
        stage {
            val response = http.newCall(Request.Builder().url(url).build()).execute()
            if (!response.isSuccessful) {
                response.close()
                throw IOException("HTTP ${response.code}")
            }
            response.body.byteStream()
        }
    } catch (e: ImportException) {
        throw if (e.error == ImportError.UNREADABLE) ImportException(ImportError.DOWNLOAD_FAILED, e) else e
    }

    /** Copies a list to a temporary file and validates it. */
    private suspend fun stage(open: () -> InputStream): Pair<File, Int> = runInterruptible(Dispatchers.IO) {
        val tmp = File.createTempFile("import", null, dir)
        try {
            open().use { input ->
                tmp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) throw ImportException(ImportError.TOO_LARGE)
                        output.write(buffer, 0, n)
                    }
                }
            }
            val count = tmp.inputStream().use { DomainSet.of(domains(it)).size }
            if (count == 0) throw ImportException(ImportError.NO_DOMAINS)
            tmp to count
        } catch (e: Exception) {
            tmp.delete()
            // SecurityException: the document provider withdrew access.
            throw if (e is IOException || e is SecurityException) ImportException(ImportError.UNREADABLE, e) else e
        }
    }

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

    private companion object {
        const val MAX_BYTES = 32L * 1024 * 1024
    }
}
