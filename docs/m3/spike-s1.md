# Spike S1: DNS app attribution in M1 mode, and the self-test name

Date: 22 December 2026. Branch `spike/m3-dns-uid`, based on `m3/main` (`3476cb1`). The code is throwaway and is not merged.

## Summary

| Question | Answer |
|---|---|
| 1. Does `getConnectionOwnerUid` on the DNS packet's 5-tuple return the app's UID in M1 mode? | **Yes, for UDP.** When the lookup runs while the resolver's socket is still open, it returns the app's UID every time: 1,360 of 1,360 on the S20 and 1,000 of 1,000 on the emulator (upstream answers and inline lookups). We never saw UID 1051 (DnsResolver). The S20 shows no `enforce_dns_uid` behaviour. **TCP is unreliable:** 5 of 9 probe connections were attributed. The other 4 returned UID 0. |
| 2. Miss rate with the lookup in parallel | **Upstream answers: 0 %** (0 of 920 on the S20 and 0 of 800 on the emulator, sequential, getaddrinfo included; 0 of 200 in a burst on the S20). **Answers AdZero gives locally** (from `DnsCache`, or blocked): **3–10 % on the S20 and 8–27 % on the emulator** when lookups are sequential. In a burst of 100 at once, the miss rate is 49 % on the S20 and 90 % on the emulator. |
| 3. Added DNS latency | **None measurable** for the parallel lookup. The median moved by −0.3 to +0.5 ms, which is within run-to-run noise, at n = 200 per cell. An inline lookup (on the packet thread) adds about 0.4–0.7 ms to the median for local answers. |
| 4. Does the resolver forward `<random>.adzero-selftest.invalid` to the tunnel? | **Yes, on both devices.** So do `.invalid`, `.test`, `.example`, `.localhost`, `.local` and `.home.arpa`. Keep `<random>.adzero-selftest.invalid`. No fallback name is needed. |
| netd per-network cache | It hides repeats, as expected. A repeat of the same name 3 s later never reached the tunnel (5 of 5 names on both devices). |

**D7 decision (recommended):** run the lookup in parallel, on 2 threads with a queue of 64 and drop on overflow. Never wait for it. Treat −1, an exception and UID 0 as "app not recorded". The miss is not random: it falls on locally answered lookups (cached and blocked), so per-app blocked counts are a lower bound. The UI must say so. **The architecture needs one change:** the UID often arrives *after* `DnsEngine` reports the event (see "Design for V3-1").

## Method

- **Spike hook.** `TunnelProcessor` got a `spikeHook`, called on the packet thread for every UDP DNS query and every TCP SYN, before resolution starts. `vpn/.../SpikeS1.kt` installs it in M1 mode. A broadcast (`app.adzero.S1`, extra `mode`) switches between these modes:
  - **0, off:** no lookup and no logging. This is the latency baseline.
  - **1, parallel and logged:** a `ThreadPoolExecutor` with 2 threads and an `ArrayBlockingQueue(64)`; on overflow the task is dropped and counted. Each lookup logs the name, the UID, the queue wait, the Binder time and whether the engine had already written the reply.
  - **2, inline:** the lookup runs on the packet thread before resolution. This is the accuracy reference, and it shows what an inline lookup costs.
  - **3, parallel and quiet:** the same executor as mode 1, but it only counts UIDs in a map, which is printed when the mode changes. This is the production-like cost.
- **Probe.** The probe got two ops:
  - `lookups`: N lookups one after another, 30 ms apart, each timed from the client side.
  - `burst`: N lookups at once, one thread each.

  Both use either `InetAddress.getAllByName` (getaddrinfo through netd) or `android.net.DnsResolver.query(…, FLAG_NO_CACHE_LOOKUP)`. Both are the system resolver path through netd, not raw sockets.
