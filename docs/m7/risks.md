# M7 risks and limitations

- **Pinned resolver addresses:** a custom resolver's host is resolved once, when it is saved. If its addresses change, it fails until it is checked again. The app says so and offers to check it.
- **DoT and captive portals or firewalled networks:** port 853 is often blocked. The fallback (if set) or a DoH preset keeps lookups working; DoT never falls back to plaintext.
- **DoT reads cannot be cancelled mid-read;** they are bounded by the 4 s socket timeout.
- **Automation runs only while protection runs,** like the firewall itself. Android gives no screen or network broadcasts to a stopped app, and a separate service for this is ruled out.
- **Metered** is Android's flag. Some Wi-Fi hotspots are metered, and some users mark networks by hand.
- **Quick Settings:** Android may refuse to start a foreground service from the tile on some versions; the tile then opens the app. Tile state refreshes only while the panel is open, as Android designs it.
- **Threat lists** block names that third parties list. A match is not proof that a site or app is malicious, and lists can be wrong or late.
- **Health** reflects what AdZero can see. It cannot detect another app's own DNS or a VPN that Android hides.
- **Memory with big threat lists:** TIF medium (~288k) and Phishing.Database (~393k) add to the compiled filter. They are opt-in and not measured against the 60 MB ceiling.
