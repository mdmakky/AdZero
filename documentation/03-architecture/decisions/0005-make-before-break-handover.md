# ADR-0005: Replace tunnels make-before-break

**Context.** Closing one tunnel before opening the next left traffic outside the VPN for a moment.

**Decision.** Establish the replacement while the old tunnel still serves, stop the old one, close it, then serve the new one. Keep the application list identical in all modes.

**Consequences.**
- No gap when the firewall or lockdown changes mode (measured on emulator and device).
- Excluding an application to force a reset was rejected: Android then creates a new VPN network, with a gap of about 30 ms on Android 15.
