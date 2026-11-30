# CountRoster on mobile — design

> **Superseded (v2026.11.x, Unreleased):** the Android app no longer runs the
> Go server on the phone. This file used to describe that design — an
> on-device engine (`server/cmd/engine`) exec'd from the APK, a loopback
> secret, DNS and timezone hand-offs, and a Sync mode that proxied `/api` to
> a server. It is in the git history. What replaced it is below; the build
> and the contracts are in [apps/android/README.md](./apps/android/README.md),
> the user guide in [docs/android.md](./docs/android.md).

## 1. Two modes, chosen on the first screen

| Mode | What runs | Data |
|---|---|---|
| **Connect to a server** | The server's own web client, in a web view locked to its origin. | The server's SQLite file, shared with every device. |
| **Run on this phone** | A native Kotlin / Jetpack Compose app. No server process, no web view, no network. | A SQLite file in the app's private storage, with the server's schema. |

Switching between them is one tap from either side and touches neither
side's data (`apps/android/core/.../mode/ModeState.kt`).

## 2. Why native rather than the server in a process

The engine worked, but it carried a lot to make a cgo-free Go binary at home
on Android: a patched musl syscall shim for x86_64 seccomp, DNS servers fed
from the shell, the timezone passed on the command line, a per-launch secret
on loopback, a supervising host, a WorkManager tick for cloud backup. A
native app needs none of it, and it is a phone app rather than a web page in
a frame.

The cost is a second implementation of the domain, and the risk is drift.
That is answered by making the phone a *port*, not a rewrite, and by tests
that fail on drift:

- the phone runs the server's migrations, copied verbatim and compared with
  the Go source on every test run;
- the domain services are the Go services with their SQL unchanged, and the
  Go suites are ported case by case;
- the backup bundle is byte-compatible — the phone re-hashes the TS core's
  golden bundle and a Go-exported bundle to the checksums they carry.

## 3. What stays from the engine era

- `server/cmd/engine` and `server/internal/engine` remain in the repository
  and in `go test ./...`, but nothing builds or ships them. The web client's
  engine-aware bits (`SyncSettings`, `EngineContext`, `--mode native`) stay
  inert: a server answers `/_engine/status` with a 404 or the SPA shell,
  which the client reads as "no engine".
- The native bridge `window.CountRosterNative` (`apps/web/src/lib/platform.ts`)
  is unchanged and still served by the web view in server mode: `saveUrl`
  (downloads a same-origin path and saves it where the user picks) and
  `pinShortcut` (a launcher shortcut to a tracker's quick-log screen, which
  opens the native quick log in phone mode).

## 4. iOS

Not built. The same split would apply: a `WKWebView` for server mode (the
bridge is async so a message-handler host can implement it), and a native
app over the same schema and bundle.
