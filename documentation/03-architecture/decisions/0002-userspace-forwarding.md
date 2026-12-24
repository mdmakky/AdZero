# ADR-0002: Firewall by full tunnel and user-space forwarding

**Context.** Blocking an application's direct IP connections needs its packets. Routes apply to the whole VPN, so everyone's traffic must then be forwarded.

**Options.** DNS-level blocking per app; an existing user-space stack; an own stack.

**Decision.** A native engine built on lwIP 2.2.1 (BSD licence), with Kotlin policy and UID lookup.

**Consequences.**
- Real per-app blocking, verified by UID.
- Native code to maintain; 64-bit only; labelled experimental.
