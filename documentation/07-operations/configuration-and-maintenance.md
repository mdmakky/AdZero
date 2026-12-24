# Configuration management and maintenance plan

## 1. Items under control

Source code, build scripts, dependency versions (`gradle/libs.versions.toml`), dependency checksums (`gradle/verification-metadata.xml`), Room schemas and this documentation are versioned in Git. Keys and local settings are not.

## 2. Change process

```mermaid
flowchart LR
    R[Request or defect] --> D[Design or decision record] --> B[Branch] --> T[Implement with tests] --> V[Verify] --> A{Approved?}
    A -- yes --> M[Merge to main] --> C[Changelog and docs]
    A -- no --> T
```

## 3. Versioning
Semantic version names; version code derived from the name. 0.x until the owner declares 1.0.

## 4. Maintenance activities

| Activity | Frequency |
|---|---|
| Review dependency updates and regenerate verification data | Monthly |
| Check blocklist sources and licences | Quarterly |
| Test on a new Android version | At each platform preview |
| Review open risks | Before each release |

## 5. Defect handling

| Severity | Meaning | Target |
|---|---|---|
| Critical | Leak while shown as protected, data loss | Fix before anything else |
| High | Protection or core feature unusable | Next release |
| Medium | Workaround exists | Planned |
| Low | Cosmetic | As capacity allows |

## 6. Backup of the project

At the date of writing the repository has no remote. A remote copy should be created so that one disk failure cannot lose the project.
