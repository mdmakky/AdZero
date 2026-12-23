# Signing checklist (owner only)

Engineering never creates, sees or stores the release key or its password. Do every step yourself. Never paste the password or the `.jks` file into a chat, ticket, commit or CI log.

The certificate fingerprint (SHA-256) is public. You publish it.

## 1. Create the key (once)

On a machine you trust, ideally offline, with JDK 17 or newer:

```sh
keytool -genkeypair -v \
  -keystore /path/on/offline/media/adzero-release.jks \
  -storetype PKCS12 \
  -alias adzero \
  -keyalg RSA -keysize 4096 \
  -validity 10000 \
  -dname "CN=<name or organisation>, O=<organisation>, C=<two-letter country>"
```

- `keytool` asks for a password twice. Use a long random one from a password manager.
- With PKCS12 the key password is the same as the store password.
- Do not create the key inside the AdZero checkout. The repository ignores `*.jks`, `*.keystore`, `*.p12` and `keystore.properties`, but keep the key out of it anyway.

## 2. Store it

- Copy the `.jks` to two separate offline media, encrypted (for example two encrypted USB drives).
- Keep the password in a password manager, not next to the key.
- **If you lose the key, no installed copy can ever be updated again.** If it leaks, anyone can publish "updates" as AdZero.

## 3. Record the fingerprint

```sh
keytool -list -v -keystore /path/on/offline/media/adzero-release.jks -alias adzero | grep SHA256
```

Write the value down. You need it:
- to check every signed build (step 5);
- for the release notes;
- for F-Droid's `AllowedAPKSigningKeys:` (lower case, no colons).

## 4. Local signing configuration

There is no config file. The build reads four environment variables, only for the shell where you build:

```sh
export ADZERO_KEYSTORE=/path/on/offline/media/adzero-release.jks
export ADZERO_KEY_ALIAS=adzero
read -rs ADZERO_KEYSTORE_PASSWORD && export ADZERO_KEYSTORE_PASSWORD   # typed, not saved in shell history
export ADZERO_KEY_PASSWORD="$ADZERO_KEYSTORE_PASSWORD"                 # same for PKCS12
```

- If `ADZERO_KEYSTORE` is set but another variable is missing, the build fails and names it.
- If `ADZERO_KEYSTORE` is not set, the build is unsigned.

## 5. Build the signed release

From a clean, normal `git clone` of the release tag, not a git worktree. In a worktree the APK records no commit, and the F-Droid comparison then fails:

```sh
git status --short        # must print nothing (untracked files are ignored)
scripts/release.sh
unset ADZERO_KEYSTORE_PASSWORD ADZERO_KEY_PASSWORD
```

`scripts/release.sh` does the following:
1. Refuses to run with uncommitted changes (tested in RC1: exit 1, "The checkout has uncommitted changes…").
2. Builds with `--no-configuration-cache --no-build-cache clean :app:assembleRelease`. With the configuration cache off, Gradle does not store the signing values on disk.
3. Runs `apksigner verify --print-certs` and prints the "Verified using v2 scheme" line and the `Signer #1 certificate SHA-256 digest`.
4. Writes `release/<version>/AdZero-<version>.apk` and `AdZero-<version>.apk.sha256`. `release/` is git-ignored.

**Check:** the printed certificate SHA-256 must equal the fingerprint from step 3. If it does not, do not publish.

## 6. Before you publish

- [ ] `git status --short` was empty and HEAD is the tagged commit.
- [ ] apksigner prints "Verified using v2 scheme (APK Signature Scheme v2): true".
- [ ] The certificate SHA-256 matches your recorded fingerprint.
- [ ] `shasum -a 256 -c AdZero-<version>.apk.sha256` passes in `release/<version>/`.
- [ ] You installed it on a test phone. Note that a phone with a debug-signed build, such as the S20, refuses it: back up, uninstall, install, restore (see below).
- [ ] The password variables are unset, and no key file sits inside the checkout.

## The S20 and the release key

The S20 runs builds signed with the public Android debug key. Android accepts an update only from the same key, so the first release-key APK cannot replace it. To move the S20 to the release key:

1. In AdZero: Settings, Backup, export with a password.
2. Copy the backup file off the phone.
3. Uninstall AdZero.
4. Install the signed APK.
5. Restore the backup.

Do these steps yourself. They remove the app's data from the phone.
