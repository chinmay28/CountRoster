# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

CountRoster is an "anything tracker" (habits, meds, symptoms, spending, moods). It is a **client-server** application: a thin browser client over a shared backend, so every device — desktop or mobile — reads and writes the same data.

- `server/` — the **Go** backend: domain layer (schema, services, aggregations, backup) + REST API over a `modernc.org/sqlite` file. Compiles to **one static binary** that also serves the PWA. This SQLite file is the single shared source of truth.
- `apps/web` (`@countroster/web`) — a mobile-friendly, installable **PWA** (Vite + React) that talks to the server over HTTP and behaves like an app.
- `apps/android` — the **Android app**: a thin Kotlin shell whose WebView shows the same web client, in one of two modes picked on a two-card first screen and switched in one tap: **Run on this phone** — served by an **on-device engine** (`server/cmd/engine`, the server's own Go code as a child process; local data by default, **Sync** proxies `/api` to a server) — or **Connect to a server**, a thin client showing a server's own web client. See `MOBILE.md` and `apps/android/README.md`.
- `packages/core` (`@countroster/core`) — the *original* TypeScript domain layer, now retained **only** as the web client's type source and in-memory test double. It is not the production path.

> **History:** this project began *local-first* (per-device SQLite; Expo shells), pivoted to client-server on Node/Express/TypeScript, and was then **rewritten in Go** with zero contract changes — the REST API, SQL schema, on-disk SQLite file, and backup format are bit-compatible with the TS implementation, and the UI didn't change at all. Parts of `DESIGN.md`/`DEPLOYMENT.md` describe the older eras — they're marked where superseded. There is **no auth** by design: the server runs on a trusted network (LAN/Tailscale/VPN).

See `DESIGN.md` for architecture, `server/README.md` and `apps/web/README.md` for specifics.

## Commands

Run from the repo root:

```bash
npm install          # Node >= 20.10 (build/dev tooling for the TS workspaces)
npm test             # vitest (core + web) AND `go test ./...` (server)
npm run build        # TS workspaces + `go build` → server/bin/countroster
npm run typecheck    # tsc --noEmit + `go vet`
```

Go-only iteration (fast):

```bash
cd server
go test ./...        # the authoritative domain + API suites
go build ./...       # compile check
```

Android (needs JDK 17+ and the Android SDK; no NDK): `scripts/build-android.sh [gradle tasks]` — builds the native web bundle, cross-compiles the engine into `apps/android/app/src/main/jniLibs/`, then runs Gradle (default `assembleDebug`). JVM tests: `:core:test` (the mode rules; `cd apps/android && ./gradlew --no-daemon -PcoreOnly :core:test` needs no SDK, Go or Node) and `:app:testDebugUnitTest`; CI (`.github/workflows/android.yml`) also runs `:app:lintDebug` and instrumented tests on an emulator.

Run the app in development (two processes; **build core first** so the web client's imported types exist):

```bash
npm run build --workspace @countroster/core          # web imports the compiled core's types
(cd server && go run ./cmd/countroster serve)         # API on http://localhost:8787 (config via serve flags: --db/--port/--host)
npm run dev   --workspace @countroster/web            # PWA on http://localhost:5173, proxies /api → server
```

The `serve` subcommand (also the default with no args) takes `--host`, `--port`, `--db`, and `--web-dist` flags; each **overrides** its env-var fallback (`HOST`, `PORT`, `COUNTROSTER_DB`, `WEB_DIST`), which overrides the built-in default. Prefer the flags — the env vars remain only as fallbacks (and for the Node-era quickstart path). `countroster version`/`--version` prints the version.

In production the Go binary serves the built `apps/web/dist` (embedded at build time or via `--web-dist`) from the same origin with an SPA fallback — one process, no CORS.

Single Go package test: `go test ./internal/core -run TestStreak` inside `server/`. Single web test: `npx vitest run src/app/app.test.tsx` inside `apps/web`.

There is no linter/formatter beyond `gofmt`/`go vet` (server) and TypeScript strict mode (web).

## Architecture

```
browser PWA (apps/web)  ──HTTP/REST──>  Go server (server/)  ──>  SQLite file
```

The client holds **no business logic** — it's a typed HTTP client whose service objects (`apps/web/src/api/client.ts`) mirror the domain service interfaces, so React pages call `core.trackers.list()` etc. regardless of whether that's a local TS core (component tests) or the API client (production). All domain logic lives in `server/internal/core` and runs server-side.

### The wire contract is frozen

The PWA is compiled against the REST API's exact shapes: snake_case JSON field names, `0 | 1` integer flags (`is_derived`, `is_hidden`, `is_snapshot`, `week_start`), explicit `null`s, `{"error": …}` error bodies, statuses 201/204/400/404/409. `server/internal/api/api_test.go` pins the contract; change it only together with `apps/web/src/api/client.ts` and the TS types in `packages/core`.

### The Storage contract is SQL

`storage.Storage` (`server/internal/storage`) is a 4-method interface: `Exec`, `Query`, `Transaction`, `Close`. **Domain services write raw parameterized SQL; the adapter never parses or rewrites it.** SQL *is* the contract. The engine is `modernc.org/sqlite` (pure Go — this is what keeps the binary CGO-free/static), file-backed in production, `:memory:` in tests. WAL mode, foreign keys ON, single pooled connection.

### Composition root

`internal/stack` does: open storage → `migrate.Run` → `core.New(storage, clock)` → backup → cloud → `api.New(...)`. Both `cmd/countroster` (the server) and `internal/engine` (the phone) build exactly this — keep it the one place. The web handler (SPA fallback, quick-log shell) is `internal/web`. `core.App` bundles the services (`Trackers`, `Fields`, `Entries`, `Notes`, `Groups`, `Stats`, `Transactions`); backup is `backup.Service`.

### Service layer (`server/internal/core`)

Pattern across all services (ported from the TS core):

- **Validate inputs** at the top of write methods via the parsers in `validate.go` (a port of the Zod schemas — same defaults, same limits, presence-aware so PATCH distinguishes absent / null / value).
- **Insert → re-`Get()` → return** the persisted row, so callers always see DB-resolved defaults.
- IDs come from `ids.New()` (UUIDv7 — timestamp-sortable, monotonic within a millisecond; SQL tie-breaks on `id` rely on this).
- **Never call `time.Now()` for persisted timestamps.** Go through the injected `Clock` (`internal/timeutil`) so tests are deterministic. Timestamps are stored as **ISO 8601 with a local offset** (`ToLocalISO`), not UTC `Z` — the offset is needed for correct local-day bucketing. SQL range comparisons use `julianday()` so mixed offsets compare as instants.

Errors map to HTTP in `api.handleErr`: `ValidationError`→400, `NotFoundError`→404, `DerivedTrackerError`→400, `TrackerInUseError`→409, anything else→500.

### Trackers carry custom fields; entries carry the answers

A tracker's `value` is *how much*; a `tracker_fields` row is anything else worth recording per entry (`choice`, `flag`, `number`, `text`), and `entry_field_values` holds one entry's answer to one field. The column an answer lands in follows the field's kind — `choice → option_id`, `flag`/`number → number_value`, `text → text_value` — so a choice answer is a real foreign key into `tracker_field_options`, not a string.

Over the wire an `Entry` grows a `fields` array (always present, `[]` when there are none); writes take the inverse `"fields": {"<field_id>": answer}` map, and a patch rewrites only the fields it names. Answers are resolved and validated *before* the entry row is inserted, so a rejected one never leaves a half-described entry. `FieldService.Replace` is a wholesale replace that honors supplied ids — that's what lets a rename keep the answers already filed against a field.

**No field is ever mandatory** — leaving one blank is always valid, and there is no `required` flag by design. That's what stops a new field from invalidating entries logged before it, or from breaking a client that doesn't know about it. Don't add one. See `DESIGN.md` §6.6.

### Notes carry an append-only edit log

`Notes.Update` runs in a transaction: it inserts the *previous* body into `note_edits` before updating the row, and no-ops if nothing changed. Entries and notes are hard-deleted; trackers soft-delete via `archived_at`.

### Migrations are append-only

`server/internal/migrate` holds the numbered migrations (SQL copied **verbatim** from the TS core — both implementations must produce identical databases) and the runner (reads `schema_version` from `app_meta`, applies pending migrations in one transaction, idempotent).

**Never edit a shipped migration — add a new one.** When you change the schema, update in lockstep: the migration SQL, the row structs in `internal/core/types.go`, the validators in `internal/core/validate.go`, the backup table list in `internal/backup/tables.go`, **and** the TS mirrors (`packages/core/src/schema/{tables,validators}.ts` + a matching TS migration) so the web test double stays faithful. (`cloud_backup_settings` and `cloud_provider_credentials`, migrations 009/010, are deliberately left out of the backup list — they hold OAuth tokens and client secrets. See below.)

### Automatic cloud backup lives in `internal/cloud`

`server/internal/cloud` uploads the bundle to a Dropbox / Google Drive folder
on a schedule (`off|hourly|daily|weekly|monthly`), configured from the Data
page. Three layers, and only one of them knows a third party exists:
`Provider` (OAuth + browse + upload, one per service), `Service` (the
`cloud_backup_settings` singleton row, token refresh, when the next run is
due), `Scheduler` (a goroutine polling once a minute). Provider base URLs are
struct fields so tests point them at `httptest` servers.

Three rules to preserve:

- **The settings row is not in the backup bundle** (`internal/backup/tables.go`
  deliberately omits it) and **never leaves over the API** (`cloud.PublicSettings`
  is redacted). It holds OAuth tokens; an export is the documented egress point
  and must not double as a credential file, and a restore must not repoint a
  server at another machine's cloud account.
- **No shipped OAuth identity.** A self-hosted server has an unpredictable
  origin and providers pre-register redirect URIs, so one shipped client id
  can't serve every install. Each deployment registers its own app; the client
  id is entered on the Settings page (`cloud_provider_credentials`, migration 010)
  with `--dropbox-client-id` / `--google-client-id` as the fallback — settings
  row wins. `Provider.WithCredentials` is how the resolved pair reaches a
  provider, so never bake credentials in at construction. Changing a client id
  disconnects the account: tokens belong to the client that minted them.
- **`next_run_at` lives in the database**, not in a timer — that's what lets a
  server that was off over its deadline pick the run up on the next tick.
- **Two connect modes.** Redirect (provider → `cloud.CallbackPath`) and paste
  (`mode: "paste"` → no redirect URI at all; the provider shows a code the user
  pastes back via `/complete`). Paste exists because the redirect flow needs a
  pre-registered https origin a LAN server doesn't have. A code issued without
  a redirect URI **must be redeemed without one** — that's why the pending
  record threads an empty redirect URI through to `Exchange`. Gated by
  `Provider.SupportsCodePaste`; `Service.RedirectSupported` picks the default.

The cloud routes add two statuses to `api.handleErr`: `cloud.ConfigError`→400
(a setup gap the caller can close) and `cloud.ProviderError`→502 (the failure
came from Dropbox/Google). `api.New` takes the service as its fourth argument
and skips the routes when it's nil.

### The Cashbacks import lives in `internal/cashbacks`

`server/internal/cashbacks` pulls card transactions from a Cashbacks server
into the transactions inbox: `Client.Fetch` (one GET of Cashbacks'
`/api/v1/transactions/export`, redirects not followed) and `Service` (the
`cashbacks_settings` singleton row: address and token, entered on the Settings
page). It is a pull, made when the owner presses the button, for the days they
name. Like the cloud settings, **the row is not in the backup bundle and the
token never leaves over the API** (`cashbacks.Settings` has no token field).
Its errors map in `api.handleErr`: `cashbacks.ConfigError`→400,
`cashbacks.SourceError`→502. `api.New` takes the service as its fifth
argument and skips the routes when it's nil.

### Backup format is cross-implementation

`internal/backup` produces/consumes the `.countroster.zip` bundle (manifest + `all.json` + CSVs, stored uncompressed). The manifest checksum is SHA-256 over the **JavaScript-canonical** JSON serialization of the tables — `internal/jsjson` reproduces `JSON.stringify` byte-for-byte (ECMA number formatting, minimal escaping, insertion-ordered keys). Golden fixtures in `internal/backup/testdata/` (a bundle exported by the TS implementation) prove bundles round-trip across implementations; don't regenerate them casually. (Reminders were removed as a feature; the `reminders` table remains in the schema because migrations are append-only and old backups must round-trip.)

### Versioning is `vYEAR.MONTH.<commit count>`, all from the commit

A calendar version taken entirely from the commit being built: YEAR.MONTH is
HEAD's **committer date, in UTC**, and the patch is the repository's commit
count (`git rev-list --count HEAD`), so `v2026.10.512` is commit 512, made in
October 2026. The month moves by itself with the first commit of a new month;
there is nothing to bump. It is **never the build clock**: the same commit
always builds the same version, which is what lets the release workflow refuse
a tag that isn't its commit's version. The month is unpadded, which keeps the
tag valid semver. `scripts/version.mjs` is the one place it's assembled:
`--ldflags` prints the `-X …version.Year/Month/Patch` flags every Go build
stamps with (`build:server`, the release workflow, `build-android.sh`,
`quickstart.sh`), and Vite's `define` inlines the same string into the bundle
(`apps/web/build-version.ts`). An unstamped `go build` inside a checkout still
gets YEAR.MONTH from the commit time Go embeds (`vcs.time`, read the same UTC
way) and reports patch `0`; `go run`/`go test` report `v0.0.0`. The web reads
it from `apps/web/src/version.ts`. **Don't assert the literal version string
in a test**, because it changes with every commit.

The count needs the full commit graph: a `--depth 1` clone answers it with `1`,
silently. `version.mjs` refuses a shallow repo (reports 0 instead of the fake
count), `quickstart.sh` clones with `--filter=blob:none`, and the release
workflow checks out with `fetch-depth: 0` — keep all three, and don't
reintroduce `--depth 1` anywhere that feeds a build.

A push to `main` whose commit's version has a `## <version>` section in
`CHANGELOG.md` — or a `v*` tag, or a `release/v*` branch for a checkout that
can't push tags (the release then creates the tag) — runs
`.github/workflows/release.yml`. The changelog heading is the gate, as in
SandHarbor: any other push to `main` is skipped, and a tag the changelog
doesn't name fails. It builds the static
`linux/<arch>` binaries (`GOARCHES` in that file — `arm64` today) with the PWA
embedded, publishes them with a `.sha256` beside each, and takes the release
body from the matching `## <tag>` section of `CHANGELOG.md`. It refuses to
publish if the tag isn't the version that commit builds, so tag the commit whose
count matches. `quickstart.sh` consumes exactly those assets when run with
`COUNTROSTER_INSTALL=release` — the asset names are the contract between the
two, so rename one and you must rename the other. A second job attaches
`countroster-android.apk`, signed with the `COUNTROSTER_ANDROID_*` key (or the
shared `ANDROID_KEYSTORE_*` pair) when the secrets exist, and with the runner's
debug key, with a warning, when they don't.

### The mobile engine (`internal/engine`, `cmd/engine`, `apps/android`)

The Android app execs `cmd/engine` (packaged as `jniLibs/<abi>/libcountroster_engine.so`, built by `scripts/build-android.sh`) and points a WebView at it on loopback. `/api` goes to the local stack or, in sync mode, through a reverse proxy to a server; `/_engine/*` is the engine's own API (mode switch, safety bundles, DNS, cloud tick) and never exists on a server. Rules:

- **Launcher contract** — flags, `COUNTROSTER_ENGINE_SECRET` in the env, one `COUNTROSTER_ENGINE_READY {…}` stdout line, exit on stdin EOF. Defined in `cmd/engine/main.go`, mirrored by `apps/android/.../engine/EngineCommand.kt` + `ReadyLine.kt`; change both together.
- **Everything behind the per-launch secret** (`engine.Gate`: cookie for the WebView, bearer for the shell) — loopback ports are reachable by every app on a phone. The proxy must never forward it.
- **Go on Android has no timezone and no DNS without cgo**: the engine sets `time.Local` from `--tz` (and embeds tzdata) and resolves through `engine.DNS`, fed by the shell. Keep the engine `CGO_ENABLED=0`.
- **x86_64 needs the patched syscall shim.** On x86_64, modernc's musl uses legacy syscalls (`lstat`, `access`, `open`, …) that Android's app seccomp filter kills with SIGSYS (arm64 has none). The x86_64 engine is built by `server/cmd/engine/androidlibc/build-amd64.sh` against a patched `syscall_musl.go` pinned by `BASE_SHA256`; a modernc upgrade fails that build until the overlay is re-derived. `COUNTROSTER_SECCOMP_TEST=1 go test ./cmd/engine` runs the engine under Android's exact app seccomp allowlist (`cmd/engine/android_policy_test.go`, generated by `testdata/gen_android_policy.go` from AOSP's files in `testdata/bionic`); CI runs it on x86_64 and, for the shipping arm64 binary, on an arm64 runner.
- **`api.APILevel`** (reported by `/api/health`) — bump it whenever the API gains something a client may send or rely on. A synced app refuses (and won't write to) a server below its level, because validators silently drop unknown fields.
- Mode switches move data **before** flipping and take a safety bundle before anything overwrites data; the local DB is never deleted. `engine.json` (the mode) stays out of SQLite and the backup bundle.
- The native bridge is `window.CountRosterNative` (`apps/web/src/lib/platform.ts`, `apps/android/.../bridge/`): synchronous `capabilities()`, async `postMessage` RPC — keep it async so an iOS host can implement it.

The web client renders mobile-only UI (Sync settings, home-screen pin) only when `/_engine/status` or the bridge answers, so the PWA is unaffected. The engine embeds the `vite build --mode native` bundle (no service worker).

### The app's two modes (`apps/android`)

Separate from the engine's local/sync switch above: the *app* runs either the engine (**Run on this phone**, everything above) or a thin client (**Connect to a server**: the server's own web client, in the WebView, nothing running on the phone). A two-card first screen (`SetupActivity`, after SAND Vault's) picks one on a fresh install; an install that already has engine data skips it and stays on the phone. The Settings page's About section (web client, over the bridge: `appMode` / `switchMode` / `openModeSetup`) and a dynamic launcher shortcut switch in one tap; a native strip above the page is only the fallback for a page that can't (`ModeStrip`: an older server's client never calls `appMode`; an unreachable server shows the app's error screen) — don't remove it, a thin client on an old server would have no way back. Rules:

- **Decisions live in `:core`** (`apps/android/core`, plain Kotlin, no Android imports, JVM-tested): `ModeSwitch` (where a launch goes, what a switch does from each state, the strip/shortcut target), `ModeStrip` (when the fallback strip shows), `Origin` (address parsing; a bare host means port 8787), `DevFlash` (the badge timeline, tested against `styles.css`). `:app` is glue. **No domain logic in Kotlin** — the phone mode is the Go engine, not a port.
- **Switching moves no data.** The server address lives in the app's preferences (`ModeStore`), the engine's data in `files/engine`; a switch touches neither. Leaving the phone stops the engine, coming back starts it; the cloud-backup worker does nothing while on a server. With no address, the switch opens the first screen and saves nothing until Continue.
- **The thin client is origin-locked**: the WebView navigates only within the server's scheme/host/port, everything else opens in the browser, and the bridge answers only that page. `network_security_config.xml` allows cleartext because LAN servers are plain http.
- The server has no discovery responder, so the address is typed; adding one would be a server change (keep it additive).

### Aggregations

`internal/core/periods.go` (`bucketStart`/`bucketEnd`/`bucketLabel`) implements day/week/month/year bucketing in host-local time, mirroring the JS `Date` math of the original. Boundaries come from the tracker's `PeriodWindow` — `day_start_minute`, `week_start`, `month_start_day`, `year_start_month` — so a day can run 7:00 AM → 6:59 AM, a month the 8th → the 7th, a year April → March (see DESIGN.md Appendix B). It does **not yet** honor custom timezones; that work belongs in this file when added, alongside the TS mirror in `packages/core/src/aggregations/periods.ts` and the web client's `apps/web/src/lib/range.ts` (which passes a tracker straight in as its window).

## Testing conventions

- Go tests live next to the code (`server/internal/**/*_test.go`), one suite per original vitest file. Each test opens a fresh `:memory:` DB via `newTestApp` (fixed clock `2026-05-25T12:00:00.000-07:00`, advanced with `setTime`).
- Cross-implementation guarantees are golden-fixture tests: `internal/jsjson` (number/string formatting vs `JSON.stringify`) and `internal/backup` (a Node-exported bundle must import with checksums verifying).
- Web component tests (`apps/web`) still run against the TS core over a `MemoryAdapter` (`makeTestCore`) — that's why `packages/core` remains. Keep its validators/types in lockstep with the Go ones.
- TS tests use vitest with globals **off**: import `describe/it/expect` explicitly; note the `.js` extension on relative imports in `.ts` files.

## Conventions to preserve

- The Go server owns all HTTP; **no React or network code in `packages/core`**, no business logic in `apps/web`.
- `CGO_ENABLED=0` must keep working — don't introduce cgo dependencies; the single-static-binary deploy depends on it.
- TS workspaces stay ESM-only (`"type": "module"`), strict mode with `noUncheckedIndexedAccess` and `exactOptionalPropertyTypes`.
- The PWA service worker must **not** cache `/api` (see `apps/web/vite.config.ts`).

## Licensing & contributions

- CountRoster is licensed **`AGPL-3.0-only`** (`LICENSE` is the canonical GNU AGPL-3.0 text). Every workspace `package.json` carries `"license": "AGPL-3.0-only"`; keep that field on any new package you add.
- **Dual licensing is the plan** (`LICENSING.md`): the public code is AGPL, and the maintainer also ships builds under other terms — an iOS App Store build can't be AGPL (App Store terms conflict with AGPL §10). That only works for code the project owns, so:
- **Shipped dependencies must be permissive** (MIT/ISC/BSD/Apache-2.0/…), not merely AGPL-compatible — no GPL/LGPL/AGPL/MPL, which couldn't be relicensed. `node scripts/licenses.mjs check` (CI: `licenses.yml`) enforces it across the Go binaries (`go list -deps` of `cmd/countroster` + `cmd/engine`), production npm packages and the Android Gradle deps (`ANDROID_GROUP_LICENSES` in `scripts/licenses-lib.mjs` — a new Gradle group must be added there). The same script writes `apps/web/public/third-party-notices.txt` (web `prebuild`, `build-android.sh`), linked from the Settings page's About section.
- **Contributions run through the CLA** (`CLA.md`, v2): one explicit signature per contributor via the CLA Assistant bot (`.github/workflows/cla.yml`, signatures on the `cla-signatures` branch; the maintainer's own PRs are skipped), plus a DCO `Signed-off-by` on every commit — commit with `git commit -s`. The CLA grants the maintainer (and successors/assigns) relicensing rights, app stores included; preserve that in any contribution tooling.
- **The name/logo aren't AGPL-licensed** — forks must rebrand (`LICENSING.md`).
- It's a network app, so **AGPL §13 applies to operators**: a modified server offered over a network must make its source available. Keep that note in the user-facing docs (`README.md`, `DEPLOYMENT.md`).
- See `CONTRIBUTING.md` for the contributor workflow.
