# ADR-0006: Kill switch as a tunnel that forwards nothing

**Context.** A failed tunnel let traffic use the normal network. Only Android's lockdown can block while the application is not running, and only the user can enable it.

**Decision.** While protection is broken, hold a full-route tunnel that nothing reads.

**Consequences.**
- No CPU cost while blocking.
- Covers only failures while AdZero is running. Process death is covered by lockdown alone, and the application says so.
