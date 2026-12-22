package app.adzero

import app.adzero.engine.AdCatalog
import app.adzero.engine.AdNetworks
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object RewardModule {
    /** Debug builds also know the test lab's simulated SDK (`docs/m4/test-plan.md` §3); release builds never do. */
    @Provides
    fun adCatalog(): AdCatalog =
        if (BuildConfig.DEBUG) AdCatalog(AdNetworks.families + AdNetworks.LAB) else AdNetworks.catalog
}
