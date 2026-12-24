# Detailed design

## 1. Protection state machine

```mermaid
stateDiagram-v2
    [*] --> OFF
    OFF --> STARTING : turn on
    STARTING --> ON : tunnel established
    STARTING --> OFF_REVOKED : consent refused
    ON --> RECOVERING : tunnel broke, kill switch off
    ON --> BLOCKED : tunnel broke, kill switch on
    RECOVERING --> ON : rebuilt
    BLOCKED --> ON : rebuilt
    RECOVERING --> OFF_FAILED : retries exhausted
    ON --> PAUSED : banking app in front
    PAUSED --> STARTING : app left
    ON --> OFF_REVOKED : another VPN or consent withdrawn
    ON --> STOPPING : turn off
    BLOCKED --> STOPPING : turn off
    STOPPING --> OFF
```

## 2. DNS lookup

```mermaid
sequenceDiagram
    participant App
    participant Android as Android resolver
    participant Tun as AdZero tunnel
    participant Engine as DnsEngine
    participant Up as Encrypted resolver

    App->>Android: resolve name
    Android->>Tun: DNS packet
    Tun->>Engine: question and asking UID where known
    alt user rule or blocklist matches
        Engine-->>Tun: 0.0.0.0 or ::
    else cached
        Engine-->>Tun: cached answer
    else
        Engine->>Up: DoH or DoT query
        Up-->>Engine: answer
        Engine->>Engine: check CNAME targets
        Engine-->>Tun: answer, TTL capped at 60 s
    end
    Tun-->>Android: reply
    Engine->>Engine: queue activity record
```

## 3. Tunnel handover

```mermaid
sequenceDiagram
    participant S as Session
    participant Old as Old tunnel
    participant New as New tunnel
    S->>New: prepare and establish
    Note over Old: still serving
    S->>Old: stop serving
    S->>Old: close descriptor
    S->>New: serve, queued packets first
```

If the replacement cannot be established, the old tunnel continues unchanged.

## 4. Kill switch and recovery

```mermaid
flowchart TD
    A[Tunnel fails] --> B{Kill switch on?}
    B -- yes --> C[Hold blocking tunnel<br/>state BLOCKED]
    B -- no --> D[No tunnel<br/>state RECOVERING]
    C --> E[Wait with back-off]
    D --> F{More than 5 failures?}
    F -- yes --> G[OFF_FAILED]
    F -- no --> E
    E --> H[Try to rebuild]
    H -- success --> I[ON]
    H -- failure --> B
```

- Waits: 1, 2, 4, 8, 16, 30, then 60 seconds. The count resets after a tunnel has been stable for 60 seconds.
- While blocked, a screen-on event, a network change or "Try now" ends a wait early (at least 5 seconds after the last try for the first two).
- After 10 seconds blocked, one alert is posted on its own notification channel.

## 5. Banking mode

```mermaid
stateDiagram-v2
    [*] --> Running
    Running --> Paused : selected app in front and allowed to pause
    Paused --> Paused : still in front
    Paused --> Running : left for the grace period
    Paused --> Running : 30 minutes reached
    Paused --> Running : disabled, access removed or lockdown on
```

Rapid repeated switching is damped, and a null foreground value is not treated as leaving.

## 6. Live speed

A sample is taken every 2 seconds while the setting and the screen are on. On Android 12 and later only the physical interfaces are counted, because a full tunnel carries every byte a second time. On Android 10 and 11 the device total is used, halved for a full tunnel. The status bar icon shows the download speed.

## 7. Privacy checklist scoring

| Check | Points |
|---|---|
| Lookups go through AdZero | 25 |
| Android Private DNS is compatible | 15 |
| Encrypted resolver answers | 10 |
| Always-on VPN | 10 |
| Block connections without VPN (not applicable while Banking mode is on) | 10 |
| Blocklists are recent | 10 |
| A tracker list is on | 10 |
| IPv6 | 5 |
| No app uses its own DNS | 5 |

Checks that do not apply are left out and the rest scaled to 100. If any check cannot run, no score is shown.
