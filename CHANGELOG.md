# Changelog

Releases are `vYEAR.MONTH.PATCH` — a calendar version taken from the commit:
YEAR.MONTH is the month it was committed (UTC) and PATCH is the repository's
commit count, so `v2026.10.512` is commit 512, made in October 2026. See
[`server/internal/version/version.go`](./server/internal/version/version.go).
(Releases up to `v1.1.98` used the older `vMAJOR.MINOR.PATCH` scheme.)

Each section below is the body of the corresponding GitHub release;
[`.github/workflows/release.yml`](./.github/workflows/release.yml) reads it
straight out of this file. The heading is also the gate: a commit on `main`
whose version has a section here is released as that version, and any other
push to `main` is not a release. A `v*` tag (or a `release/v*` branch) works
too. A heading must name the tag exactly — the workflow refuses to publish a tag
that isn't the version its commit builds, or one this file doesn't name.

## Unreleased

**The Android app: connect to a server, or run natively on the phone.**

- A new first screen asks where your trackers are — **Connect to a server**
  (your CountRoster server's web app, on the phone) or **Run on this phone**.
  Switching between them is one tap from either side (the mode badge, the
  bar above the server's page, or a long-press on the app icon) and never
  moves or deletes data.
- **Run on this phone** is now a native app (Kotlin, Jetpack Compose) with
  the web app's screens: Home, tracker pages with breakdowns, entries and
  notes (with their edit history), the tracker form with custom fields and
  period windows, quick log, Groups and Data. Its database has the server's
  schema, and it exports and restores the same `.countroster.zip` bundle, so
  data moves between phone and server either way. Not in the phone app yet:
  spending imports, cloud backup, trend charts, Log multiple, section
  rearranging (all still on a server).
- The app no longer runs the Go server inside it, and **Sync** is replaced by
  *Connect to a server*. Upgrading preselects what you used; if the phone
  still holds the earlier app's data, the phone app's Data page offers to
  bring it over.

## v2026.11.127 — the Android app, attached

**Downloads:** `countroster-linux-arm64` (the server, `.sha256` beside it) and
**`countroster-android.apk`**, the Android app. On the phone, open
`https://github.com/chinmay28/countroster/releases/latest/download/countroster-android.apk`.

v2026.11.126 was meant to be the first release with the phone app, but the
release attached it only when a signing key was configured, and none was, so
it shipped the server alone. The APK is now always attached: signed with the
release key when the repository has one (the `COUNTROSTER_ANDROID_*` secrets,
or the `ANDROID_KEYSTORE_BASE64` / `ANDROID_KEYSTORE_PASSWORD` pair every
Harbor app reads), and with a debug key otherwise. A debug-signed build
installs, but a later release signed with the real key can't install over it:
moving across means one uninstall, which deletes the app's on-device data, so
export a backup from **Data** first.

## v2026.11.126 — CountRoster for Android

The first release on the calendar version, and the first with the phone app.

**Downloads:** `countroster-linux-arm64` (the server, static, web client
embedded, `.sha256` beside it) and **`countroster-android.apk`**, the Android
app. On the phone, open
`https://github.com/chinmay28/countroster/releases/latest/download/countroster-android.apk`;
later releases install over it and keep the data. (The APK is attached when the
repository's `COUNTROSTER_ANDROID_*` signing secrets are set.)

### CountRoster for Android

The same app on a phone, local-first: the server's own Go engine runs on the
device, so your trackers live on the phone and work with no server and no
network. **Data → Sync** points it at a CountRoster server instead, sharing one
dataset with every synced phone and browser. Quick-log shortcuts pin to the home
screen, scheduled cloud backups run while the app is closed, and the app
recovers by itself if the WebView's renderer dies. See
[`apps/android/README.md`](./apps/android/README.md) and [`MOBILE.md`](./MOBILE.md).

### Also in this release

- **Versions follow the calendar:** `vYEAR.MONTH.<commit count>`, taken from
  the commit, so nothing is bumped by hand.
- **Releases publish from `main`** when this file names the commit's version,
  as SandHarbor's do.
- **Read a value in a second unit** (migration 011), and the quick log types
  snapshot readings on the keypad and fits a phone's screen.
- **Period tables** gain a change column; snapshot ranges open where the last
  one closed; the details window's arrows point the way a calendar does.
- **The PWA installs properly on Android Chrome** (PNG icons, a pinned app id).
- **`quickstart.sh --uninstall`** removes the service in one line.
- **Licensing:** ready for dual licensing — contributions run through the CLA.

## v1.1.98 — Go server, spending imports, custom fields, cloud backup

The first release since `v1.0.0`, and the largest change in the project's life:
the backend was **rewritten in Go**, so a deployment is now one static binary
with the PWA baked in — no Node, no `node_modules`, no runtime dependencies at
all. The REST API, SQL schema, on-disk SQLite file, and backup format are
bit-compatible with the TypeScript server, so an existing install upgrades in
place and opens the same database file it already had.

On top of that: credit-card spending imports, custom fields per tracker,
custom period windows, a phone-sized quick-log screen installable on its own,
and automatic backup to Dropbox or Google Drive.

**Downloads.** This release ships a prebuilt **`linux/arm64`** binary
(`countroster-linux-arm64`, with a `.sha256` beside it) — a static, CGO-free
executable with the web client embedded. Raspberry Pi and arm64 VM users can now
install without a toolchain:

```bash
curl -fsSL https://raw.githubusercontent.com/chinmay28/countroster/main/scripts/quickstart.sh \
  | sudo COUNTROSTER_INSTALL=release bash
```

Other architectures keep building from source (the default) — the quick start
is unchanged for them.

### The server is now Go

- **Rewrote the backend in Go: one static binary, zero contract changes**
  (#52). Domain services, migrations, stats, backup, and the HTTP layer all
  moved to `server/`, over `modernc.org/sqlite` (pure Go, so `CGO_ENABLED=0`
  yields a fully static binary). The API test suite pins the wire contract —
  snake_case fields, `0 | 1` flags, the same status codes — and the PWA was not
  changed at all. The binary embeds the built PWA and serves it from the same
  origin, so production is one process and no CORS.
- **`countroster serve` subcommand with real CLI flags** (#55): `--host`,
  `--port`, `--db`, `--web-dist`, each overriding its env-var fallback, plus
  `countroster version`.
- **Web tooling: npm audit fixes and deprecation cleanup** (#54).

### Track spending: credit-card imports

- **Import, review, and auto-categorize credit-card transactions** (#56). Drop
  in a CSV, review what it found, and file rows against trackers; learned rules
  categorize the obvious ones next time.
- **Real-world CSV shapes**: Empower's title line above the header and its
  `Firm Name` column (#57), plus **Chase and US Bank** exports (#61).
- **Review-queue ergonomics** (#58, #59): undo for a row you just filed, delete
  and clear for dismissed rows, `Clear all` to drop a whole import, and a fix
  for the table overflowing on a phone.

### Custom fields, and periods that match your day

- **Custom fields per tracker** (#72). A tracker's value is *how much*; a field
  records anything else worth keeping per entry — `choice`, `flag`, `number`, or
  `text`. A choice answer is a real foreign key, so it can be renamed without
  orphaning the entries filed against it. No field is ever mandatory by design,
  so adding one never invalidates entries logged before it.
- **Custom period windows** (#71): a day can run 7:00 AM → 6:59 AM, a month the
  8th → the 7th, a year April → March. Totals, streaks, and charts all bucket by
  the tracker's own window.
- **Read a tracker by its periods** (#73): three entry views and reorderable
  detail sections.
- **Step through reset windows** from the current-window tab, with the latest
  window on the left (#86, #87).
- Entry-field layout: two centred columns (#75), and the entry table's
  *Answers* merged into one *Notes* column (#76).

### A quick-log screen for phones

- **A dedicated per-tracker quick-log screen** (#64), **installable as its own
  Home Screen app** (#65) — one tap from the home screen to one tracker's keypad.
- Backdating from the quick screen (#67), swapped Home/Details links (#68), and
  three fixes for how iOS resolves an installed app's start URL and service
  worker (#66, #69, #70).
- Hidden mode now stays unlocked across the quick-log screen (#79).

### Automatic cloud backup

- **Back up automatically to a Dropbox or Google Drive folder** (#83) on an
  `hourly | daily | weekly | monthly` schedule — the same `.countroster.zip`
  bundle the Data page exports. `next_run_at` lives in the database, so a server
  that was off over its deadline picks the run up on the next tick.
- **Set it up from the Data page, and connect Dropbox without a redirect**
  (#84). Each deployment registers its own OAuth app (a self-hosted server has
  no predictable redirect URI), and the paste-a-code flow exists for LAN servers
  that have no https origin at all. Tokens live only in the server's SQLite
  file: they are redacted from the API and deliberately excluded from the backup
  bundle, so an export is never also a credential file.

### Versioning

- **The app now versions itself `vMAJOR.MINOR.<commit count>`** (#77), shown in
  the header, printed by `countroster version`, returned by `/api/health`, and
  recorded in backup manifests.
- **A shallow clone no longer reports a fake patch number** (#78) — it reports
  `0`, the "unstamped build" marker, and the quick start clones with
  `--filter=blob:none` so the count is real.

### Smaller changes and fixes

- Derived snapshot trends plot one settled point per instant (#62) and collapse
  per day rather than per instant (#63).
- A new tracker defaults to the number kind (#80).
- A developer badge in the header, signed with the developer's GitHub handle
  (#81, #82).
- The "when" picker opens in place, and the total is paced against yesterday
  (#85).
- Fixed horizontal panning on the mobile home screen (#60), and kept the
  tracker-card total clear of the corner log button (#53).
- Removed the quick-add preset chips from the keypad panel (#74).

## v1.0.0 — Pure TypeScript web app

See the [v1.0.0 release notes](https://github.com/chinmay28/countroster/releases/tag/v1.0.0).
