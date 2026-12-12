# CountRoster for Android

The Android app: the CountRoster web client in a WebView, in one of two
modes chosen on a two-card first screen (SAND Vault's, in CountRoster's
colours) and switched with one tap:

- **Run on this phone** — the web client served by an **on-device engine**,
  the Go server's own code running on the phone. Every feature; data stays
  on the device, and **Settings → Sync** can point the engine at a server, as
  before.
- **Connect to a server** — a thin client: the server's own web client, in
  the WebView, locked to that server's origin. Nothing runs on the phone.

Design: [`MOBILE.md`](../../MOBILE.md).

```
SetupActivity (first screen) ──> MainActivity (strip + WebView)
                                   ├─ on this phone ──http://127.0.0.1:<port>──> engine ──> SQLite on the device
                                   │                                               └── sync mode ──> https://your-server/api
                                   └─ server ─────────http(s)://your-server/  (the server's web client)
```

### Modes and switching

The rules are plain Kotlin in `:core` (`ModeSwitch`, `Origin`), JVM-tested
(`ModeSwitchTest`, `OriginTest`); `:app` is glue.

- **First screen.** A fresh install sees it once. An install that already
  has engine data (`files/engine/countroster.sqlite` or `engine.json`, i.e.
  an upgrade) skips it and stays on the phone, exactly as before.
- **One tap.** Settings → About names the mode ("On this phone" / "Server ·
  pi.local") and offers "Switch to …" the other one; **Change…** beside it
  reopens the first screen, which is also where the server address is
  changed. The web client draws these and passes the taps to the app over
  the bridge (`appMode`, `switchMode`, `openModeSetup`). The launcher icon's
  long-press has the same switch as a dynamic shortcut, labelled for where
  it goes; it names its target mode, so a stale one never flips the app back.
- **Never stranded.** A one-line strip above the page carries the same two
  controls, but only when the page can't (`ModeStrip` in `:core`): a server
  whose web client predates them never asks the app for its mode, so the
  strip appears a few seconds after its page loads; and it always shows over
  the app's own error screen, which is the way back to the phone when a
  server can't be reached.
- **Lossless.** Each mode keeps its own state: the server address in the
  app's preferences, the engine's data in `files/engine`. Switching to a
  server stops the engine; switching back starts it over the same data.
  With no address remembered, the switch opens the first screen with the
  server card chosen; Continue lands on the server, Back leaves the phone
  mode as it was.
- **Thin client.** The WebView only navigates within the server's origin
  (scheme, host, port; a bare `pi.local` means `http://pi.local:8787`);
  everything else opens in the browser. The native bridge works against the
  server too (saving a backup fetches it with the WebView's cookies; quick-log
  shortcuts open in whichever mode is current). There is no network search:
  the server has no discovery responder, so the address is typed.
- While on a server, the hourly cloud-backup tick does nothing (no engine is
  started for it); the engine's schedule picks up when the app is back on
  the phone, since `next_run_at` lives in its database.

## Build

```bash
scripts/build-android.sh                 # → app/build/outputs/apk/debug/app-debug.apk
scripts/build-android.sh :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
cd apps/android && ./gradlew --no-daemon -PcoreOnly :core:test   # the mode rules; no SDK, Go or Node
```

Needs Node, Go, JDK 17+ and the Android SDK (`ANDROID_HOME`). No NDK — the
engine is pure Go. The script builds the web client with `--mode native`,
cross-compiles the engine (static binaries, via
`server/cmd/engine/build-android-engines.sh`) into `app/src/main/jniLibs/<abi>/libcountroster_engine.so`
(arm64-v8a for phones; x86_64 for emulators and ChromeOS, plus a host-native
copy for the JVM tests), then runs Gradle with the calendar version. The
x86_64 engine is built with a patched SQLite syscall shim
([`server/cmd/engine/androidlibc`](../../server/cmd/engine/androidlibc/README.md)),
because Android's seccomp filter kills the legacy x86_64 syscalls the stock
one makes.
Gradle refuses to build if those binaries are missing.

Release signing reads `COUNTROSTER_KEYSTORE`, `COUNTROSTER_KEYSTORE_PASSWORD`,
`COUNTROSTER_KEY_ALIAS` and `COUNTROSTER_KEY_PASSWORD`; without them a release
build is signed with the debug key.

## Releases

A release (a commit on `main` that names its own version in `CHANGELOG.md`,
or a `v*` tag) publishes the server binaries (`.github/workflows/release.yml`)
and **`countroster-android.apk`** (with a
`.sha256`) on the same GitHub release. Install it by opening the APK on the
phone (allow "install unknown apps" for your browser or file manager).
Later releases install over it and keep the data.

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
it installs, but never over a release signed with another key. CI proves the signing
path on every push with a throwaway key.

## How the pieces fit

| Piece | Role |
|---|---|
| `engine/EngineCommand`, `ReadyLine`, `EngineProcess` | The launcher contract with `server/cmd/engine`: flags, the secret in the environment, the READY line, exit on stdin EOF. |
| `EngineHost` | Owns the engine process: starts it, restarts it on a timezone change, tells the UI when a new one is up. |
| `DnsWatcher` | Hands the engine the network's DNS servers — a cgo-free Go binary can't find them on Android. |
| `:core` (`ModeSwitch`, `Origin`, `DevFlash`) | Where a launch goes, what a switch does from each state, when the fallback strip shows (`ModeStrip`), the strip and shortcut targets, address parsing and the origin lock, the developer badge's timeline (read from the web client's keyframes by its test). |
| `SetupActivity` | The two-card first screen: address entry with validation, version line, developer badge. |
| `ModeStore`, `ModeShortcut` | The remembered mode and server address; the launcher's switch shortcut. |
| `MainActivity` | The WebView (and the fallback mode strip), kept on the current mode's origin; the switch; file picking, edge-to-edge insets, back navigation. |
| `bridge/*`, `ServerDownload` | `window.CountRosterNative` (see `apps/web/src/lib/platform.ts`): saving files (from the engine, or from the server with the WebView's cookies), pinning quick-log shortcuts. |
| `CloudBackupWorker` | An hourly WorkManager tick so scheduled cloud backups run while the app is closed (phone mode only). |

## Tests

- `core/src/test` — the mode rules, address parsing and the origin lock,
  and the badge timeline against `apps/web/src/styles.css`.
- `app/src/test` — JVM unit tests, including `RealEngineTest`, which drives
  the real engine (a host-native build) through the Kotlin launcher.
- `app/src/androidTest` — on a device or emulator: the engine starts from
  the native library directory, stamps the device's timezone, resolves
  hostnames, the WebView renders the app, and a switch to a server and
  back keeps both modes' state.
- `server/cmd/engine/seccomp_linux_test.go` — the engine under Android's
  exact app seccomp allowlist, generated from AOSP's policy files. CI runs
  it for x86_64 and, on an arm64 runner, for the shipping arm64 binary.

CI runs all of them (`.github/workflows/android.yml`).
