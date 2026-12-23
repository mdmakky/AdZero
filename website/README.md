# AdZero website

Static HTML, CSS and one small script. There is no build step and no dependency.

Preview: `python3 -m http.server 8137 --directory website`, then open http://127.0.0.1:8137.

- Colours mirror `core/design/.../Color.kt`. The font is a subset of the app's `hanken_grotesk.ttf`.
- `assets/screens/` holds real captures of AdZero 0.8.0 (commit 191e578) on an Android 15 emulator. Recapture them when the UI changes.
- Claims come from `CHANGELOG.md`, `PRODUCT_SPEC.md` and the code. Do not add one that the app does not support.

Before publishing:
1. Add the canonical URL, `og:url` and an absolute `og:image` in `index.html`.
2. Link the signed APK, its checksum and the certificate fingerprint in `docs.html#install`, and update the release status there and in the `#get` section.
3. Have the owner review `privacy.html` and add a contact address.
4. Add Banking Mode only once it ships.
