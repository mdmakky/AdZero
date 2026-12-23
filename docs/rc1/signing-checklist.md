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

Build from a normal `git clone`, never from a git worktree. In a worktree `.git` is a file, so the APK records `NO_VALID_GIT_FOUND` instead of the commit, and the F-Droid comparison fails.

Use the release commit. Use the tag `v0.8.0` once you have created it; until then, use the full commit hash of the final `main` merge.

```sh
# 5a. Fresh clone, outside every existing checkout. A local clone works before anything is pushed.
git clone /Users/makky/Desktop/AdZero ~/adzero-release-0.8.0
cd ~/adzero-release-0.8.0
git checkout v0.8.0                      # or: git checkout <full commit hash>
test -d .git && echo "normal clone"      # must print "normal clone" (a worktree has a .git file)
git status --short                       # must print nothing
git log -1 --format=%H                   # write this hash down; it goes in the release notes and F-Droid metadata

# 5b. SDK location. A fresh clone has no local.properties.
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools   # this Mac (same as sdk.dir in local.properties)

# 5c. Signing variables (step 4), only in this shell.
export ADZERO_KEYSTORE=/path/on/offline/media/adzero-release.jks
export ADZERO_KEY_ALIAS=adzero
read -rs ADZERO_KEYSTORE_PASSWORD && export ADZERO_KEYSTORE_PASSWORD
export ADZERO_KEY_PASSWORD="$ADZERO_KEYSTORE_PASSWORD"

# 5d. Build, check and checksum.
scripts/release.sh

# 5e. Remove the secrets from the shell at once.
unset ADZERO_KEYSTORE_PASSWORD ADZERO_KEY_PASSWORD ADZERO_KEYSTORE ADZERO_KEY_ALIAS
```

What `scripts/release.sh` does:
1. Refuses to run with uncommitted changes. Tested in RC1: exit 1, "The checkout has uncommitted changes…".
2. Builds with `--no-configuration-cache --no-build-cache clean :app:assembleRelease`. With the configuration cache off, Gradle does not store the signing values on disk.
3. Runs `apksigner verify --print-certs` and prints two lines: "Verified using v2 scheme" and `Signer #1 certificate SHA-256 digest`. It prints no password.
4. Writes `release/0.8.0/AdZero-0.8.0.apk` and `AdZero-0.8.0.apk.sha256`. `release/` is git-ignored.

It does **not** check that HEAD carries a tag, or that the fingerprint is yours. Steps 5a and 6 do that.

## 6. Verify the signed APK

Run these in the clone. None of them needs the password.

```sh
cd ~/adzero-release-0.8.0/release/0.8.0
APKSIGNER=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)apksigner

# 6a. Signature: must exit 0 and show "Verified using v2 scheme (APK Signature Scheme v2): true".
"$APKSIGNER" verify --verbose --print-certs AdZero-0.8.0.apk | grep -E "^Verifies|Verified using v2|Signer #1 certificate SHA-256"

# 6b. Fingerprint. apksigner prints lower case without colons, keytool prints upper case with colons.
#     Compare both forms (keytool asks for the store password; type it, it is not echoed).
apk=$("$APKSIGNER" verify --print-certs AdZero-0.8.0.apk | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
key=$(keytool -list -v -keystore /path/on/offline/media/adzero-release.jks -alias adzero | sed -n 's/^.*SHA256: //p' | tr -d ':' | tr 'A-F' 'a-f')
[ -n "$apk" ] && [ "$apk" = "$key" ] && echo "fingerprint MATCHES: $apk" || echo "fingerprint DIFFERENT: do not publish"

# 6c. Checksum: must print "AdZero-0.8.0.apk: OK".
shasum -a 256 -c AdZero-0.8.0.apk.sha256
cat AdZero-0.8.0.apk.sha256              # the line you publish next to the APK
```

You can also compare `apk` against the fingerprint you wrote down in step 3, without opening the keystore again.

## 7. Before you publish

- [ ] Step 5a printed "normal clone", `git status --short` was empty, and HEAD is the release commit or tag.
- [ ] 6a: "Verifies" and "Verified using v2 scheme (APK Signature Scheme v2): true".
- [ ] 6b: "fingerprint MATCHES".
- [ ] 6c: "AdZero-0.8.0.apk: OK".
- [ ] You installed it on a test phone. A phone with a debug-signed build, such as the S20, refuses it: back up, uninstall, install, restore (see below).
- [ ] The variables are unset (`env | grep ADZERO_` prints nothing), and no key file sits inside any checkout.

## The S20 and the release key

The S20 runs builds signed with the public Android debug key. Android accepts an update only from the same key, so the first release-key APK cannot replace it. To move the S20 to the release key:

1. In AdZero: Settings, Backup, export with a password.
2. Copy the backup file off the phone.
3. Uninstall AdZero.
4. Install the signed APK.
5. Restore the backup.

Do these steps yourself. They remove the app's data from the phone.
