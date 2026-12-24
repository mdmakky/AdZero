# System architecture

## 1. System context (C4 level 1)

```mermaid
flowchart TB
    user((Phone owner))
    subgraph phone[Android phone]
        apps[Installed apps]
        adzero[AdZero]
        os[Android: VpnService, usage stats, notifications]
    end
    doh[(DoH or DoT resolver)]
    pub[(Blocklist publishers)]
    net((Internet))

    user -->|configures| adzero
    apps -->|DNS and, in full tunnel, all traffic| adzero
    adzero <--> os
    adzero -->|encrypted lookups| doh
    adzero -->|list downloads| pub
    adzero -->|forwarded connections| net
```

## 2. Module view (C4 level 2)

```mermaid
flowchart TB
    app[":app<br/>navigation, DI root, tiles"]
    subgraph feature[Feature modules]
        direction LR
        f1[home] --- f2[activity] --- f3[filters] --- f4[firewall] --- f5[network]
        f6[privacy] --- f7[reward] --- f8[settings] --- f9[onboarding]
    end
    vpn[":vpn<br/>VpnService and tunnel lifecycle"]
    fw[":firewall<br/>forwarding engine, Kotlin and C"]
    data[":core:data<br/>Room, DataStore, backup"]
    design[":core:design<br/>theme and components"]
    engine[":engine<br/>pure Kotlin: packets, DNS, rules"]

    app --> feature
    app --> vpn
    app --> data
    feature --> design
    feature --> data
    feature --> vpn
    vpn --> engine
    vpn --> fw
    vpn --> data
    fw --> engine
    data --> engine
```

Feature modules do not depend on each other; `:app` connects them. `:engine` has no Android dependency and is tested on the JVM. Not every feature module depends on every arrow shown: the exact edges are in each `build.gradle.kts`.

| Module | Responsibility | Main source lines (approx.) |
|---|---|---|
| `:app`, features | User interface and navigation | 10,100 |
| `:core:data`, `:core:design` | Persistence and design system | 4,800 |
| `:engine` | Protocol and policy logic | 2,100 |
| `:vpn` | Service, lifecycle, health, banking, kill switch | 2,900 |
| `:firewall` | User-space forwarding (lwIP 2.2.1 and Kotlin) | 4,100 |

## 3. Runtime components of the VPN service (C4 level 3)

```mermaid
flowchart LR
    svc[AdZeroVpnService] --> hand[TunnelHandover]
    svc --> retry[RetryPolicy]
    svc --> bank[BankingMonitor]
    svc --> speed[SpeedMeter]
    hand --> loop[TunLoop: DNS-only]
    hand --> sess[FirewallSession: full tunnel]
    sess --> native[Native engine]
    loop --> dns[DnsEngine]
    sess --> gate[DnsGate] --> dns
    dns --> filter[Filter and user rules]
    dns --> up[DoH / DoT client]
    svc --> status[Protection: status flows]
    status --> ui[UI and tiles]
```

## 4. Tunnel modes

| Mode | Routes | Used when |
|---|---|---|
| DNS only | Two virtual DNS addresses | Default: firewall off, lockdown off |
| Open (full) | Everything, all apps allowed | Lockdown on and firewall off |
| Firewall (full) | Everything, per-app verdicts | Firewall on |
| Blocking | Everything, nothing forwarded | Kill switch on and no working tunnel |

Each mode uses its own client address, so connections made through one tunnel are reset when another replaces it. All tunnels allow the same set of applications; Android then swaps the interface inside the same VPN network, without a gap.

## 5. Cross-cutting concerns

- **Concurrency:** Kotlin coroutines. One session coroutine owns every tunnel descriptor.
- **Dependency injection:** Hilt.
- **State:** the service publishes `StateFlow`s; screens only read them.
- **Recovery:** retry with back-off, a 15-minute watchdog job, and receivers for boot and update.
- **Failure policy:** DNS fails closed (no plain-text fallback). The tunnel fails open unless the kill switch or lockdown is on.

## 6. Deployment

A single APK with native libraries for `arm64-v8a` and `x86_64`. There is no server component.

## 7. Technology

| Area | Choice |
|---|---|
| Language | Kotlin 2.4, C for the forwarding engine |
| Interface | Jetpack Compose, Material 3 |
| Persistence | Room 2.8, DataStore |
| Networking | OkHttp 5 (DoH), platform TLS (DoT) |
| Build | Gradle with convention plugins, Android Gradle Plugin 9.5 |
| SDK levels | min 29, target 36, compile 37.1 |