- **Name sets.** Every name is unique per run.
  - **Upstream:** `u<run>-m<mode>-<k>.example.com`, fresh names that AdZero sends to DoH (NXDOMAIN, which AdZero caches with the SOA negative TTL).
  - **Cached:** the same names again, with `FLAG_NO_CACHE_LOOKUP`, so netd skips its own cache and AdZero answers from `DnsCache`.
  - **Blocked:** `u<run>-…<k>.doubleclick.net`, covered by the bundled StevenBlack list and answered locally by the filter.
- **Order.** Modes were interleaved in batches of 20 (0, 1, 3, 2, then the next block), so drift over time hits every mode equally.
- **Scripts.** `testing/s1/run.sh`, `run-blocked.sh` and `run-burst.sh` produce the data, and `testing/s1/analyze.py` produces the tables. Logcat tags: `S1` for the service and `S1P` for the probe.
- **The "wrong UID" check.** The probe's UID is known (the probe prints it), and every probe name carries the run prefix. Any other UID on a probe name is a wrong attribution. In mode 3 the names are not logged, so a stray system lookup in the same batch cannot be told apart from a wrong UID. Where the counts allowed both, the table says so.

## Devices and builds

| Device | Android | Network | Build |
|---|---|---|---|
| Galaxy S20 `RFCN2001MLV` | 13 (Samsung) | IPv4 Wi-Fi; Private DNS `opportunistic` (not changed) | `:app` debug from the spike branch; probes a and b (debug) |
| Emulator `adzero_api35` (emulator-5554, already running and shared) | 15 | Emulator Wi-Fi, IPv6 present; Private DNS `opportunistic` | same |

AdZero ran in M1 mode (firewall off, routes only to `10.215.173.2/32` and `fd4a:6f3c:91d2::2/128`), with the default DoH upstream. On the S20 the resolver sent only A queries. On the emulator it sent A and AAAA queries.

## Results

### Q1: attribution, UDP through the system resolver (mode 1, logged, sequential)

| Device | Path | Lookups at the tunnel | App UID | 1051 | −1 | Other UID |
|---|---|---|---|---|---|---|
| S20 | getaddrinfo, probe a (UID 10432) | 100 (run 1) + 100 (run 2) | 200 | 0 | 0 | 0 |
| S20 | getaddrinfo, probe b (UID 10433) | 100 + 100 | 200 | 0 | 0 | 0 |
| S20 | DnsResolver, upstream | 120 + 200 | 320 | 0 | 0 | 0 |
| S20 | inline (mode 2), upstream + cached | 240 + 400 | 640 | 0 | 0 | 0 |
| Emulator | getaddrinfo, probe a (10301), A + AAAA | 200 | 200 | 0 | 0 | 0 |
| Emulator | getaddrinfo, probe b (10208), A + AAAA | 200 | 200 | 0 | 0 | 0 |
| Emulator | DnsResolver, upstream | 200 | 200 | 0 | 0 | 0 |
| Emulator | inline (mode 2), upstream + cached | 400 | 400 | 0 | 0 | 0 |

Background lookups from other apps on the S20 were attributed to their own UIDs, for example Instagram's hosts to 10498 and Facebook's to 10153 or 10061. No lookup was attributed to 1051 on either device, so the S20 shows **no sign of an OEM `enforce_dns_uid`** that would send every lookup to the resolver's UID.

**TCP** (raw `Socket.connect` to `10.215.173.2:53`, not through the resolver; the probe closes right after connecting; lookup on the SYN):

| Device | Connects | App UID | UID 0 |
|---|---|---|---|
| S20 | 6 (two runs of 3) | 4 | 2 |
| Emulator | 3 | 1 | 2 |

Likely cause, not proven: the probe closes at once, so by the time the lookup runs, the socket is in TIME_WAIT, which has no owner, and the kernel reports UID 0. A real DNS-over-TCP client keeps the socket open until it has the reply, so it may do better. The resolver's own TCP fallback, after a truncated answer, was **not tested**.

### Q2: miss rate of the parallel lookup

Sequential lookups, 30 ms apart. Miss means −1, an exception or a wrong UID. "Engine reply first" counts the lookups that finished after AdZero had already written the reply.

