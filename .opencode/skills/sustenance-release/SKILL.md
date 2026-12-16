---
name: sustenance-release
description: Build signed R8 release APKs for Sustenance's phone and Wear OS apps, publish a GitHub Release with notes comparing changes since the previous version, and install and verify the release on the developer's Pixel phone and Pixel Watch. Use when cutting/publishing a new version, building release APKs, or installing R8 builds on the Pixel devices.
---

# Sustenance Release

Build signed, R8-minified release APKs for both modules, publish a GitHub Release with merged notes comparing changes since the previous release, and install the release on the developer's phone and watch.

### Preconditions

- Clean `main` synced with `origin` (`git status --short --branch`), on JDK 17.
- `app/build.gradle.kts` and `wear/build.gradle.kts` both have the next `versionCode` (+1) and matching `versionName`; they must stay in step.
- `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` exists (<=500 chars, Play Store limit).
- Release signing is configured locally via root `keystore.properties` (or `SUSTENANCE_*` env vars). Without it, Gradle emits unsigned APKs — stop and fix signing before distributing; phone and Wear companion must be signed with the same key or the Data Layer never syncs.
- `gh` is authenticated for the repo (`gh auth status`) and `adb` sees the devices (`adb devices -l`).

### 1. Build both release APKs

```bash
./gradlew :app:assembleRelease :wear:assembleRelease
```

This runs `minifyReleaseWithR8`, resource shrinking and `lintVitalRelease` for both modules.

Outputs:

- `app/build/outputs/apk/release/app-release.apk`
- `wear/build/outputs/apk/release/wear-release.apk`

### 2. Verify both APKs are signed with the same certificate

```bash
APKSIGNER=$(ls -d ~/Android/Sdk/build-tools/*/apksigner | sort -V | tail -1)
for f in app/build/outputs/apk/release/*.apk wear/build/outputs/apk/release/*.apk; do
  echo "== $f"
  "$APKSIGNER" verify --print-certs "$f" | grep -E "certificate SHA-256|DN"
done
```

The SHA-256 digest must match between phone and watch APKs.

### 3. Stage release assets

Use the same asset naming as previous releases (`sustenance-v<version>.apk`, `sustenance-wear-v<version>.apk`):

```bash
VERSION=1.9.8   # versionName without the leading "v"
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk "dist/sustenance-v${VERSION}.apk"
cp wear/build/outputs/apk/release/wear-release.apk "dist/sustenance-wear-v${VERSION}.apk"
```

### 4. Tag and publish the GitHub Release

Inspect what changed since the previous release tag so the notes summarise the delta honestly:

```bash
PREV=1.9.7      # previous release tag (`gh release list -L 3` shows it)
git log --oneline "${PREV}..HEAD"
```

Write the release notes to a temp file (e.g. `/tmp/opencode/release-notes-${VERSION}.md`). Follow the existing format: `## Changes since <prev>` with short sections (Food logging, Appearance, Android & polish, etc.) and a `### Downloads` section listing both asset filenames plus a note that the Wear companion needs the same signing key for Data Layer sync.

Publish notes via `gh release create`, mirroring how recent releases are cut:

```bash
# Recent releases use a bare tag (1.9.7, 1.9.8). Push ONLY this tag, not a v-prefixed
# tag: release.yml fires on `v*` and would create a separate release with generated notes.
git tag "$VERSION"
git push origin "$VERSION"
gh release create "$VERSION" \
  "dist/sustenance-v${VERSION}.apk" \
  "dist/sustenance-wear-v${VERSION}.apk" \
  --title "$VERSION" \
  --notes-file "/tmp/opencode/release-notes-${VERSION}.md" \
  --latest
```

Verify the release and its assets (do not use unsupported `--json isLatest`; `isLatest` is not a field):

```bash
gh release view "$VERSION" --json tagName,name,isPrerelease,isDraft,publishedAt,url,assets
gh release list -L 3
```

### 5. Install R8 releases on the Pixel and Pixel Watch

Discover serials from `adb devices -l` by model (`Pixel_9`, `Google_Pixel_Watch_2`) — serials change between sessions. Both devices install the same package id `xyz.draumaz.sustenance`:

```bash
PIXEL=adb-52220DLAQ001KK-Yiyw5t._adb-tls-connect._tcp
WATCH=adb-39301RTJWNDEE7-kxlpmB._adb-tls-connect._tcp

# Phone: R8 release replaces the store copy in place.
adb -s "$PIXEL" install -r "dist/sustenance-v${VERSION}.apk"
adb -s "$PIXEL" shell am start -n xyz.draumaz.sustenance/xyz.draumaz.sustenance.MainActivity
adb -s "$PIXEL" shell dumpsys package xyz.draumaz.sustenance | grep -m2 -E "versionCode|versionName"

# Watch: Wear OS companion (same package id, same signing key).
adb -s "$WATCH" install -r "dist/sustenance-wear-v${VERSION}.apk"
adb -s "$WATCH" shell dumpsys package xyz.draumaz.sustenance | grep -m2 -E "versionCode|versionName"
adb -s "$WATCH" shell cmd package resolve-activity --brief xyz.draumaz.sustenance
adb -s "$WATCH" shell monkey -p xyz.draumaz.sustenance -c android.intent.category.LAUNCHER 1
```

Confirm on both devices:

- Install prints `Success`.
- `dumpsys package` shows the new `versionCode` and `versionName` (no `-debug` suffix).
- Phone launches (`pidof xyz.draumaz.sustenance` non-empty); watch activity resolves to `xyz.draumaz.sustenance/.wear.MainActivity` and launches.

### 6. Commit follow-up docs

If this skill or other docs were edited after tagging, commit and push them on `main` without moving the release tag. Keep `dist/` untracked/uncommitted (build artifact).

### Gotchas

- Release builds are minified + shrunk; verify R8 output on device (launch and check the dashboard/logcat) before announcing success.
- `app` debug builds use package id `xyz.draumaz.sustenance.debug`; release uses `xyz.draumaz.sustenance`. Installing release with `-r` replaces the user's store copy, not the debug copy.
- Do not hand-edit `gradle.lockfile` / `settings-gradle.lockfile`; regenerate with `--write-locks` after dependency changes.
- `keystore.properties` is gitignored and must not be committed; never print its secrets.
