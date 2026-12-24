# ADR-0001: Filter with a local VPN, DNS-only by default

**Context.** Blocking must work without root and without a remote server. `VpnService` is the only Android interface that lets an application see other applications' traffic.

**Decision.** Run a VPN that ends on the device. By default, route only two virtual DNS addresses into it.

**Consequences.**
- Low CPU and battery cost: other traffic never enters the application.
- Only lookups can be filtered. Advertisements from a content address cannot be removed.
- A DNS-only tunnel cannot be used under lockdown, so a full tunnel is substituted there.