| Device | Answer source | Mode | n | Correct | Miss | Miss rate | Engine reply first | Binder lookup ms, median / p95 / max | Queue wait ms, median / p95 |
|---|---|---|---|---|---|---|---|---|---|
| S20 | upstream | 1 | 320 | 320 | 0 | 0 % | 0 | run 2: 0.86 / 1.95 / 3.5; run 1: 1.26 / 3.41 / 6.5 | run 2: 0.39 / 0.65 |
| S20 | upstream | 3 | 200 | 200 | 0 | 0 % | — | — | — |
| S20 | DnsCache | 1 (run 1) | 120 | 114 | 6 (−1) | 5.0 % | 112 | 1.22 / 2.48 / 12.1 | 0.47 / 0.64 |
| S20 | DnsCache | 1 (run 2) | 200 | 187 | 13 (−1) | 6.5 % | 171 | 0.86 / 1.42 / 2.8 | 0.40 / 0.71 |
| S20 | DnsCache | 3 | 200 | 190 | 9 (−1) + 1 (0 or 10232, see the method) | 5.0 % | — | — | — |
| S20 | blocked | 1 | 100 | 90 | 10 (−1) | 10 % | 94 | 2.02 / 5.05 / 6.9 | 0.48 / 1.24 |
| S20 | blocked | 3 | 100 | 97 | 2 (−1) + 1 (UID 0) | 3 % | — | — | — |
| Emulator | upstream | 1 | 200 | 200 | 0 | 0 % | 0 | 0.32 / 2.23 / 4.6 | 0.13 / 2.02 |
| Emulator | upstream | 3 | 200 | 200 | 0 | 0 % | — | — | — |
| Emulator | DnsCache | 1 | 200 | 153 | 47 (−1) | 23.5 % | 138 | 0.36 / 0.90 / 4.0 | 0.14 / 0.71 |
| Emulator | DnsCache | 3 | 200 | 146 | 54 (−1) | 27 % | — | — | — |
| Emulator | blocked | 1 | 100 | 86 | 14 (−1) | 14 % | 81 | 0.37 / 1.14 / 2.3 | 0.13 / 0.48 |
| Emulator | blocked | 3 | 100 | 92 | 8 (−1) | 8 % | — | — | — |
| both | any | 2 (inline) | 1,040 | 1,040 | 0 | 0 % | n/a | S20 0.80 / 1.35; emulator 0.33 / 0.76 | — |

The engine's own reply time for local answers, from packet to write: median 1.0–1.9 ms on the S20 and 0.37 ms on the emulator. A cached or blocked reply is usually written before the Binder lookup ends. The lookup still succeeds most of the time, because netd keeps its socket open for a short while after the reply arrives. Upstream answers take 18–30 ms, so the lookup always wins the race. The miss is larger on the emulator because its engine reply is about 3 times faster.

**Burst of 100 lookups at once** (mode 1, run twice, so n = 200 per row):

| Device | Answer source | Correct | Miss | Dropped (queue full) | Queue wait ms, median / p95 | Binder lookup ms, p95 / max |
|---|---|---|---|---|---|---|
| S20 | upstream | 200 | 0 | 0 | 0.23 / 2.29 | 2.5 / 6.1 |
| S20 | DnsCache | 102 | 97 (−1) + 1 (UID 0) | 0 | 0.34 / 2.72 | 3.2 / 6.7 |
| Emulator | upstream | 156 | 44 (−1) | 0 | 44.2 / 179.8 | 22.0 / 89.3 |
| Emulator | DnsCache | 20 | 175 (−1) | 5 | 33.9 / 74.3 | 11.3 / 47.8 |

The S20's 2 threads keep up with the burst; the misses there come from the reply race alone. On the emulator, Binder calls slow down under load and the queue grows. Even then, it dropped only 5 of 400 tasks. A larger pool was **not tested**. Since the Binder calls themselves slowed down under load (p95 11–22 ms), more threads may not help.

### Q3: added DNS latency, as the client app sees it

Client-side time per lookup, through `DnsResolver` with `FLAG_NO_CACHE_LOOKUP`, sequential. Times are in ms, median / p95.

