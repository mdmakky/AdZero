# Spike S2: the allowance on the DNS path (R2) and TTL 0 under Android's DNS cache (R9)

Date: 22 December 2026. Branch `spike/m4-allowance`, based on `main` (`af05f77` plus the approval note `7b51109`). The spike code is commit `6fd492d`. It is throwaway and is not merged.

## Summary

| Question | Answer |
|---|---|
| Q1a. Does Android's resolver give app A's answer to app B? | **Yes, on both devices.** netd's cache is shared across apps on the VPN network. B's lookup within the TTL reached AdZero **0 of 20 times**, through both `getaddrinfo` and `DnsResolver`. So did B's lookup 3 s later. A's own repeats were answered by netd as well. With `getaddrinfo`, libcore's per-process cache answered first. |
| Q1b. Does TTL 0 stop that? | **Yes, on both devices.** With TTL 0, every lookup by the other app reached AdZero: 20/20 at once and 20/20 after 3 s, on both APIs and both devices. When A and B asked at the same moment, both apps' queries reached AdZero in 20 of 20 trials. The only same-name lookup that did not reach AdZero was **A's own repeat within about 1 s through `getaddrinfo`** (0/20). libcore's per-process cache answered it, and that cache is never shared with another app. |
| Q1c. A block given to B, then A (allowed) asks | **A gets B's cached block** until the 10-s `BLOCKED_TTL` runs out. Median time until A reaches AdZero: S20 10.45 s (`getaddrinfo`) and 9.71 s (`DnsResolver`); emulator 10.26 s and 9.98 s. With the block at TTL 0, A got through on its first try: median 0.29–0.33 s on the S20 and 0.11–0.12 s on the emulator. That time is mostly the adb round trip between the two probe calls. |
| Q2. R2(a) wait for the UID, sequential lookups | **Within the gate on both devices.** Engine-side wait: S20 median 1.60 ms, p95 4.54 ms, p99 7.42 ms; emulator 0.63 / 1.12 / 1.49 ms. Client-side added time is at most +1.51 ms median and +1.64 ms p95. Timeouts: 0 of 1,200 per device. Wrong-UID allowances: 0. Askers drops: 0. Cell (iv) was within 0.10 ms of baseline. |
| Q2. R2(a) wait, burst (both probes at once) | **Outside the gate on both devices.** S20 wait p95 was 5.31 and 7.35 ms in run 1, and 3.34 and 6.04 ms in run 2. The emulator's wait reached median 9–10 ms, p95 16–24 ms and p99 25–26 ms. On the emulator, the Askers queue dropped lookups, and **44 of 400 lookups by the allowed app were blocked** (11 %), because its UID came back as −1. There were no timeouts and no wrong-UID allowances. |
| Q3. Delay from allowance start to the first allowed answer | **About 10 s**, as expected from `BLOCKED_TTL`. S20: median 10.20 s, p95 10.57 s, max 10.92 s (`getaddrinfo`); 9.51 / 10.12 / 10.54 s (`DnsResolver`). Emulator: 10.26 / 10.28 / 10.28 s and 9.81 / 10.02 / 11.07 s. n = 20 per row. |

**Verdicts against the gate:**
- **R2(a): NO-GO → R2(b).** The sequential cells pass on both devices. The burst cells fail the p95 ≤ 5 ms limit on both devices (S20 up to 7.35 ms, emulator up to 23.7 ms). On the emulator, the burst also fails the 2 ms median limit and blocks some lookups by the allowed app. The gate makes no exception for bursts, and apps do look up many names at once, for example on launch or when an ad SDK starts.
- **R9: GO.** No TTL-0 answer was ever served to another app from a cache: 0 of 160 cross-app lookups on each device, and 0 of 20 concurrent pairs. Two leak windows remain, and both are documented, not engineered:
  - libcore's cache inside the allowed app's own process. It is per process, so another app never gets it.
  - The answer TTL itself, if a later design gives an allowed answer more than 0 s.

