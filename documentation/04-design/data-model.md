# Data model

## 1. Database (Room, schema version 7)

```mermaid
erDiagram
    firewall_profile ||--o{ AppRule : holds
    firewall_profile ||--o{ ProfileRule : holds
    firewall_profile ||--o{ ProfileSchedule : "activated by"
    firewall_profile ||--o{ AutomationRule : "target of"
    AdSession ||--o{ AdSessionDomain : contains

```

The diagram shows the related entities; the standalone ones are in the table below. Child rows of a profile are deleted with it. Migrations from version 1 to 7 are automatic Room migrations.

| Entity | Content |
|---|---|
| `Blocklist` | Source, category, state and counts of each list |
| `Rule` | Global user rule: domain and allow or block |
| `firewall_profile`, `AppRule`, `ProfileRule` | Profiles, per-app network masks and domain rules |
| `ProfileSchedule`, `AutomationRule` | When a profile applies |
| `Event` | Recent lookups |
| `DomainStat` | Daily counts per domain, application and verdict |
| `flow_event` | Connections seen by the firewall: application, address, port, network, verdict |
| `AdSession`, `AdSessionDomain` | Ad-network activity per application |
| `AdAllowance`, `RewardApp` | Temporary allowances and per-app options |

## 2. Settings (DataStore)

Protection intent, resolver choice, firewall, logging, banking mode, kill switch, live speed and theme. Values that are not set use safe defaults; optional features are off.

## 3. Retention

| Data | Row limit | Age limit |
|---|---|---|
| Lookup log | 5,000 | 7 days |
| Connection log | 5,000 | 7 days |
| Daily statistics | 50,000 | 30 days |
| Ad activity | bounded by age | 30 days |

Uninstalling the application removes all of it. Android cloud backup is disabled (`allowBackup="false"`).

## 4. Backup file

JSON, at most 1 MB and 10,000 rows per section. It holds settings, rules, list descriptors, profiles, app and domain rules, reward choices, schedules and automation. It does not hold logs, statistics, Banking mode choices, the kill switch or live speed. With a password: PBKDF2-HMAC-SHA256 (600,000 iterations) and AES-256-GCM.
