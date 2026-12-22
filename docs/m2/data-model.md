# M2 data model: per-app firewall

Status: draft for review. Nothing here is in the build. The entities are in [`draft/FirewallEntities.kt`](draft/FirewallEntities.kt). The domain types and the policy snapshot are in [`draft/FirewallDomain.kt`](draft/FirewallDomain.kt).

Source of truth for capabilities: [`spike/REPORT.md`](../../spike/REPORT.md). Every rule below can be enforced at **flow start** with what the spike proved. Some inputs, such as the network type and the screen state, can change during a flow. When they change, the forwarder re-evaluates open flows (see "Enforcement contract").

## Where things live

This follows the M1 split exactly. No new modules are needed for data.

| Piece | Module | M1 precedent |
|---|---|---|
| Room entities, DAOs, migration | `:core:data` (`Database.kt`, or a new `Firewall.kt` beside it) | `Event`, `Rule`, `Blocklist` |
| Scalar settings (firewall on, unknown traffic, active profile) | `:core:data` `SettingsRepository` (DataStore) | `logActivity`, `protectionWanted` |
| Repository that compiles rules into an immutable snapshot | `:core:data` `FirewallRepository`, a concrete `@Singleton` class | `FilterRepository.filter: Flow<Filter>` |
| Immutable policy snapshot and its evaluation | `:engine` (pure JVM, so it is unit tested without Android) | `Filter`, `DomainSet` |
| Bounded flow log writer | `:core:data` `FlowLog` | `EventLog` |
| Installed-app catalogue (PackageManager) | `:core:data` `InstalledApps` | `FilterRepository` already takes `@ApplicationContext` |

M1 has no repository interfaces, so none are added here. `FilterRepository` and `EventLog` are concrete classes, and the firewall classes follow them.

## Key decision: rules are keyed by package name, enforced by UID

| Option | For | Against |
|---|---|---|
| Key by UID | It is what `getConnectionOwnerUid` returns | UIDs are reassigned when an app is uninstalled. A reinstall gets a new UID, so the rule is lost. A later, unrelated app can get the old UID and inherit the rule. |
| **Key by package name (chosen)** | Stable across reinstall and update. It is what users recognise. It also survives backup and restore (M5) to another device, where UIDs differ. | Needs a package-to-UID map, and shared UIDs need a merge rule |

How it works:

- `FirewallRepository` combines the rule rows with `InstalledApps` (package name, UID, label, system flag). It compiles them into `FirewallPolicy`, a `Map<uid, blockMask>`.
- The VPN service holds the policy in a `@Volatile` field. The forwarder reads it per new flow in O(1), without touching Room or Binder. Today `getConnectionOwnerUid` is the only Binder call per flow.
- **Shared UID** (`sharedUserId`, many system packages): all packages that map to one UID form one `AppGroup`. The UI shows the group, writes the same rule to every package in it, and says that they cannot be separated. If the rows still disagree (for example after a restore, or after a package joins the group), the snapshot takes the **union of block bits**: the strictest rule wins. The UI shows "Rules differ inside this group".
- **UID reuse:** the snapshot is rebuilt on every package add, remove or replace while the VPN runs (see "Install and uninstall"). Between an install and the rebuild, a new app that reuses a removed app's UID would get the removed app's mask. The window is the time to rebuild one map (milliseconds). Accepted, and covered by a test.

## Tables (database version 1 to 2)

Current schema (`core/data/schemas/app.adzero.data.AdZeroDatabase/1.json`, version 1): `event(id, time, domain, type, outcome)`, `rule(domain PK, allow)` and `blocklist(id, name, url, enabled, domains, updatedAt)`. There are no indices.

### `firewall_profile`

| Column | Type | Notes |
|---|---|---|
| `id` | INTEGER PK autoincrement | `1` is the default profile, created by the migration and by `onCreate` |
| `name` | TEXT NOT NULL | |
| `blockUnruled` | INTEGER NOT NULL (bitmask) | Applies to apps that have no row in this profile. `0` means allow everything. See the mask bits below. |

A profile holds: a name, the default for apps without a rule, and one rule row per package. Global switches are not part of a profile: firewall on or off, unknown-traffic policy, logging and DNS settings.

> Open question P1. The spec schedules **profiles for M3** (module 11). This proposal creates the table and one default profile in M2, so that M3 needs no change to the rule key. The profile-switching UI is designed in `ui-plan.md` but should ship in M3 unless the spec is changed.

### `app_rule`

| Column | Type | Notes |
|---|---|---|
| `profileId` | INTEGER NOT NULL, FK to `firewall_profile.id` ON DELETE CASCADE | |
| `packageName` | TEXT NOT NULL | |
| `blockWifi` | INTEGER NOT NULL | Wi-Fi and other non-cellular networks (Ethernet, USB, Bluetooth). See open question N1. |
| `blockMobile` | INTEGER NOT NULL | Cellular |
| `blockRoaming` | INTEGER NOT NULL | Only takes effect on cellular while roaming. Redundant if `blockMobile` is set. |
| `blockScreenOff` | INTEGER NOT NULL | Blocks while `PowerManager.isInteractive()` is false |
| `updatedAt` | INTEGER NOT NULL | For "recently changed" sorting and restore |