## Method

- **Spike engine.**
  - `SpikeS2` (engine) holds the flags, set by `am broadcast -a app.adzero.S2 -p app.adzero` with these extras: `allow` (a comma-separated list of UIDs, or `none`), `ttl0` and `blockTtl0`.
  - A name with a label `s2l` acts as **"blocked by an ads list and liftable"**.
    - With an empty allowance map, it is blocked at once (TTL 10).
    - Otherwise, `resolve` waits for the asker's UID for up to 50 ms. If the UID is in the map, the query is forwarded as usual and the answer gets TTL 0. If not, or on a timeout, the answer is blocked.
  - A name with a label `s2q` is forwarded as usual. With `ttl0` set, its answer gets TTL 0.
  - `blockTtl0` sets the TTL of the blocked `s2l` answer to 0.
  - Every name with an `s2` label is logged under tag `S2` after the answer has gone out, from a separate coroutine. The log line has the name, type, UID, decision, wait time, the time spent in `resolve`, and the rcode and TTL of the answer.
- **Completable slot.** `Asker` got a `CompletableDeferred` that completes when `uid` is set. `Askers` sets `uid = −1` when its queue rejects a task, so a waiting lookup does not sit out its full 50 ms. `Askers` also counts and logs drops. The pool is unchanged from production: 2 threads and a queue of 64.
- **Probe.**
  - New ops:
    - `one`: one lookup.
    - `lookups`: N sequential lookups, 30 ms apart, timed on the client side.
    - `burst`: N lookups at once, one thread each.
    - `poll`: repeat a lookup every 200 ms until the answer is not 0.0.0.0.
  - Lookup APIs:
    - `gai`: `InetAddress.getAllByName`, which goes through libcore's cache and then netd.
    - `cache`: `DnsResolver.query` with flags 0, which goes through netd's cache.
    - `nocache`: `DnsResolver.query` with `FLAG_NO_CACHE_LOOKUP`, as in S1.
- **Names.**
  - Q1 and Q3 use `<tag><run>-<k>.s2q|s2l.1.2.3.4.nip.io`. nip.io is a wildcard zone: every name under it resolves to 1.2.3.4. Its upstream TTL is 1,800 s, which AdZero caps at 60 s.
  - Q2 uses `<tag><run>-<cell>-<k>.s2l|s2u.example.com`. These are unique names that the DoH upstream answers with NOERROR and no address. In the cells marked "cached", the same names are asked again with `FLAG_NO_CACHE_LOOKUP`, so AdZero answers from its own `DnsCache`, with no upstream time. Every name is unique per lookup or per cell.
- **Q1 sequence.** It runs for each TTL setting, for each API, and for k = 1..20:
  1. A1: A resolves X.
  2. A2: A resolves X again at once.
  3. B1: B resolves X right after.
  4. Wait 3 s.
  5. A3 and B2: A and B resolve X again.

  A marker line (`log -t S2M`) before each step ties each engine hit to its step. "Reached" means an A-type query for X was logged by the engine under that step. In addition, there were 20 concurrent pairs per TTL setting, with A and B started in the same moment.
