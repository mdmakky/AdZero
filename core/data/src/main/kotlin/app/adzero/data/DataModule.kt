package app.adzero.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

private val Context.settingsStore by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

@Module
@InstallIn(SingletonComponent::class)
internal object DataModule {
    @Provides
    fun settingsStore(@ApplicationContext context: Context): DataStore<Preferences> = context.settingsStore

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AdZeroDatabase =
        Room.databaseBuilder(context, AdZeroDatabase::class.java, "adzero.db").addCallback(DefaultBlocklist).build()

    @Provides
    fun events(db: AdZeroDatabase): EventDao = db.events()

    @Provides
    fun rules(db: AdZeroDatabase): RuleDao = db.rules()

    @Provides
    fun blocklists(db: AdZeroDatabase): BlocklistDao = db.blocklists()

    @Provides
    fun firewall(db: AdZeroDatabase): FirewallDao = db.firewall()

    @Provides
    fun flowEvents(db: AdZeroDatabase): FlowEventDao = db.flowEvents()

    @Provides
    fun profiles(db: AdZeroDatabase): ProfileDao = db.profiles()

    @Provides
    fun stats(db: AdZeroDatabase): StatDao = db.stats()

    @Provides
    fun reward(db: AdZeroDatabase): RewardDao = db.reward()

    @Provides
    fun schedules(db: AdZeroDatabase): ScheduleDao = db.schedules()

    @Provides
    fun backup(db: AdZeroDatabase): BackupDao = db.backup()
}
