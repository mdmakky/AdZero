# ADR-0004: Pause the VPN for banking apps

**Context.** Some banking applications refuse to run while a VPN is active. Excluding an application from the tunnel changes the application list and still leaves a VPN visible on the device.

**Decision.** Take the tunnel down while a selected application is in front, detected with Usage access.

**Consequences.**
- Nothing is filtered in any application during a pause.
- Incompatible with lockdown.
- No accessibility permission is used.
