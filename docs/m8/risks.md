# M8 risks

- **Forgotten password:**
  - An encrypted backup cannot be recovered without it. The export dialog says so; there is no reset.
- **Key derivation time:**
  - 600,000 PBKDF2 rounds take about a second on a mid-range phone; slower phones wait longer.
  - It runs off the main thread with a progress state. The count is stored in the file, so it can change later.
- **Wrong password and damaged file look the same** (GCM). The message names both.
- **Dependency verification friction:**
  - A new dependency, or a task that resolves an artifact not yet listed, fails the build until the metadata is regenerated (`./gradlew --write-verification-metadata sha256 …`). Documented in `release.md`.
- **Reproducibility:**
  - Byte-identical on one macOS host only. F-Droid's Linux build, compiler and JDK are not verified. The project does not claim reproducibility until F-Droid or another independent party builds a match.
- **Adblock-syntax lists:**
  - Exceptions (`@@`) and options are ignored, so such a list can block more than its author intends. The catalog includes only domain-format lists.
- **Overlap check memory:**
  - One temporary set per list, up to about 3 MB for 400k names. It runs only when the user asks.
- **Big presets:** HaGeZi Pro is about 240k names. Memory against the 60 MB ceiling is unmeasured (same as the M7 threat lists).