| Device | Answer source | n per mode | 0 (off) | 1 (parallel, logged) | 3 (parallel, quiet) | 2 (inline) |
|---|---|---|---|---|---|---|
| S20, run 2 | DnsCache | 200 | 7.4 / 9.5 | 7.4 / 10.0 | **7.1 / 9.4** | 8.1 / 10.5 |
| S20, run 2 | upstream | 200 | 28.1 / 40.6 | 26.7 / 35.9 | **27.7 / 40.1** | 28.9 / 38.8 |
| S20, run 1 | DnsCache | 120 | 7.3 / 11.8 | 8.2 / 11.9 | — | 9.2 / 12.2 |
| S20, run 1 | upstream | 120 | 29.8 / 53.4 | 30.4 / 44.0 | — | 33.7 / 53.0 |
| S20 | blocked | 100 | 12.1 / 16.9 | 12.9 / 16.6 | **12.4 / 16.3** | — |
| Emulator | DnsCache | 200 | 1.8 / 3.5 | 2.0 / 4.6 | **1.9 / 4.3** | 2.2 / 4.7 |
| Emulator | upstream | 200 | 19.1 / 37.8 | 19.0 / 31.6 | **18.4 / 35.4** | 19.8 / 37.1 |
| Emulator | blocked | 100 | 2.2 / 6.9 | 2.2 / 6.3 | **2.2 / 5.1** | — |

- The production-like mode 3 is within noise of mode 0 everywhere: −0.4 to +0.3 ms on the median.
- Run 1 on the S20 had fewer samples and no quiet mode. It showed +0.9 ms for logged mode 1 on cached answers, which run 2 did not repeat. Treat that as noise, or as the cost of per-query logging. The production code must not log per query.
- The inline lookup adds about 0.4–0.9 ms to the median on cached answers, which matches the Binder time.

### Q4: which names reach the tunnel (getaddrinfo from the probe, mode 1 log)

Each name was `st<run>.<zone>`:

| Zone | S20, Android 13 | Emulator, Android 15 |
|---|---|---|
| `adzero-selftest.invalid` | reached the tunnel (A), UID = probe | reached the tunnel (A + AAAA), UID = probe |
| `invalid` | reached | reached |
| `test` | reached | reached |
| `example` | reached | reached |
| `localhost` | reached | reached |
| `local` | reached | reached |
| `home.arpa` | reached | reached |
| `selftest.adzero.app` | reached | reached |
| `adzero-selftest.example.com` | reached | reached |

Neither resolver answers any special-use name itself (RFC 6761 allows it, but does not require it). That held on both devices and in both runs on the S20.

The probe's own lookups for these names failed with NXDOMAIN, because AdZero sent them upstream. The self-test (E3-4) will answer the zone locally instead.

### netd's cache

The same name was looked up through getaddrinfo twice, 3 s apart, to get past libcore's 2-s cache. Only the first lookup reached the tunnel: 5 of 5 names on the S20, and 5 of 5 on the emulator (A + AAAA each). netd's per-network cache hides repeat lookups, including negative answers. So any per-app count from M1 or firewall mode counts the lookups that reached AdZero, not the lookups apps made.

## Design for V3-1 (recommended)