- PK `(profileId, packageName)`.
- Index `(packageName)` for "which profiles mention this app". `profileId` leads the PK, so SQLite can use the PK index for the cascade. If Room's compile-time "foreign key not indexed" warning still fires, add an explicit `(profileId)` index. Check this at integration.
- A row with all four flags false is deleted, not kept. "No row" means "follows the profile default". This keeps one meaning per state.
- "Blocked completely" means `blockWifi && blockMobile`. Roaming and screen-off are then irrelevant, and the UI collapses them.

### `flow_event` (bounded connection log)

| Column | Type | Notes |
|---|---|---|
| `id` | INTEGER PK autoincrement | |
| `time` | INTEGER NOT NULL | Wall clock, ms |
| `uid` | INTEGER NOT NULL | `-1` = unknown |
| `packageName` | TEXT NULL | Resolved when written, so the row still has a name after uninstall. Null for unknown UIDs, system UIDs without a package, and shared-UID groups (the UI shows the group). |
| `protocol` | INTEGER NOT NULL | 6 TCP, 17 UDP. DNS flows to the virtual DNS address are logged in `event`, not here. |
| `remoteAddress` | TEXT NOT NULL | Numeric IP literal. See open question L1. |
| `remotePort` | INTEGER NOT NULL | |
| `network` | TEXT NOT NULL | `WIFI`, `MOBILE`, `OTHER`, `NONE` |
| `verdict` | TEXT NOT NULL | `FlowVerdict` enum name, as `event.outcome` is stored |

- Index `(uid, time)`: per-app "recent connections", and the "recently active" sort (`SELECT uid, MAX(time) … GROUP BY uid`).
- Bounds are the same as `EventLog`: **5,000 rows and 7 days**. They are enforced in the same `insertAndTrim` transaction on every batch. The same `logActivity` setting turns it off, and "Clear" clears both logs.
- **Nothing else is stored.** No payload, no SNI, no URL, no byte counts per flow. One row is written per new flow, not per packet. Under load the writer drops the oldest unsaved rows, as `EventLog` does (`Channel(1024, DROP_OLDEST)`). A forwarding thread never waits for the disk.

> Open question L1. `PRODUCT_SPEC.md` rule 3 says logs hold "domain, app, verdict and time". A remote IP and port are connection metadata, not payload, but they are not on that list. Either amend the spec to "domain or remote address", or drop `remoteAddress` and `remotePort` and show only counts per app. There is a cheaper middle option: show the domain by correlating with recent DNS answers for that UID. This is not proposed for M2 because it needs an IP-to-name cache in the engine.

### `event` (existing): add `uid INTEGER NULL`

The spike showed that DNS queries reach the tunnel tagged with the asking app's UID (DnsResolver). Adding a nullable `uid` gives the per-app DNS activity that the spec schedules for M2 (module 8). Existing rows stay null and are shown as "app not recorded".

- `uid = 1051` means the resolver's own traffic: Private DNS (DoT), or OEM `enforce_dns_uid`. It is shown as "Android DNS resolver", never as an app.
- To fill it, `DnsEvent` (`:engine`) needs a `uid` field. That is a small M1 code change, made during integration, not here.

## Settings (DataStore, `SettingsRepository`)

| Key | Type | Default | Why here and not in Room |
|---|---|---|---|
| `firewall_enabled` | Boolean | `false` | Global switch. Read together with `protectionWanted`. Proposed: when it is off, the service establishes M1's DNS-only tunnel, so there is no forwarding CPU cost and no ICMP refusal. Changing it re-establishes the tunnel (routes are fixed at `establish()`). Open question T1: is a tunnel rebuild acceptable on toggle? Its duration has not been measured, and connections open at the time are reset. |
| `block_unknown_traffic` | Boolean | `false` (allow) | Applies to UID `-1`. The spike measured 1 unknown in 140 flows on the S20. Blocking by default could break an app for no visible reason. Allowed unknown flows are counted and logged as `ALLOWED_UNKNOWN`, so the user sees them. |
| `active_profile_id` | Long | `1` | A Room flag would need a "one active row" constraint. A single DataStore value cannot have two active profiles. If the stored ID has no row, profile `1` is used. |

## Mask bits (shared by entity flags and the snapshot)

| Bit | Value | Meaning |
|---|---|---|
| `WIFI` | 1 | Block on Wi-Fi and other non-cellular networks |
| `MOBILE` | 2 | Block on cellular |
| `ROAMING` | 4 | Block on cellular while roaming |
| `SCREEN_OFF` | 8 | Block while the device is not interactive |

## Migration plan: version 1 to 2

