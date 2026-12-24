# ADR-0003: Encrypted DNS only, with no plain-text fallback

**Context.** A silent plain-text fallback would expose lookups exactly when the user believes they are protected.

**Decision.** DoH or DoT with an optional encrypted fallback. If all fail, answer SERVFAIL and say so.

**Consequences.** A resolver outage stops name resolution. Some captive portals fail to log in.
