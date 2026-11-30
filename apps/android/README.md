# CountRoster for Android

Two ways to use CountRoster on a phone, chosen on the first screen and
switchable at any time:

- **Connect to a server** — the CountRoster server's own web client, in a web
  view locked to the server's origin. One dataset shared with every browser
  and phone that uses that server.
- **Run on this phone** — a native app (Kotlin, Jetpack Compose) with its own
  database in the app's private storage. No server process, no web view, no
  network.

```
MainActivity (router) ─┬─> SetupActivity      the two-card first screen
                       ├─> ServerActivity     web view ──https://your-server/
                       └─> PhoneActivity      Compose UI ──> :core ──> SQLite (files/phone)
```

The user guide is [docs/android.md](../../docs/android.md).

## Modules

| Module | What it is |
|---|---|
| `:core` | Plain Kotlin, no Android imports, JVM-tested. Every decision and all of the phone app's domain: a port of `server/internal/core` (trackers, fields, entries, notes, groups, stats, period windows), `internal/backup` and `internal/jsjson`, the web client's display logic (`apps/web/src/lib`), and the mode rules. |
| `:app` | Android glue: the router, the first screen, the web view and its bridge, the Compose screens, and `AndroidStorage` — `:core`'s storage contract over the framework's SQLite. |

### How the native app stays the server's twin

The phone database **is** a CountRoster database. `:core` runs the server's
migrations, copied verbatim (`core/db/Migrations.kt`), and the domain services
are the Go services with their SQL unchanged, over the same validators (same
defaults, limits and error messages). The contract is held by tests, not by
care:

- `MigrationsTest` reads `server/internal/migrate/migrations.go` and
  `server/internal/backup/tables.go` and fails on any drift — so a schema
  change on the server fails `:core:test` until it is ported.
- The Go core's suites are ported case by case (`core/src/test/.../domain`),
  the period-bucketing cases included and repeated in three zones.
- `BundleTest` imports the TypeScript core's golden bundle
  (`server/internal/backup/testdata`) and a bundle exported by the Go server
  (`core/src/test/resources/go-bundle.zip`), and requires the re-hash to equal
  the checksum each carries. A bundle exported here restores on a server and
  vice versa.
- `JsJsonTest` runs the JSON.stringify golden files `internal/jsjson` uses.

Two statements differ, because Android 8–10 ship SQLite older than 3.24: the
migration runner and "add to group" use `INSERT OR REPLACE` / `INSERT OR
IGNORE` where the server uses `ON CONFLICT`. They write the same rows.

The tests run against a real SQLite (sqlite-jdbc, test-only); `AppSmokeTest`
covers the framework's SQLite on a device.

### Switching modes

`core/mode/ModeState.kt` holds every rule (`ModeSwitchTest`): each mode keeps
its own state — the server address in preferences, the phone database in
`files/phone` — and a switch touches neither. The switch is one tap from both
modes: the mode badge in the native app's header (and its menu), and the bar
above the web view. The launcher icon's long-press shortcuts do the same.
Switching to a server with no address yet opens the address screen; Back
returns to the phone, unchanged.

### Coming from the engine-based app

Earlier versions ran the Go server (`server/cmd/engine`) inside the APK. It is
gone from the APK. On upgrade the first screen preselects what that app was
doing (its `engine.json`: local → this phone, sync → that server, address
filled in), and the phone app offers once, on the Data page, to bring the old
on-device database across. It does that through the bundle path — export,
checksum, import — so only the bundle tables come over (not the old engine's
cloud credentials), and the old file is left in place.

## Build

```bash
scripts/build-android.sh                     # → app/build/outputs/apk/debug/app-debug.apk
scripts/build-android.sh :core:test :app:lintDebug :app:assembleRelease
cd apps/android && ./gradlew --no-daemon -PcoreOnly :core:test   # no Android SDK needed
```

