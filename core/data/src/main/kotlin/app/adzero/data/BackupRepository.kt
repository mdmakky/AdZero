package app.adzero.data

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What a restore did beyond the replacement itself.
 * @param fileLists names of lists imported from a file: the backup has no content for them, so they are not
 *   restored and the user is asked to import them again.
 * @param settingsSaved false if the settings could not be written after the database was replaced; the old
 *   settings then stay.
 * @param downloads fetches the restored URL lists, one after another, after the commit.
 */
class Restored(val fileLists: List<String>, val settingsSaved: Boolean, val downloads: Job)

/** Export to and restore from a backup file (decisions D9 to D11). */
@Singleton
class BackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: BackupDao,
    private val settings: SettingsRepository,
    private val store: DataStore<Preferences>,
    private val filters: FilterRepository,
    private val lists: BlocklistDao,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun snapshot(): Backup {
        val s = settings.settings.first()
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        return dao.snapshot(
            System.currentTimeMillis(),
            version,
            BackupSettings(
                s.themeMode, s.dnsProvider, s.logActivity, s.firewallEnabled, s.blockUnknownTraffic, s.activeProfileId,
                s.autoUpdate, s.updateIntervalHours, s.updateUnmeteredOnly, s.primaryResolver, s.fallbackResolver,
            ),
        )
    }

    /**
     * Writes a backup to [uri], chosen by the user with the system file picker. With a [password] the file is
     * encrypted ([BackupCrypto]); the caller keeps and wipes the password, which is never stored.
     */
    suspend fun export(uri: Uri, password: CharArray? = null) {
        val text = BackupCodec.write(snapshot())
        val bytes = withContext(Dispatchers.Default) {
            password?.let { BackupCrypto.encrypt(text, it) } ?: text.toByteArray()
        }
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: throw IOException("no stream")
        }
    }

    /** A file that was read: a [Backup] ready to preview, or encrypted content that needs the password. */
    sealed interface ReadResult {
        class Plain(val backup: Backup) : ReadResult
        class Locked(val bytes: ByteArray) : ReadResult
    }

    /** Reads and validates [uri]; writes nothing. Throws [BackupException]. */
    suspend fun read(uri: Uri): ReadResult {
        val bytes = withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    // One byte over the cap is enough for the codec to refuse the file. An encrypted file is base64,
                    // about a third larger than the backup inside it.
                    val cap = BackupCodec.MAX_BYTES * 2
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    while (out.size() <= cap) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                    out.toByteArray()
                } ?: throw IOException("no stream")
            } catch (e: Exception) {
                // SecurityException: the document provider withdrew access, as in list import.
                if (e !is IOException && e !is SecurityException) throw e
                throw BackupException(listOf("The file could not be read."))
            }
        }
        return if (BackupCrypto.isEncrypted(bytes)) ReadResult.Locked(bytes) else ReadResult.Plain(BackupCodec.parse(bytes))
    }

    /** Decrypts and validates a [ReadResult.Locked] file. Throws [BackupException]; writes nothing. */
    suspend fun unlock(bytes: ByteArray, password: CharArray): Backup = withContext(Dispatchers.Default) {
        BackupCodec.parse(BackupCrypto.decrypt(bytes, password).toByteArray())
    }

    /**
     * Replaces rules, lists, profiles, app and domain rules, reward choices and schedules with [backup] in one
     * transaction, then writes its settings in one DataStore edit. Never changes onboarding or protection (B3).
     * The two stores cannot share a transaction: if the settings write fails, the database stays restored.
     */
    suspend fun restore(backup: Backup): Restored {
        val old = dao.lists().map { it.id }.filter { it != DefaultBlocklist.ID }
        val (fileLists, urlLists) = backup.lists.filterNot { it.isDefault }.partition { it.url == null }
        val ids = dao.replace(backup, urlLists)
        val saved = try {
            store.edit {
                val b = backup.settings
                it[SettingsRepository.THEME_MODE] = b.themeMode.name
                it[SettingsRepository.DNS_PROVIDER] = b.dnsProvider.name
                it[SettingsRepository.LOG_ACTIVITY] = b.logActivity
                it[SettingsRepository.FIREWALL_ENABLED] = b.firewallEnabled
                it[SettingsRepository.BLOCK_UNKNOWN_TRAFFIC] = b.blockUnknownTraffic
                it[SettingsRepository.ACTIVE_PROFILE_ID] = b.activeProfileId
                it[SettingsRepository.AUTO_UPDATE] = b.autoUpdate
                it[SettingsRepository.UPDATE_INTERVAL_HOURS] = b.updateIntervalHours
                it[SettingsRepository.UPDATE_UNMETERED_ONLY] = b.updateUnmeteredOnly
                it[SettingsRepository.PRIMARY_RESOLVER] = b.primaryResolver
                it[SettingsRepository.FALLBACK_RESOLVER] = b.fallbackResolver
                // A manual profile hold referred to the replaced profiles; schedules decide again.
                it[SettingsRepository.MANUAL_PROFILE_UNTIL] = 0
            }
            true
        } catch (e: IOException) {
            false
        }
        // ponytail: downloads live in memory; if the process dies first, those lists stay disabled and empty
        // until the user taps update. A WorkManager job would survive that, at the cost of a dependency.
        val downloads = scope.launch {
            old.forEach { filters.delete(it) } // rows are gone already; this removes their files
            ids.zip(urlLists).forEach { (id, list) ->
                try {
                    filters.update(id)
                    if (list.enabled) filters.setEnabled(id, true)
                } catch (e: ImportException) {
                    // B7: kept, disabled, with the reason, so the user sees it and can try again.
                    lists.setChecked(id, System.currentTimeMillis(), e.error.name)
                }
            }
        }
        return Restored(fileLists.map { it.name }, saved, downloads)
    }
}
