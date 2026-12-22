package app.adzero.data

import androidx.room.Entity
import androidx.room.Index
import app.adzero.engine.Category

/**
 * Lookups of one domain by one app on one day, blocked or not. Counts only: no time of day, no payload.
 * Counts are lower bounds, because Android answers repeat lookups from its own cache.
 */
@Entity(
    tableName = "domain_stat",
    primaryKeys = ["day", "domain", "uid", "blocked"],
    // ponytail: no separate (day) index; the primary key starts with day and serves those reads.
    indices = [Index("uid", "day")],
)
data class DomainStat(
    /** Days since the epoch, in local time. */
    val day: Int,
    val domain: String,
    /** [NO_UID] when the app was not recorded. */
    val uid: Int,
    val category: Category?,
    val blocked: Boolean,
    val count: Int,
) {
    companion object {
        const val NO_UID = -1
    }
}

// Read models. The UI lanes build their screens against these; PrivacyStats and ProfileRepository return them.

/** Lookups on one day for one category, blocked or allowed. */
data class DayTotal(val day: Int, val category: Category?, val blocked: Boolean, val count: Long)

/** One domain over a range of days. [apps] counts recorded apps only. */
data class DomainCount(val domain: String, val category: Category?, val blocked: Boolean, val count: Long, val apps: Int)

/** One app over a range of days. [uid] may be [DomainStat.NO_UID]. */
data class AppCount(val uid: Int, val allowed: Long, val blocked: Long, val trackers: Long, val domains: Int)

/** One domain on one day for one app. */
data class DomainDay(val day: Int, val uid: Int, val blocked: Boolean, val count: Long)

/** A profile as the list and the switch sheet show it. */
data class ProfileSummary(
    val id: Long,
    val name: String,
    val template: ProfileTemplate,
    val blockUnruled: Int,
    val appRules: Int,
    val domainRules: Int,
    val active: Boolean,
)
