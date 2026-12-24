# Performance report

All figures are from a Samsung Galaxy S20 (Android 13) unless stated otherwise.

## 1. DNS latency (release build, DNS-only mode, N = 100, milestone M5)

| Lookup | Median | p95 | p99 |
|---|---|---|---|
| Sent upstream | 44 ms | 91 ms | 155 ms |
| Blocked locally | 7 ms | 11 ms | 15 ms |

```mermaid
xychart-beta
    title "DNS latency in ms"
    x-axis ["upstream median", "upstream p95", "blocked median", "blocked p95"]
    y-axis "ms" 0 --> 100
    bar [44, 91, 7, 11]
```

## 2. Memory in the background (release build, PSS)

| Lists | Names | PSS |
|---|---|---|
| Default | 92k | 64.7 MB |
| Default and Multi Pro | 332k | 67.1 MB |
| Default, Multi Pro and TIF medium | 616k | 69.0 MB |

```mermaid
xychart-beta
    title "Background PSS by list size"
    x-axis ["92k names", "332k names", "616k names"]
    y-axis "MB" 0 --> 80
    bar [64.7, 67.1, 69.0]
```

The goal of 60 MB is not met.

## 3. CPU (debug build with live speed on, 2026-12-24)

| Condition | Share of one core | Window |
|---|---|---|
| Screen on, idle | 1.2 % | 40 s |
| During a 25 MB download | 4.9 % | 15 s |
| Screen off | 1.1 to 1.4 % | 45 to 61 s |

With the screen off, CPU time was spread over activity-log writes, coroutine work, Android's runtime compiler and DNS handling. The download passed outside the tunnel or through it according to the settings in use, which were not recorded for this run.

A debug build is slower and larger than a release build (it used 125 to 137 MB PSS in this session), so these figures are upper indications and are not comparable with section 2.

## 4. Firewall throughput cost (milestone M2)

9 to 14 ms of CPU per MiB for bulk TCP, within the 20 ms target.

## 5. Battery

**Not measured.** From CPU time alone the cost is expected to be small; this is an estimate. A measurement over several hours on battery is required before release.
