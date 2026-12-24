# AdZero documentation

AdZero is an Android application that blocks advertising, tracking and malicious domains on the device, with an optional per-application firewall. It needs no root access, account or backend service.

| Attribute | Value |
|---|---|
| Documented version | 0.8.0 (version code 8000), [released](https://github.com/mdmakky/AdZero/releases/tag/v0.8.0) 2026-12-24 |
| Documented commit | tag `v0.8.0` (`e8b8c8e`) |
| Date | 2026-12-24 |
| Platform | Android 10 (API 29) and later |
| Licence | GPL-3.0-or-later |

## Contents

| # | Document | PDF |
|---|---|---|
| 1 | [Product overview](01-product/product-overview.md) | [PDF](pdf/01-product-overview.pdf) |
| 2 | [Glossary](01-product/glossary.md) | [PDF](pdf/02-glossary.pdf) |
| 3 | [Software requirements specification](02-requirements/srs.md) | [PDF](pdf/03-srs.pdf) |
| 4 | [Use cases](02-requirements/use-cases.md) | [PDF](pdf/04-use-cases.pdf) |
| 5 | [System architecture](03-architecture/system-architecture.md) | [PDF](pdf/05-system-architecture.pdf) |
| 6 | [Architecture decision records](03-architecture/decisions/README.md) | [PDF](pdf/06-decision-records.pdf) |
| 7 | [Detailed design](04-design/detailed-design.md) | [PDF](pdf/07-detailed-design.pdf) |
| 8 | [Data model](04-design/data-model.md) | [PDF](pdf/08-data-model.pdf) |
| 9 | [Interface specification](04-design/interface-specification.md) | [PDF](pdf/09-interface-specification.pdf) |
| 10 | [User interface design](04-design/ui-design.md) | [PDF](pdf/10-ui-design.pdf) |
| 11 | [Security and privacy](05-security/security-and-privacy.md) | [PDF](pdf/11-security-and-privacy.pdf) |
| 12 | [Test strategy](06-quality/test-strategy.md) | [PDF](pdf/12-test-strategy.pdf) |
| 13 | [Test report](06-quality/test-report.md) | [PDF](pdf/13-test-report.pdf) |
| 14 | [Traceability matrix](06-quality/traceability-matrix.md) | [PDF](pdf/14-traceability-matrix.pdf) |
| 15 | [Build and release guide](07-operations/build-and-release.md) | [PDF](pdf/15-build-and-release.pdf) |
| 16 | [User guide](07-operations/user-guide.md) | [PDF](pdf/16-user-guide.pdf) |
| 17 | [Configuration and maintenance](07-operations/configuration-and-maintenance.md) | [PDF](pdf/17-configuration-and-maintenance.pdf) |
| 18 | [Performance report](08-reports/performance-report.md) | [PDF](pdf/18-performance-report.pdf) |
| 19 | [Project status report](08-reports/project-status-report.md) | [PDF](pdf/19-project-status-report.pdf) |
| 20 | [Risk register](08-reports/risk-register.md) | [PDF](pdf/20-risk-register.pdf) |
| 21 | [Test case specification](06-quality/test-cases.md) | [PDF](pdf/21-test-cases.pdf) |
| 22 | [Third-party components](05-security/third-party-components.md) | [PDF](pdf/22-third-party-components.pdf) |

Everything in one file: [AdZero-documentation.pdf](pdf/AdZero-documentation.pdf). Rebuild with `python3 documentation/tools/test_cases.py && python3 documentation/tools/build_pdf.py`.

## Related material in the repository

- `docs/` holds the working records of each milestone: research, spikes, execution plans and validation logs.
- `PRODUCT_SPEC.md`, `ARCHITECTURE.md` and `CHANGELOG.md` sit at the repository root. Where `ARCHITECTURE.md` (early milestones) differs from this set, this set and the code are current.

## Maintenance rules

1. A change in behaviour updates the requirement, its design section and its test in the same change.
2. A decision that is expensive to reverse gets a new decision record. Old records are not rewritten.
3. Reports are dated and state the build they measured. A number that was estimated is labelled as an estimate.
