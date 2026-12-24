# Security and privacy

## 1. Data flow

```mermaid
flowchart LR
    subgraph device[On the device]
        A[Apps] --> B[AdZero filter] --> C[(Local database)]
    end
    B -->|encrypted DNS| R[(Resolver chosen by user)]
    B -->|HTTPS download| L[(Blocklist publisher)]
    B -->|forwarded traffic, unchanged| N((Internet))
```

Nothing is sent to the AdZero developer. There is no account, telemetry or crash reporting.

## 2. Third parties that receive data

| Recipient | What it sees |
|---|---|
| Chosen DNS resolver | Allowed domain names and the public IP address |
| Blocklist publisher | A download request from the public IP address |

## 3. Permissions

| Permission | Purpose |
|---|---|
| VPN consent | Filtering and firewall |
| Network state and change | Follow the underlying network |
| Query all packages | Name the application behind a lookup or connection |
| Usage access (optional, user-granted) | Data use per app; detect the foreground app for Banking mode |
| Foreground service | Keep the VPN running |
| Notifications | Status and alerts |
| Boot completed | Restore protection |

No accessibility service, device administrator, SMS, contacts, location or storage permission.

## 4. Threat model

| Threat | Mitigation | Residual risk |
|---|---|---|
| Lookups observed on the network | DoH or DoT only | The resolver sees them |
| Traffic leaving during a failure | Kill switch, lockdown | Process death without lockdown |
| Malicious blocklist | Size limit, parsed as data, validated before swap | A list may block wanted names |
| Malicious backup file | Strict parser, size limits, authenticated encryption | User restores an unwanted but valid file |
| Malformed packets | Bounds-checked codecs with negative tests; native engine tests | Native code remains the higher-risk area |
| Tampered release | Signed APK, published checksum, dependency verification | Depends on the owner protecting the key |
| Another app controlling the service | Components not exported, or guarded by Android's binding permissions | None known |

## 5. Known leak paths

- Android's own connection checks are not blocked by any VPN.
- Under lockdown with AdZero stopped, name lookups made through some system paths can still leave the device. Observed from the debugging shell on Android 13.
- Without lockdown, a killed process leaves traffic unfiltered until AdZero restarts. In one test Android had not restarted it after 68 seconds.

## 6. Secrets

The release signing key is created and held by the release owner. It is never stored in the repository; the build reads it from environment variables.

## 7. Reporting a vulnerability

A public contact address must be added before the first release.