- **Q1c, 20 per row.** The allowance is for A. B (not allowed) resolves Y and gets the block. Then A polls Y. The delay is measured from B's query to A's first query at the engine, using logcat epoch timestamps.
- **Q3, 20 per row.** With no allowance, A is refused Y. Then the allowance for A is set, and the receiver logs the time. Then A polls Y. The delay is measured from the allowance log line to A's first `lifted` query at the engine.
- **Q2 cells, sequential, n = 400 each.** There were 20 blocks of 20 lookups per cell, interleaved in this order: i, u0, u0c, then the allowance was set, then ii, iic, iii, iv, ivc. Probe B is the allowed app; probe A is not.
  - i: no allowance, A, lifted names, blocked at once.
  - u0 and u0c: no allowance, B, ordinary names; upstream, then cached.
  - ii and iic: allowance {B}, B, lifted names; the wait, then forwarded (upstream, then AdZero's cache).
  - iii: allowance {B}, A, lifted names; the wait, then blocked.
  - iv and ivc: allowance {B}, B, ordinary names, no wait; upstream, then cached.
- **Added time.**
  - (a) Directly, from the engine's wait per lookup.
  - (b) On the client side, as differences of percentiles of local-answer cells: iii − i for the not-allowed app; iic − ivc for the allowed app; ivc − u0c for cell (iv).

  Percentile differences are not percentiles of a per-lookup difference. Lookups cannot be paired.
- **Bursts.**
  - In `q2.sh`, A and B each ran 100 lifted names at once, twice, without and then with the allowance.
  - That baseline turned out not to be matched: B's names are blocked without the allowance, but go upstream with it. So `q2burst.sh` adds a matched burst, 4 rounds of 100 + 100:
    - bma + bmb: no allowance. A's lifted names are blocked; B's ordinary names go upstream.
    - bwa + bwb: allowance {B}. A's lifted names wait and are blocked; B's lifted names wait and go upstream.
  - It ran twice on the S20 and once on the emulator.
- **Build.** `:app` **release** (R8 minified), signed with the debug key, as in `testing/bench.sh`. The probes are a and b debug builds. The same build was used for every cell. S1 used debug, so absolute times are not directly comparable with S1.
- **Scripts.**
  - `testing/s2/setup.sh`, `q1.sh`, `q2.sh` and `q2burst.sh` produce the data.
  - `analyze_q1.py` and `analyze_q2.py` produce the tables.
  - Logcat tags: `S2` (service), `S2P` (probe) and `S2M` (markers).

## Devices, builds and conditions

| Device | Android | Network | Probe UIDs | Build |
|---|---|---|---|---|
| Galaxy S20 `RFCN2001MLV` | 13 (Samsung) | Wi-Fi, IPv4 only; Private DNS `opportunistic` (`dns.google`), not changed | A 10502, B 10435 | release, signed with the debug key, from commit `6fd492d` |
| Emulator `emulator-5554` (already running, not started or stopped by the spike) | 15 | Emulator network, sends A + AAAA; Private DNS `opportunistic` | A 10328, B 10208 | same |

AdZero ran with the firewall off (DNS-only tunnel) and the default DoH upstream.

**Conditions that affected the runs. They are reported, not hidden:**
- **The S20 dropped off USB twice.**
  - The first Q1 run lost its logcat stream at Q1b, k = 5.
  - The second lost Q1c, Q3 and everything after them: 546 adb calls failed with `device 'RFCN2001MLV' not found`.
  - Both runs are discarded. All S20 Q1 and Q3 numbers below come from a third, complete run, with 0 failed calls.
- **A script bug in those first runs.** `--es allow ""` lost its empty argument through `adb shell` and swallowed the next extra, so `ttl0` never turned on. That data is also discarded. The scripts now use `allow none`.
- **The shared internet was degraded during Q2.**
  - The S20's ping to 8.8.8.8 averaged 38–299 ms per block, with spikes above 1 s. At the worst moment, a 3-packet check lost 1 packet. The Mac's ping at the same time was 168/693/1,426 ms.
  - **All cells that go upstream (u0, ii, iv, bmb, bwb, bii) ran in degraded conditions. No conclusion rests on them.** The gate is evaluated on the local-answer cells and on the engine's wait.
  - The block-by-block pings are in `summary.txt` for the S20. On the emulator, `ping` does not work, so emulator network conditions were not recorded.
- **Earlier partial Q2 runs.** One run on each device, before the cached cells were added, was stopped by a `wait` bug in the burst step: a bare `wait` also waited for logcat. Their local-answer cells are reported under "repeat runs" as a consistency check.

## Results

### Q1: Android's cache and cross-app isolation (R9)

Lookups that reached AdZero, out of 20 per cell. On the emulator, `getaddrinfo` also sent AAAA queries. They behaved the same as the A queries in every cell (20/20 or 0/20 alike), so only A is shown.

| Device | Answer TTL | API | A1 first | A2 at once (same app) | B1 right after (other app) | A3 after 3 s | B2 after 3 s |
|---|---|---|---|---|---|---|---|
| S20 | 60 (normal) | getaddrinfo | 20 | 0 | **0** | 0 | 0 |
| S20 | 60 | DnsResolver | 20 | 0 | **0** | 0 | 0 |
| S20 | **0** | getaddrinfo | 20 | 0 (libcore) | **20** | 20 | 20 |
| S20 | **0** | DnsResolver | 20 | 20 | **20** | 20 | 20 |
| Emulator | 60 | getaddrinfo | 20 | 0 | **0** | 0 | 0 |
| Emulator | 60 | DnsResolver | 20 | 0 | **0** | 0 | 0 |
| Emulator | **0** | getaddrinfo | 20 | 0 (libcore) | **20** | 20 | 20 |
| Emulator | **0** | DnsResolver | 20 | 20 | **20** | 20 | 20 |

Each answer's TTL as AdZero logged it was 60 in every normal-TTL hit and 0 in every TTL-0 hit.

- **netd's cache is per network, shared by all apps.** With a normal TTL, B never reached AdZero for a name A had just resolved, on either device and either API. This confirms the assumption in `architecture.md`.
- **netd does not cache TTL 0.** Every later lookup through `DnsResolver` reached AdZero, from either app.
- **libcore's `AddressCache`** answered A's immediate repeat through `getaddrinfo`, 0/20, even at TTL 0: it ignores the DNS TTL. After 3 s it no longer did, 20/20. The cache is inside the app's own process, so it cannot leak an answer to another app. The 2-s lifetime comes from libcore's source and was not measured here (assumption). The spike only shows that it covers less than 1 s and has ended by 3 s.

**Concurrent pairs.** A and B resolve the same name at the same moment, through `getaddrinfo`, 20 pairs per row:

| Device | TTL | Engine hits per name |
|---|---|---|
| S20 | 60 | one query only, A's in 10 pairs and B's in 10. The other app got that answer, either from the in-flight query or from the cache. |
| S20 | 0 | two queries in 20 of 20 pairs: A + B in 17; in 3, one of the two had UID −1 (an attribution miss, with the other UID present) |
| Emulator | 60 | one app's A + AAAA only, in 19 of 20 pairs. In 1 pair, A's A query plus B's AAAA query. |
| Emulator | 0 | four queries (A + AAAA from each app) in 20 of 20 pairs. Some had UID −1. |

With TTL 0, netd did not hand one app's in-flight answer to the other: both apps' queries reached AdZero in every pair. The UID −1 entries are Askers misses on answers AdZero gives quickly, as in S1. Each such name still had two (S20) or four (emulator) engine hits, so the second app's query did reach the engine.

### Q1c and Q3: a cached block after an allowance starts

**Q1c.** B (not allowed) gets the block, then A (allowed) polls every 200 ms. Times are in seconds, n = 20 per row.

| Device | Block TTL | API | B's query to A's first query at the engine: min / median / p95 / max | A's poll time: median / max | A's tries, median |
|---|---|---|---|---|---|
| S20 | 10 | getaddrinfo | 10.37 / 10.45 / 11.18 / 12.59 | 10.24 / 12.39 | 51 |
| S20 | 10 | DnsResolver | 9.55 / 9.71 / 9.90 / 9.91 | 9.51 / 9.71 | 46 |
| S20 | 0 | getaddrinfo | 0.24 / 0.29 / 0.37 / 1.94 | 0.09 / 1.73 | 1 |
| S20 | 0 | DnsResolver | 0.26 / 0.33 / 0.45 / 3.93 | 0.11 / 3.74 | 1 |
| Emulator | 10 | getaddrinfo | 10.22 / 10.26 / 10.48 / 12.13 | 10.22 / 12.08 | 51 |
| Emulator | 10 | DnsResolver | 9.40 / 9.98 / 11.15 / 12.19 | 9.93 / 12.14 | 48 |
| Emulator | 0 | getaddrinfo | 0.11 / 0.12 / 0.48 / 0.61 | 0.07 / 0.56 | 1 |
| Emulator | 0 | DnsResolver | 0.11 / 0.11 / 0.13 / 0.52 | 0.06 / 0.47 | 1 |

- In all 160 rows, B's query was decided `notallowed` and A's was decided `lifted`. A got 1.2.3.4 every time; it never ran into the 15-s poll timeout.
- With the block at TTL 10, A's polls get the cached 0.0.0.0 until netd's entry expires. Through `getaddrinfo`, libcore's cache adds up to about 2 s on top, which shows in the maxima of about 12 s.
- At TTL 0, every poll finished on its first try. The slow maxima (1.7 s and 3.7 s on the S20) are single slow upstream answers while the network was degraded.

**Q3.** A is refused, the allowance for A starts, and A polls. The delay runs from the allowance being set to A's first allowed answer at the engine, in seconds, n = 20 per row.

| Device | API | min | median | p95 | max | A's poll time, median |
|---|---|---|---|---|---|---|
| S20 | getaddrinfo | 10.14 | 10.20 | 10.57 | 10.92 | 10.00 |
| S20 | DnsResolver | 9.29 | 9.51 | 10.12 | 10.54 | 9.28 |
| Emulator | getaddrinfo | 10.23 | 10.26 | 10.28 | 10.28 | 10.21 |
| Emulator | DnsResolver | 9.56 | 9.81 | 10.02 | 11.07 | 9.28 |

This is the worst case: the user allows the app within about 0.3 s of the refusal. If the user allows it later, the delay shrinks by the same amount, down to 0 once 10 s have passed (assumption: follows from the TTL, not measured at other gaps). Every allowed app also gets its own refused answers from libcore's cache, through `getaddrinfo`, for about 2 s more.

### Q2: the R2(a) wait, sequential (n = 400 per cell, 30 ms apart)

**Engine side.** `waitUs` is the time spent awaiting the slot. The answer time is the whole of `resolve`. Times are in ms, median / p95 / p99 / max.

| Device | Cell | Decisions | Wait | Answer time in `resolve` | Over 50 ms | Wrong UID |
|---|---|---|---|---|---|---|
| S20 | i (no allowance, A) | 400 nomap | — | 0.16 / 0.46 / 2.19 / 7.07 | — | — |
| S20 | iii (allowance, A not allowed) | 400 notallowed | **1.60 / 4.54 / 7.42 / 11.22** | 1.80 / 4.73 / 7.53 / 11.38 | 0 | 0 |
| S20 | iic (allowance, B, AdZero's cache) | 400 lifted | **1.57 / 4.35 / 6.75 / 8.67** | 1.88 / 4.72 / 7.00 / 9.04 | 0 | 0 |
| S20 | ii (allowance, B, upstream; degraded) | 400 lifted | 1.65 / 4.57 / 7.18 / 8.79 | (upstream) | 0 | 0 |
| S20 | ivc / u0c (ordinary, cached) | 400 fwd each | no wait | 0.21 / 0.50 / 1.85 / 10.41 and 0.21 / 0.58 / 2.73 / 5.14 | — | — |
| Emulator | i | 400 nomap | — | 0.06 / 0.12 / 0.32 / 1.77 | — | — |
| Emulator | iii | 400 notallowed | **0.63 / 1.12 / 1.49 / 2.41** | 0.68 / 1.20 / 1.56 / 2.49 | 0 | 0 |
| Emulator | iic | 400 lifted | **0.67 / 1.19 / 1.36 / 1.60** | 0.78 / 1.31 / 1.50 / 1.80 | 0 | 0 |
| Emulator | ii (degraded) | 400 lifted | 0.74 / 1.31 / 1.76 / 2.51 | (upstream) | 0 | 0 |
| Emulator | ivc / u0c | 400 fwd each | no wait | 0.07 / 0.12 / 0.39 / 0.72 and 0.08 / 0.13 / 0.40 / 0.57 | — | — |

- Timeouts: 0 of 1,200 waits per device. Askers drops during the sequential cells: 0 on both devices.
- Wrong-UID allowances: 0. Every `lifted` decision was B's UID, and every `notallowed` decision in iii was A's UID.
- The waited UID was never −1 in a sequential cell. When the lookup waits, it always ends with the right UID. The misses in cells i, ivc and u0c (17–27 % on the S20, 23–24 % on the emulator) are the S1 effect: AdZero answers before the UID arrives, and those cells do not wait.
- The S20's wait, median 1.6 ms, is longer than S1's Binder time (0.86 ms median, debug build). The wait also includes the queue and the coroutine resuming.

**Client side.** Times are in ms, median / p95 / p99 / max, through `DnsResolver` with `FLAG_NO_CACHE_LOOKUP`.

| Device | i | iii | Added iii − i | ivc | iic | Added iic − ivc | u0c | Cell (iv): ivc − u0c |
|---|---|---|---|---|---|---|---|---|
| S20 | 11.70 / 18.19 / 23.13 / 32.30 | 12.37 / 19.10 / 22.92 / 29.48 | **+0.67 / +0.91 / −0.21** | 8.31 / 14.74 / 20.33 / 26.76 | 9.82 / 16.38 / 20.34 / 21.68 | **+1.51 / +1.64 / +0.01** | 8.41 / 14.64 / 18.20 / 22.65 | **−0.10** median (p95 +0.10, p99 +2.13) |
| Emulator | 3.76 / 5.86 / 6.62 / 7.91 | 4.25 / 6.74 / 7.56 / 10.65 | **+0.49 / +0.88 / +0.94** | 3.17 / 4.64 / 5.24 / 6.63 | 3.94 / 5.77 / 6.45 / 12.40 | **+0.77 / +1.13 / +1.21** | 3.25 / 4.74 / 5.66 / 9.03 | **−0.08** median (p95 −0.10, p99 −0.42) |

The upstream cells ran in degraded conditions and are not used for the gate. S20 medians: u0 43.1 ms, iv 44.2 ms, ii 46.5 ms; their p99 values were 244–971 ms. Emulator medians: u0 25.2 ms, iv 24.4 ms, ii 26.1 ms.

**Repeat runs**: earlier partial runs, local-answer cells only, without the cached cells.
- S20, n = 320–340:
  - Wait in iii: 1.59 / 4.13 / 7.12 / 11.74; wait in ii: 1.53 / 4.45 / 6.73 / 9.54.
  - Client iii − i: +1.65 / +1.38 / +1.16.
- Emulator, n = 400:
  - Wait in iii: 0.67 / 1.17 / 1.42 / 2.02.
  - Client iii − i: **+1.95** / +1.06 / +1.12.

The engine's wait repeats closely. The client-side median difference does not: it was +0.49 to +1.95 ms between runs on the emulator, and +0.67 to +1.65 ms on the S20. That is close to the 2-ms budget, so the client-side median should be read as "about 1–2 ms", not as a precise figure.

### Q2: the wait under bursts

Engine side, in ms: median / p95 / p99 / max. The client side is the bwa − bma difference: the not-allowed app's blocked answers, with and without the allowance, while B looks names up upstream at the same moment.

| Device, run | Cell | n | UID −1 | Wait | Client A, added median / p95 / p99 | Askers drops |
|---|---|---|---|---|---|---|
| S20, matched run 1 | bwa (A, not allowed) | 400 | 0 | 1.06 / **5.31** / 9.23 / 13.06 | +23.42 / +40.19 / +32.48 | 0 |
| S20, matched run 1 | bwb (B, allowed) | 400 | 0 | 1.09 / **7.35** / 13.03 / 15.70 | — | 0 |
| S20, matched run 2 | bwa | 400 | 0 | 0.85 / 3.34 / 5.30 / 7.56 | −2.46 / +3.53 / 0.00 | 0 |
| S20, matched run 2 | bwb | 400 | 0 | 1.29 / **6.04** / 9.44 / 12.63 | — | 0 |
| S20, `q2.sh` burst | biii / bii | 200 / 200 | 0 | 0.71 / 1.91 / 2.92 / 5.56 and 1.22 / 4.67 / 8.20 / 9.25 | not matched | 0 |
| Emulator, matched | bwa | 400 | 53 (blocked, as it should be) | **10.28 / 23.72 / 26.16** / 26.86 | +6.72 / +25.81 / +23.77 | 188 in this run |
| Emulator, matched | bwb | 400 | **44, so the allowed app was blocked** | **9.14 / 16.39 / 25.29** / 25.87 | — | (same run) |
| Emulator, `q2.sh` burst | biii / bii | 200 / 200 | 2 / **8, allowed app blocked** | 6.29 / 21.48 / 24.77 / 31.23 and 6.17 / 17.87 / 24.35 / 24.63 | not matched | 82 |

- No wait reached 50 ms, so there were no timeouts. There were no wrong-UID allowances in any burst.
- When the Askers queue (64) overflowed, or the Binder lookup missed, the slot completed with −1, and the allowed app's lookup was **blocked**. That is a false block, not a leak. It happened only on the emulator: 11 % of the allowed app's lookups in the matched burst, and 4 % in the `q2.sh` burst.
- The S20 had no drops. Its p95 still went above 5 ms in 3 of 4 matched cells.
- The client-side burst differences are noisy. On the S20, the first run showed +23 ms and the second −2.5 ms. During bursts, B's upstream traffic competes with A's lookups inside netd. The engine's wait is the reliable measure here.

### Gate check

| Criterion | S20, sequential | S20, burst | Emulator, sequential | Emulator, burst |
|---|---|---|---|---|
| Added median ≤ 2 ms | pass: wait 1.60; client +0.67 / +1.51 (repeat run +1.65) | pass: wait 0.85–1.29 | pass: wait 0.63–0.67; client +0.49 / +0.77 (repeat run +1.95) | **fail: wait 9.1–10.3** |
| Added p95 ≤ 5 ms | pass: wait 4.35–4.57; client +0.91 / +1.64 | **fail: 5.31, 7.35, 6.04** (3.34 passes) | pass: wait 1.12–1.19 | **fail: 16.4–23.7** |
| Added p99 ≤ 20 ms | pass: wait 6.75–7.42 | pass: wait ≤ 13.03 | pass: wait ≤ 1.49 | **fail: 25.3–26.2** |
| Timeouts ≤ 2 % | pass: 0 % | pass: 0 % | pass: 0 % | pass: 0 % (but 11 % false blocks from drops) |
| No wrong-UID allowances | pass: 0 | pass: 0 | pass: 0 | pass: 0 |
| Cell (iv) within ±1 ms of baseline median | pass: −0.10 | not measured in burst | pass: −0.08 | not measured in burst |

**R2(a): NO-GO.** It meets the gate for sequential lookups on both devices. It fails p95 under bursts on both devices, and fails median and p99 on the emulator too. Use **R2(b)**: with the firewall off, an allowance applies to all apps, with no wait. If the owner decides that bursts are out of scope for the gate, the sequential numbers alone pass. Even then, the S20's p95 (4.35–4.57 ms) is close to the 5 ms limit.

**R9: GO** on both devices. TTL-0 answers were never served to another app, in any repetition: 160 cross-app lookups and 20 concurrent pairs per device.

## Recommended production design for E4-3

1. **R2(b) in DNS-only mode.** With the firewall off and a non-empty allowance map, a liftable block (ADS or GENERAL list, R3) is lifted for every app, with no wait. The UI says so, for example: "While the app firewall is off, the allowance applies to all apps." `DnsEngine.resolve` checks the map only when the verdict is liftable and the map is not empty (as `architecture.md` already says). Nothing waits. `Askers` and D7 stay as they are.
2. **Firewall mode keeps per-app allowances.** `DnsGate` fills the asker before `resolve`, so the check costs nothing (unchanged in `architecture.md`; not re-measured here).
3. **TTL 0 for every answer given under an allowance (R9).** This covers both modes, and under R2(b) all apps. netd then never caches the lifted answer, so it ends the moment the allowance ends, apart from libcore's cache of about 2 s inside each app's own process. To get the same effect, use a TTL-0 rewrite of the forwarded reply, like the spike's `zeroTtls`. Keep AdZero's own `DnsCache` entry: it is internal and decided per query.
4. **Blocked answers for liftable blocks while an allowance exists: consider TTL 0 as well.** Q1c and Q3 show that the 10-s `BLOCKED_TTL` delays the first allowed answer by about 10 s. With TTL 0, the first try after the allowance went through. That costs one more query to AdZero per repeat lookup, answered locally in about 0.2 ms. Doing this only for liftable names, and only while some allowance exists, keeps today's behaviour otherwise. If it is not adopted, the UI must say "may take up to 10 seconds" (as `architecture.md` already plans).
5. **If R2(a) is ever revisited,** the spike shows what it would need:
   - A wait slot that completes on queue rejection. Without it, a dropped lookup sits out the full 50 ms.
   - A treatment of −1 that does not count as "not allowed" for the allowed app. A false block is visible to the user.
   - More Askers capacity under bursts. The emulator dropped 188 of about 800 lookups in one matched burst.

## Not tested

- **Allowance answers with a TTL above 0.** Only 0 and 60 were tested.
- **Other OEMs, and Android 14 or 16.** Only the S20 (Android 13, Samsung) and the emulator (Android 15) were tested.
- **Private DNS in strict mode.** Settings were not changed.
- **Apps with their own DNS cache or DoH stack** (Chrome's async resolver, Firefox, OkHttp's DNS cache, ad SDKs). An app that caches inside its own process behaves like libcore's cache: no cross-app leak, but slower to see an allowance. Not measured.
- **A larger Askers pool or queue** under bursts.
- **Upstream cells in normal network conditions.** u0, ii, iv, bmb and bwb all ran while the shared internet was degraded (see "Conditions"). Their absolute times are not representative. The gate does not depend on them.
- **Network conditions on the emulator.** `ping` does not work there, so they were not recorded.
- **Cell (iv) under bursts.** It was measured sequentially only.
- **Firewall mode.** Not measured. The UID is known before `resolve`, so there is no wait (assumption based on `DnsGate`'s code).
- **The exact lifetime of libcore's `AddressCache`.** It answered within about 1 s and no longer at 3 s. The 2-s value comes from libcore's source (assumption).
- **Allowance delay at gaps other than about 0.3 s** between the refusal and the allowance (Q3 measured the worst case only).

## Cleanup

- **S20:**
  - `app.adzero`, `app.adzero.probe.a` and `app.adzero.probe.b` were uninstalled with `--user 0`. `app.adzero.test` was never installed. The probes' deviceidle whitelist entries were removed, and `/sdcard/u.xml` was deleted.
  - Afterwards: no `tun0`; `ping 8.8.8.8` and `ping google.com` answered; Private DNS was still `opportunistic` (`dns.google`). `pm list packages --user 0` shows no `adzero` package.
- **Emulator:**
  - `app.adzero` was uninstalled. Probes a and b were already installed before the spike, so they were reinstalled from `main`'s source (`af05f77`). The probes' deviceidle whitelist entries, added by `setup.sh`, were left in place, because their earlier state is unknown.
  - Afterwards: no `tun0`; Private DNS `opportunistic`. The emulator was not started or stopped by the spike.