Needs Node (the version and the licence notices), JDK 17+ and the Android SDK
(`ANDROID_HOME`). Not Go. Use `--no-daemon --max-workers=2` on shared build
machines.

Release signing reads `COUNTROSTER_KEYSTORE`, `COUNTROSTER_KEYSTORE_PASSWORD`,
`COUNTROSTER_KEY_ALIAS` and `COUNTROSTER_KEY_PASSWORD`; without them a release
build is signed with the debug key.

## Releases

A release (a commit on `main` that names its own version in `CHANGELOG.md`,
or a `v*` tag) publishes the server binaries (`.github/workflows/release.yml`)
and **`countroster-android.apk`** (with a `.sha256`) on the same GitHub
release. Install it by opening the APK on the phone (allow "install unknown
apps" for your browser or file manager). Later releases install over it and
keep the data.

One-time setup: make a key, and add it as repository secrets.

```bash
keytool -genkeypair -keystore countroster-release.keystore -alias countroster \
  -keyalg RSA -keysize 4096 -validity 36500
base64 -w0 countroster-release.keystore   # → COUNTROSTER_ANDROID_KEYSTORE_BASE64
```

| Secret | Value |
|---|---|
| `COUNTROSTER_ANDROID_KEYSTORE_BASE64` | the base64 line above |
| `COUNTROSTER_ANDROID_KEYSTORE_PASSWORD` | the keystore password |
| `COUNTROSTER_ANDROID_KEY_ALIAS` | `countroster` |
| `COUNTROSTER_ANDROID_KEY_PASSWORD` | the key password (often the same) |

Instead of these four, the release also accepts the pair every Harbor app
reads: `ANDROID_KEYSTORE_BASE64` and `ANDROID_KEYSTORE_PASSWORD` (a PKCS12
keystore, alias `harbor`, whose key password is the store password). One key
then signs all of them.

**Keep the keystore safe, and keep it forever.** Android only installs an
update signed with the same key, so a lost key means users must uninstall
(losing their on-device data) to move to the next release. Without the
secrets, the release job signs the APK with the runner's debug key and warns:
it installs, but never over a release signed with another key. CI proves the
signing path on every push with a throwaway key.

## How the pieces fit

| Piece | Role |
|---|---|
| `MainActivity` | The launcher entry: routes a launch, a mode-switch shortcut or a pinned quick-log shortcut to its screen. |
| `ModeStore` | The remembered mode and server address; the old engine's leftovers. |
| `SetupActivity` | The first screen (Compose). |
| `ServerActivity` | The web view, kept on the server's origin; the mode bar; file picking, saving, back navigation, renderer-crash recovery. |
| `bridge/*` | `window.CountRosterNative` (`apps/web/src/lib/platform.ts`): saving a download, pinning quick-log shortcuts. |
| `PhoneActivity`, `phone/ui/*` | The native app: Home, a tracker (summary, breakdowns, log, entries three ways, notes with history), the tracker form with custom fields and period windows, quick log, Groups, Data. |
| `phone/PhoneData`, `AndroidStorage` | The phone database and `:core`'s storage over it; the legacy migration. |

Shipped dependencies are AndroidX/Compose (Apache-2.0) and the Kotlin
libraries; `node scripts/licenses.mjs check` reads `app/build.gradle.kts`, so
versions are spelled out there rather than taken from the Compose BOM.

## Tests

- `core/src/test` — JUnit on the JVM: the ported Go and web suites, the
  bundle and JSON golden fixtures, the mode rules.
- `app/src/test` — the bridge's message parsing, shortcuts and downloads.
- `app/src/androidTest` (`AppSmokeTest`) — on a device or emulator: the phone
  database through the framework's SQLite in the device's zone, a bundle
  round trip, the router sending each mode to its screen, the web view on its
  origin with the bridge, and switching that keeps both modes' state.

CI runs all three (`.github/workflows/android.yml`).