1. **Parallel, never inline.** On a UDP DNS packet or a TCP SYN, `TunnelProcessor` submits the owner lookup to a `ThreadPoolExecutor(2, 2, queue = ArrayBlockingQueue(64))` with a discard policy that counts drops. It does this **before** handing the query to the engine, so the lookup gets a head start; that is what the spike did. It never waits for the result. There is no logging per query.
2. **The UID usually arrives after the event.** For local answers, the engine reports its `DnsEvent` before the lookup ends, in 81–94 % of cases. So `DnsEngine.handle(query, uid: Int?)`, which expects the UID when the call is made, does not fit M1 mode. Recommended: the processor passes a small slot (an `AtomicInteger` that starts as "pending"), the engine puts the slot in the event, and `PrivacyStats` reads it when it batches, every 2 s. Every lookup took far less than that: at most 12 ms when sequential, and 89 ms in the emulator burst. A slot still "pending" at batch time counts as not recorded. Firewall mode passes a slot that is already filled, from `DnsGate`. This is a small change to the Task 0 interface (`DnsEvent.uid`), and lane E3/V3 should agree on it.
3. **What counts as unknown.** −1, an exception, a dropped task, a slot still pending, and **UID 0** all mean "app not recorded". UID 0 appeared as a wrong value: for TCP connections already closed, and at least once for a UDP probe query. 1051, if it ever appears, is "Android system (DNS resolver)", as the README says.
4. **What the UI says.** Per-app DNS counts are a lower bound, for two reasons:
   - Android's cache answers repeats without asking AdZero.
   - In "M1 mode" (the protection without the app firewall), some lookups AdZero answers itself (blocked or cached) have no app recorded: about 3–10 % on the S20, more when many lookups happen at once.

   Show the unattributed share as "App not recorded". Do not spread it across apps.
5. **TCP DNS.** Attribute it on the SYN, the same way. It is rare (truncated answers only), and the spike saw UID 0 for closed sockets, so the same "not recorded" rule covers it.
6. **Do not raise the pool size by default.** The S20 kept up with a burst of 100 on 2 threads. Under load, the emulator's limit was the Binder time, not the thread count. A larger pool was not measured.

D7 holds as approved: no latency was added, and the miss rate is small and shown in the UI. An alternative that would close the gap is to hold local answers until the lookup ends (about 1 ms on the S20). D7 rules it out, and the inline numbers show it would cost 0.4–0.9 ms on the median.

## Self-test name (recommended)

**`<random>.adzero-selftest.invalid`.** The resolver forwarded it to the tunnel on Android 13 (Samsung) and Android 15, with the requesting app's UID. If AdZero is not in the path, the name leaks to nobody who owns it: the upstream returns NXDOMAIN from the root. A name under `adzero.app` or another real domain would reveal the check to that domain's name servers, and it is not clear who owns `adzero.app`. No fallback name is needed on the devices tested.

Because netd caches the answer, the random label must be new for every run (or the answer TTL must be 0). If a resolver ever stops forwarding `.invalid`, the check sees no lookup. It must then report "could not check", not "filter not in path". E3-4 and V3 should build it that way.

## Not measured, and why

- **Private DNS in strict mode** (a hostname). We expect netd to send DoT straight to that host, outside the tunnel's routes, so the self-test would correctly fail. It was not tested: the owner's S20 settings must not change, and the emulator is shared.
- **The resolver's own TCP fallback** (a truncated answer). Only raw TCP connects were tested.
- **IPv6 DNS packets** (to `fd4a:…::2`). The spike log does not record which virtual DNS address a query was sent to, so it was not checked whether any came over IPv6.
- **Other OEMs, and Android 14 or 16.** Only the two devices above were tested.
- **A thread pool larger than 2.** Not tried (see Design, point 6).
- **Wrong-UID attributions to another app**, separately from misses, in the quiet mode. Mode 3 does not log names, so one UID 0 or 10232 entry in a batch of 21 on the S20 could not be assigned to the probe or to a stray lookup. Every logged mode (1 and 2) had **zero** attributions to the wrong app on probe names, apart from the UID 0 cases above.
- **Battery or CPU cost** of the lookups. Not measured. Each lookup is one Binder call of about 1 ms on the S20.
- **Mobile data.** The S20 has none.

## Cleanup

- **S20:** `app.adzero`, `app.adzero.probe.a` and `app.adzero.probe.b` were uninstalled, and `/sdcard/u.xml` was removed. Afterwards there was no `tun0`, `ping 8.8.8.8` and `ping google.com` both answered, and Private DNS was still `opportunistic`.
- **Emulator:** `app.adzero` was uninstalled. The probes a and b were there before the spike, so they were reinstalled from the `m3/main` source. The emulator was not started by the spike, so it was left running.
