# Use cases

## 1. Use case diagram

```mermaid
flowchart LR
    U((User))
    S((Android system))
    subgraph AdZero
        UC1([Turn protection on and off])
        UC2([Allow a blocked domain])
        UC3([Manage blocklists])
        UC4([Block an app's network])
        UC5([Use a banking app])
        UC6([Block internet on failure])
        UC7([Review activity])
        UC8([Back up and restore])
        UC9([Restore protection])
    end
    U --- UC1 & UC2 & UC3 & UC4 & UC5 & UC6 & UC7 & UC8
    S --- UC9
```

## 2. Descriptions

| ID | Use case | Precondition | Main flow | Alternative flows |
|---|---|---|---|---|
| UC1 | Turn protection on | App installed | User switches on; accepts disclosure and Android consent; state becomes ON | Consent refused: stays off with an explanation |
| UC2 | Allow a blocked domain | Logging on | Open log, pick the domain, choose Always allow | Domain still blocked for up to about a minute because of caching |
| UC3 | Manage blocklists | None | Add from catalogue, URL or file; enable by category | Download fails: previous list kept |
| UC4 | Block an app | 64-bit device | Enable firewall; choose networks per app | 32-bit device: feature unavailable |
| UC5 | Use a banking app | Usage access, app selected | Open the app; AdZero pauses; leave; protection resumes | Lockdown on: no pause, reason shown |
| UC6 | Block on failure | Kill switch on | Tunnel fails; traffic blocked; AdZero retries | User turns protection off: traffic released |
| UC7 | Review activity | Logging on | Open reports and log | Logging off: nothing recorded |
| UC8 | Back up and restore | None | Export with optional password; restore after preview | Wrong password or altered file: refused |
| UC9 | Restore protection | Protection was on | Boot or update; service restarts | Another VPN active: AdZero does not take over |
