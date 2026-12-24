# Traceability matrix

Requirements from the [SRS](../02-requirements/srs.md) mapped to the test classes that exercise them.

| Requirement | Verification |
|---|---|
| FR-01 to FR-04 | `AppFlowTest`, `ProtectionTest`, `RetryPolicyTest` |
| FR-10, FR-11, FR-12 | `:engine` unit tests, `ProtectionTest` |
| FR-13, FR-14 | `:core:data` tests, filter screen tests, `ListUpdateJobTest` |
| FR-15 | `RewardTest`, reward screen tests |
| FR-20 to FR-22 | `FirewallTest`, `ProfilesTest`, firewall screen tests |
| FR-23 | `HandoverTest`, `TunnelHandoverTest` |
| FR-30 to FR-34 | `KillSwitchTest`, `KillSwitchScreenTest`, `HomeScreenTest` |
| FR-40 to FR-42 | `BankingTest`, `BankingPolicy` unit tests, `BankingScreenTest` |
| FR-50, FR-51 | `PrivacyTest`, activity and privacy screen tests |
| FR-52 | `DiagnosticChecksTest`, `ChecksScreenTest` |
| FR-53 | `SpeedTest`, `SpeedMeterTest` |
| FR-54, FR-55 | Backup codec, crypto and repository tests |
| NFR-03, NFR-04, NFR-10 | [Performance report](../08-reports/performance-report.md) |
