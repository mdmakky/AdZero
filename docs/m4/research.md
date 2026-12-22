# M4 research: what a rootless VPN can know about reward ads

Done 2026-12-22. Every claim is tagged:
- **[E]**: evidence, with a source;
- **[R]**: from this repository's own measurements;
- **[A]**: an assumption or unverified claim, to be checked by a spike or a device test before the app relies on it.

## What AdZero sees today [R]

| Mode | Visible per lookup or flow | Not visible |
|---|---|---|
| Firewall off (M1 DNS-only tunnel) | Query name, type, verdict, list or rule, time. App UID, read in parallel; S1 found a small miss rate. | Any connection that is not a DNS lookup through AdZero; payloads |
| Firewall on (M2 full tunnel) | Also each TCP/UDP flow: UID, remote address and port, protocol, network, verdict (`flow_event`) | Payloads (HTTPS and QUIC are never decrypted); byte counts are not recorded per flow today |

Answer TTLs:
- blocked answers have TTL 10 s (`Dns.BLOCKED_TTL`);
- client TTLs are capped at 60 s.

Android's resolver caches both, and AdZero cannot clear that cache (`Dns.kt`).

## 1. Can lookups identify a rewarded ad?

**No.** Rewarded, interstitial and banner ads share each SDK's endpoints.
- No network found publishes hosts that serve only rewarded ads. **[E]** (the networks' docs and the Netify and tweasel catalogues below)
- The format is chosen by the ad unit ID inside the encrypted request. **[A]**

| SDK | Hosts seen | Rewarded-only host? | Source |
|---|---|---|---|
| Google AdMob / Ad Manager | `googleads.g.doubleclick.net` (`/mads/gma`), `pubads.g.doubleclick.net`, `pagead2.googlesyndication.com`, `googleadservices.com` | no | [tweasel](https://trackers.tweasel.org/t/google/doubleclick-mads-gma-body/), [AdMob load errors](https://developers.google.com/admob/android/ad-load-errors) |
| Unity Ads | `*.unityads.unity3d.com` (config, auction), then Akamai and AWS CDNs | no | [Netify](https://www.netify.ai/resources/applications/unity-ads) |
| AppLovin MAX | `applovin.com`, `applvn.com`, `safedk.com`, then Akamai and Cloudflare CDNs | no | [Netify](https://www.netify.ai/resources/applications/applovin) |
| ironSource / LevelPlay | `supersonicads.com`, `ironsrc.com`, `ironsrc.mobi`, `isappcloud.com` | no | Netify; AdGuard and HaGeZi lists |
| Liftoff / Vungle | `vungle.com`, `liftoff.io`, `liftoff-creatives.io` | no | AdGuard and HaGeZi lists |
| Mintegral | `mintegral.com`, `rayjump.com`, `mtgglobals.com` | no | AdGuard and HaGeZi lists |
| Pangle | `pangle.io`, `byteoversea.com` (`p16-ad.`, `v16-ad.`), `tiktokpangle.us` | no | AdGuard and HaGeZi lists |
| Meta Audience Network | `an.facebook.com` | no | AdGuard and HaGeZi lists |
| Chartboost | `chartboost.com`, `chartboosts.com` | no | AdGuard and HaGeZi lists |
| InMobi | `ads.`, `config.`, `sdk.`, `appgw.inmobi.com`; `inmobicdn.net` | no | AdGuard and HaGeZi lists |
| Digital Turbine / Fyber | `fyber.com`, `inner-active.com`, `inner-active.mobi` | no | AdGuard and HaGeZi lists |

Lists checked on 2026-12-22:
- [AdGuard mobile ad servers](https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/MobileFilter/sections/adservers.txt);
- [HaGeZi Pro](https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/pro-onlydomains.txt).

Consequences:
- **No official host lists.** No network publishes an official firewall allowlist for its SDK. **[E, absence]** So the catalog is best effort and must be easy to update with each release.
- **Shared CDNs.** Video often comes from shared CDNs (Akamai, Cloudflare, AWS), so the host name does not name the network. **[E]** Netify
- **Overlap with non-ad traffic.** Unity Remote Config can share addresses with Unity Ads, so blocking one can break the other. **[E]** ([Unity forum](https://discussions.unity.com/t/remote-config-is-blocked-by-av-and-ad-blockers/859081))
- **What AdZero can honestly say:** "this app looked up ad network X, and AdZero blocked it or allowed it". It cannot say "this was a rewarded ad".

## 2. Can AdZero see a reward being granted?

**No.** The authoritative reward confirmation goes from the ad network's server to the publisher's server, never through the phone:
- **AdMob SSV:** a callback to the publisher's URL with a signature and `transaction_id`. Google recommends granting on the client right away. **[E]** [AdMob SSV](https://developers.google.com/admob/android/ssv)
- **Unity Ads S2S:** off by default; an HMAC-signed callback from Unity's servers. **[E]** [Unity S2S](https://docs.unity.com/grow/ads/mediation/s2s-redeem-callbacks)
- **AppLovin MAX:** HTTP GET postbacks from AppLovin's servers, possibly minutes later, and none for test ads. **[E]** [AppLovin S2S](https://developers.applovin.com/en/max/advanced-features/s2s-rewarded-callback-api)
- **LevelPlay:** a server callback with `EVENT_ID`, and a client callback in the app. **[E]** [LevelPlay S2S](https://docs.unity.com/grow/levelplay/platform/settings/server-to-server-callback)

The client-side "reward earned" callback runs inside the app's process, where no other app can see it (Android process isolation).

## 3. Session start, duration, completion

| Signal | Visible? | Reliability |
|---|---|---|
| Ad request lookup by a UID | Yes, if the SDK resolves through the system resolver | Good as a fact; it says nothing about format |
| Video download | Firewall mode only, as flows to CDN addresses; no byte counts today | Weak: SDKs often precache the creative before the show call, so the download does not mark the show **[A]** |
| VAST quartile and complete beacons (IAB VAST 4.2: start, firstQuartile, midpoint, thirdQuartile, complete, skip, closeLinear) | Only as HTTPS requests to tracking hosts, often batched or proxied through the SDK's own endpoint **[A]** | Not separable by host, time or size. No published work validates it. **[E, absence]** |
| Duration of playback | No: during playback there may be no new lookups (caches, reused connections) **[A]** | Do not show it |
| Completion, dismissal, skip | No | Do not infer |

Related research:
- Lumen/Haystack used the VPN API without root to attribute flows to apps. **[E]** [arXiv 1510.01419](https://arxiv.org/abs/1510.01419)
- Its payload findings came from optional TLS interception with a user-installed CA **[A, from recollection]**. Android 7 and later no longer trust user CAs for apps by default, so AdZero does not do this. It would also break rule 3 of the product spec.
- No paper was found that infers rewarded-ad completion from metadata alone. **[E, absence]**

## 4. Blocking breaks reward ads, and that is detectable

- AdMob's own troubleshooting lists `Unable to resolve host "pubads.g.doubleclick.net"` as a network failure. **[E]** [AdMob load errors](https://developers.google.com/admob/android/ad-load-errors)
- The error codes NETWORK_ERROR (2) and NO_FILL (3) are from the SDK constants. **[A]**
- Publishers tell players that ad blockers, VPNs and Private DNS stop ads from loading:
  - [Supercell, Hay Day](https://support.supercell.com/hay-day/en/articles/in-game-advertisements.html) **[E]**;
  - [Sandsoft](https://sandsoft.helpshift.com/hc/en/4-potions-spells/faq/47-what-should-i-try-if-my-ads-aren-t-working) **[E]**;
  - an EA forum thread **[anecdotal]**.
- So the useful, honest signal is: **AdZero blocked an ad network lookup from this app just now**. A blocked ad request with no allowed lookup of the same family afterwards means the ad probably did not load. This is the M4 product (`PRODUCT_SPEC.md`: explain the block, offer a temporary allowance).

## 5. Lookups AdZero cannot see

- **Apps with their own resolver or encrypted DNS** (Chrome Secure DNS, Firefox DoH, Cronet-based SDKs) can bypass the VPN's DNS. **[E, partly anecdotal]**
  - [Mullvad's leak study](https://mullvad.net/en/blog/dns-traffic-can-leak-outside-the-vpn-tunnel-on-android): no leaks through `DnsResolver`.
  - OpenVPN and WireGuard threads: Chrome bypasses.
  - AdZero already counters Firefox with its canary name. **[R]**
- **Private DNS:**
  - Android 11 and later can use DoH3 for Google and Cloudflare. **[E]** [Google security blog, 2022-07](https://security.googleblog.com/2022/07/)
  - Strict-mode behaviour with a VPN differs between builds. **[E, from a commit description only; to be tested per device]**
  - AdZero already detects a Private DNS hostname and says so. **[R]**
- **No new lookups at all.** An SDK with hard-coded addresses, its own DNS cache or a reused connection can show an ad without any new lookup. **[A]**
- **QUIC.** Google served `googleads.g.doubleclick.net` over QUIC in a 2017 browser test. **[E]** [Brave](https://brave.com/blog/quic-in-the-wild/) The flow is still visible in firewall mode, but not its content. Whether the GMA SDK itself uses QUIC is not known. **[A]**

## 6. Android APIs, Android 10 to 15

| API | What it gives | Cost and risk | M4 use |
|---|---|---|---|
| `ConnectivityManager.getConnectionOwnerUid` (API 29+) | UID of a TCP or UDP connection, only for the active VPN; `INVALID_UID` if not found **[E]** ([reference](https://developer.android.com/reference/android/net/ConnectivityManager#getConnectionOwnerUid(int,%20java.net.InetSocketAddress,%20java.net.InetSocketAddress))) | About 1 ms Binder call on the S20 **[R, S1]** | Already used. M4 awaits it for one narrow case (`architecture.md`). |
| `UsageStatsManager` / `UsageEvents.Event.ACTIVITY_RESUMED` (API 29+) | Package and activity class name of each resumed activity; class may be null for some events **[E]** ([reference](https://developer.android.com/reference/android/app/usage/UsageEvents.Event)) | Needs `PACKAGE_USAGE_STATS`, granted by the user in Settings › Usage access. That is a broad view of all app use. Latency and OEM redaction are not known **[A]**. | Not in M4 by default; decision R6 |
| Ad activity class names | `com.applovin.adview.AppLovinFullscreenActivity` **[E]** ([LevelPlay guide](https://docs.unity.com/grow/levelplay/sdk/android/networks/guides/applovin)). `com.google.android.gms.ads.AdActivity` and Unity's `AdUnitActivity` are not verified **[A]**. | One full-screen activity serves both interstitial and rewarded ads **[A]** | Would show "a full-screen ad was on screen", still not "rewarded" |
| Accessibility service | Screen content of every app | Large privacy and abuse surface. Google restricts it to accessibility uses. | **Rejected.** Not proposed. |
| `POST_NOTIFICATIONS` (API 33+) | Notifications | Already requested by the app **[R]** | Opt-in "ads blocked in this app" notices |
| Background execution | — | M4 adds no jobs or alarms. It runs inside the existing foreground VPN service. | — |

## Findings in one table

| Question | Answer | Basis |
|---|---|---|
| Detect that an app contacted an ad network | Yes, when it resolves through AdZero | [R], [E] |
| Tell rewarded from other ad formats | No | [E] no format-specific hosts; [A] format inside the encrypted request |
| Detect that AdZero blocked an ad load | Yes, with confidence levels | [R], [E] AdMob error docs |
| Record session start and last activity | Roughly, as grouped lookups | [R] |
| Duration, completion, dismissal, skip | No | [E] VAST beacons are HTTPS; [A] precaching |
| Detect a reward grant | No | [E] server-to-server callbacks |
| Let a reward ad load on purpose, for one app | Yes: a temporary per-app allowance. The real ad plays and the app grants its own reward. | [R] Filter and Asker design; [A] Android cache behaviour, to be checked by spike S2 |
| Know which app is in the foreground | Only with usage access (R6) | [E] |
