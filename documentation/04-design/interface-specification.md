# Interface specification

AdZero has no network API of its own. These are the interfaces between its parts and with the outside.

## 1. External protocols

| Interface | Protocol | Notes |
|---|---|---|
| Applications to AdZero | DNS over UDP and TCP, IPv4 and IPv6 | Virtual resolver addresses inside the tunnel |
| AdZero to resolver | DoH (RFC 8484) or DoT (RFC 7858) | Sockets excluded from the tunnel with `VpnService.protect()` |
| AdZero to list publisher | HTTPS GET with ETag and Last-Modified | 32 MB limit |

## 2. Service commands

| Intent action | Effect |
|---|---|
| start with no action | Start or keep protection |
| `app.adzero.vpn.STOP` | Turn protection off |
| `app.adzero.vpn.RESUME` | End a Banking mode pause |
| `app.adzero.vpn.RETRY` | Try to rebuild a blocked tunnel now |

The service is not exported.

## 3. Published state (`Protection`)

| Flow | Content |
|---|---|
| `status` | State, counters, firewall status, profile, paused app, blocking flag |
| `speed` | Current download and upload, or none |
| `connections` | Live firewall connections while observed |
| `resolvers` | Resolver health while a tunnel is up |

## 4. Tunnel contract (`Tunnel`)

| Method | Contract |
|---|---|
| `establish()` | Creates the interface. Returns false if Android refuses |
| `serve()` | Carries traffic until cancelled; throws if the tunnel breaks |
| `close()` | Releases everything; safe to call twice |

## 5. Native engine (JNI)

`nativeCreate`, `nativeRun`, `nativeStop`, `nativeDestroy` control its lifetime. `nativeVerdict` answers a new flow, `nativeSetNetwork` and `nativeResetUpstream` follow network changes, `nativeAbortUids` ends flows of applications whose rules changed, `nativeCounters` and `nativeSnapshot` report traffic.

## 6. Backup format

Versioned JSON, described in the [data model](data-model.md#4-backup-file).
