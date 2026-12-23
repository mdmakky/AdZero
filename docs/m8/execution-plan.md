# M8 execution plan

One commit per step, targeted tests per step, no full regression or benchmarks (owner rule).

1. Docs (this folder).
2. Encrypted backup: `BackupCrypto` and its JVM tests, repository, view model, dialogs, strings, UI test.
3. Community filters: adblock lines, duplicate refusal, `RuleCheck`, overlap, presets, UI; engine and data tests.
4. Build and release: dependency verification, version derivation, `scripts/release.sh`, `scripts/apkcompare.py`, release docs, fastlane changelog, F-Droid draft.
5. Polish: onboarding permissions page, tile prompt, message review.
6. Verify: debug and unsigned release build, two-checkout reproducibility check of the final commit, CHANGELOG, status in README.