1. Add `FirewallProfile`, `AppRule` and `FlowEvent` to `@Database(entities = …)`. Add `uid` to `Event`. Set `version = 2`.
2. Use `autoMigrations = [AutoMigration(from = 1, to = 2, spec = SeedDefaultProfile::class)]`. Every change is additive (new tables, one new nullable column), which AutoMigration supports. Schemas are already exported (`ksp { arg("room.schemaLocation", …) }`), which AutoMigration requires. See [Room: migrating database versions](https://developer.android.com/training/data-storage/room/migrating-db-versions).
3. `SeedDefaultProfile.onPostMigrate` inserts profile `1`. `DefaultBlocklist.onCreate` (fresh installs) also inserts it. The callback does **not** run on upgrade, so the migration has to seed the row too.
4. Commit `schemas/…/2.json` together with the change.
5. A migration test (`MigrationTestHelper`) needs `room-testing` and the schemas as androidTest assets in `core/data/build.gradle.kts`. That build change is made during integration, not in this prep branch.

No destructive fallback. `fallbackToDestructiveMigration` would wipe the user's DNS rules and imported lists.

## Install, uninstall and UID changes

| Event | Handling | Platform basis |
|---|---|---|
| App installed or updated while the VPN runs | A runtime receiver registered by the service handles `ACTION_PACKAGE_ADDED`, `ACTION_PACKAGE_REMOVED` and `ACTION_PACKAGE_REPLACED`, with data scheme `package`. It triggers a snapshot rebuild. | Runtime registration is not affected by the Android 8 manifest limits. Only `ACTION_PACKAGE_FULLY_REMOVED` is exempt for manifest receivers ([broadcast exceptions](https://developer.android.com/guide/components/broadcast-exceptions)). |
| App installed while the VPN is off | Nothing to do. The snapshot is built when the service starts. | |
| App uninstalled | Its `app_rule` rows are **kept**. If the user reinstalls a blocked app, it is still blocked. The app list shows such rows under "Not installed", with a remove action. | Avoids a manifest receiver altogether |
| Update with `EXTRA_REPLACING` | Same UID, same package. Rebuild anyway, because it is cheap. | [`Intent.EXTRA_REPLACING`](https://developer.android.com/reference/android/content/Intent#EXTRA_REPLACING) |
| UID reused by a new package | Covered by the rebuild on `PACKAGE_ADDED`. The window is accepted (see above). | |
| Work profile or secondary user | Out of scope. The VPN and `getConnectionOwnerUid` apply to the current user only ("SecurityException if the caller is not the active VpnService for the current user", [ConnectivityManager](https://developer.android.com/reference/android/net/ConnectivityManager#getConnectionOwnerUid(int,%20java.net.InetSocketAddress,%20java.net.InetSocketAddress))). Open question U1: confirm on a device with a work profile that its apps' traffic never reaches AdZero's tunnel. | |

## Package visibility

The firewall must name every UID that sends traffic, including apps without a launcher icon.

| Option | Covers | Notes |
|---|---|---|
| `<queries><intent>` with `MAIN` + `LAUNCHER` | Launchable apps only | Headless and background-only packages appear as "Unknown app (UID 10xxx)" |
| **`QUERY_ALL_PACKAGES` (proposed for the APK and F-Droid builds)** | Every package | A normal permission. The Android docs list "Security apps" and "Device management apps" as appropriate uses ([package visibility](https://developer.android.com/training/package-visibility/declaring#all-apps)). |

- Distribution is direct APK and F-Droid (`PRODUCT_SPEC.md`), so Play's policy does not apply today.
- Play's [QUERY_ALL_PACKAGES policy](https://support.google.com/googleplay/android-developer/answer/10158779) lists "device search, antivirus apps, file managers, and browsers" as permitted uses. Firewalls and VPNs are not named. A future Play edition would therefore need the `<queries>` fallback, and the UI copy already supports "Unknown app".
- Open question V1. Check that `PackageManager.getPackagesForUid` is filtered by package visibility (the expected behaviour) on API 30+. If it is not filtered, the `<queries>` option is enough for naming.

## Enforcement contract (what the forwarder must do with the snapshot)

1. **New flow.** Look up the UID (spike path), then `policy.decide(uid, state)`. Blocked TCP gets a RST at the SYN. Blocked UDP gets ICMP admin-prohibited. Blocked DNS gets `REFUSED`. This is unchanged from the spike.
2. **The policy or the state changes**: a new snapshot, the screen turns off or on, the network type changes, or roaming starts or ends. Re-evaluate every open flow. Abort flows that are now blocked, with a RST to the app. This is possible because AdZero owns both halves of every splice. Without this step, "block when screen off" would not apply to a long-lived socket opened earlier. The spike's `Forwarder` already aborts flows (`abort(f, notifyApp)`). It needs to store `uid` per flow to do this.
3. **State source.** The network kind must be the network the protected sockets actually use. Today that is the system default network. Spike risk 2 proposes binding protected sockets to the tracked underlying network. Do that, and the policy input equals the egress network by construction.
