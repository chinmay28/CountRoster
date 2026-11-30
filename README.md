# CountRoster

An "anything tracker" — habits, medications, symptoms, spending, moods, anything
you want to count or log. Inspired by [Tally](https://apps.apple.com/us/app/tally-the-anything-tracker/id1090990601),
built as a **client-server** app so every device shares one dataset:

- **One shared source of truth.** A small backend owns a single SQLite database;
  desktop and mobile clients all read and write the same data.
- **Mobile-friendly PWA.** The web client is installable and behaves like an app
  on a phone — no app store, no native build.
- **An Android app, two ways.** **Connect to a server** shows your server's
  web app on the phone, sharing its data; **Run on this phone** is a native
  app with the data on the device, offline. Switch in one tap; move data
  between them with a `.countroster.zip` backup
  ([docs/android.md](./docs/android.md), [apps/android](./apps/android/README.md)).
- **Real data export.** Backups are documented open formats (a `.countroster.zip`
  bundle of JSON + per-table CSVs, plus a raw SQLite download).
- **Automatic cloud backup.** Point the server at a folder in your Dropbox or
  Google Drive and it uploads that same bundle hourly, daily, weekly or
  monthly. Connect the account from the Data page; the deployment registers its
  own OAuth app ([DEPLOYMENT.md §0.1](./DEPLOYMENT.md)).
- **Custom fields per tracker.** A tracker's value is *how much*; fields record
  everything else about the same entry. A milk-feeding tracker counts millilitres
  and tags each feed as bottle / formula / breast, flags a wet diaper — then
  breaks the total down by either.
- **Editable journal notes.** With an append-only edit log so history isn't lost.
- **No accounts, no auth.** Meant to run on a trusted network (your LAN, a
  Tailscale tailnet, a VPN). Anyone who can reach the server can use it.

## Layout

```
countroster/
├── DESIGN.md                 # architecture & design document
├── server/                   # the Go backend — REST API + SQLite, compiles to ONE static binary
│   ├── cmd/countroster/      #   entrypoint; embeds the built PWA at release time
│   └── internal/             #   domain services, migrations, stats, backup, HTTP layer
├── packages/
│   └── core/                 # @countroster/core — TS domain types + in-memory test double for the web client
└── apps/
    ├── web/                  # @countroster/web — installable PWA client (Vite + React)
    └── android/              # Android app — a server's web client, or native Kotlin on the phone (core/ + app/)
```

The deployable artifact is a **single static Go binary** (`server/bin/countroster`)
that serves the REST API and the PWA from one origin, with zero runtime
dependencies — Node is only needed at build time to compile the web client.

## Getting started

```bash
npm install                                   # Node >= 20.10 (build/dev tooling)
npm run build --workspace @countroster/core   # the web client imports the core's types

# Terminal 1 — the backend API (Go >= 1.21; newer toolchains fetch automatically):
cd server && go run ./cmd/countroster          # http://localhost:8787

# Terminal 2 — the web client (proxies /api → the server):
npm run dev --workspace @countroster/web       # http://localhost:5173
```

Open `http://localhost:5173`. To use it from your phone, reach the dev server (or
a deployed instance) over your LAN/Tailscale and "Add to Home Screen".

### Quick start on Linux (Ubuntu / Raspberry Pi)

Install CountRoster as a hardened **systemd service** with one command:

```bash
curl -fsSL https://raw.githubusercontent.com/chinmay28/countroster/main/scripts/quickstart.sh | sudo bash
```

(or, from a checkout: `sudo ./scripts/quickstart.sh`)

To remove it, run the same one-liner with `--uninstall`:

```bash
curl -fsSL https://raw.githubusercontent.com/chinmay28/countroster/main/scripts/quickstart.sh | sudo bash -s -- --uninstall
```

That stops and disables the service and removes its unit and everything under
`/opt/countroster` (the clone or the release binary). Your data is kept: the
database and its backups stay in `/var/lib/countroster`, and the `countroster`
user stays too. The uninstall prints the command that deletes both. Node and Go
are left installed.

It installs Node 22 and Go if needed (both build-time only), creates a dedicated
`countroster` system user, compiles the PWA and the static server binary, and runs
it under systemd serving the API + PWA on `http://<host>:8787`.

**Or skip the build entirely** and install the prebuilt binary from the latest
[release](https://github.com/chinmay28/countroster/releases) — no Node, no Go,
no source tree, seconds instead of minutes on a Raspberry Pi:

```bash
curl -fsSL https://raw.githubusercontent.com/chinmay28/countroster/main/scripts/quickstart.sh \
  | sudo COUNTROSTER_INSTALL=release bash
```

The download's checksum is verified before anything is swapped in, and
`COUNTROSTER_RELEASE=v1.1.98` pins a specific release instead of the latest.
Releases publish **`linux/arm64`** today; other architectures build from source
(the default), which works everywhere. Both modes install the same thing — one
static binary with the PWA embedded, under the same unit and the same data
directory — so you can switch between them by re-running with a different
`COUNTROSTER_INSTALL`.

**Re-run it any time to upgrade — installs and upgrades are non-disruptive and
never lose data:**

- The live SQLite database lives at a stable path **outside** the source tree
  (`/var/lib/countroster/`), so rebuilding/pulling can't clobber it.
- Each upgrade quiesces the service, **snapshots the database** (`+ WAL/SHM`) to a
  timestamped backup, then swaps code in. The new build compiles while the old
  version keeps serving, so a failed build leaves the running app untouched.
- After restart it polls `/api/health`; if the new version is unhealthy it **rolls
  back** — to the previous commit when it built from source, to the previous
  binary when it installed a release — and **restores the pre-upgrade snapshot**.
- Schema changes run through the server's append-only, idempotent migration runner.

Override defaults with env vars (`PORT`, `HOST`, `COUNTROSTER_INSTALL`,
`COUNTROSTER_REF`, `COUNTROSTER_RELEASE`, `COUNTROSTER_DATA_DIR`,
`COUNTROSTER_PREFIX`, `COUNTROSTER_USER`, …). The generated
unit is documented at [`deploy/countroster.service`](./deploy/countroster.service).
Manage it with `systemctl status countroster` and `journalctl -u countroster -f`.

### Production (single binary, manual)

```bash
npm run build                                  # core (types) → web (vite) → server (go build)
./server/bin/countroster serve \
  --db ./data/countroster.sqlite               # serves the API *and* the built PWA on one origin
```

To bake the PWA *into* the binary (a truly single-file deploy — this is what
the quick-start does), copy `apps/web/dist/` into `server/cmd/countroster/webdist/`
before `go build`. Otherwise the server falls back to serving the `--web-dist`
directory from disk.

`npm run build` stamps the version into both artifacts. It's
`vYEAR.MONTH.PATCH`, a calendar version taken from the commit: the month it
was committed and the repository's **commit count**, so `v2026.10.512` is
commit 512, made in October 2026. It's shown in the app header, printed by
`countroster version`, and returned by `/api/health`. It updates itself every
month, with nothing to bump, and a build without the full git history reports
patch `0`. See
[`server/README.md`](./server/README.md#version).

Configure the server with `countroster serve` flags — prefer these over the
env vars, which remain only as fallbacks:

| Flag | Env fallback | Default | Meaning |
|---|---|---|---|
| `--port` | `PORT` | `8787` | listen port |
| `--host` | `HOST` | `0.0.0.0` | bind address |
| `--db` | `COUNTROSTER_DB` | `./data/countroster.sqlite` | SQLite file path |
| `--web-dist` | `WEB_DIST` | — | built-client directory; overrides embedded assets |

Each flag wins over its env var, which wins over the default (**flag > env >
default**). See `countroster serve -h`, or [`server/README.md`](./server/README.md#cli).

## Testing & checks

```bash
npm test          # vitest (core test double + web components) + `go test ./...` (domain, API)
npm run typecheck # tsc --noEmit for the TS workspaces + `go vet` for the server
```

The Go suites in `server/internal/` are the authority on domain behavior and
the REST contract; the golden fixtures under `server/internal/backup/testdata/`
pin backup-bundle compatibility with the original TypeScript implementation.

## Documentation

- [DESIGN.md](./DESIGN.md) — architecture, schema, domain API
- [server/README.md](./server/README.md) — the Go backend
- [apps/web/README.md](./apps/web/README.md) — the PWA client
- [DEPLOYMENT.md](./DEPLOYMENT.md) — deploying the server + PWA
- [LICENSING.md](./LICENSING.md) — AGPL plus dual licensing, dependencies, name and logo
- [docs/android.md](./docs/android.md) — the Android app: user guide
- [MOBILE.md](./MOBILE.md) — the Android app's design, and why it no longer runs the server on the phone
- [apps/android/README.md](./apps/android/README.md) — building the Android app

## License

CountRoster is free software licensed under the **GNU Affero General Public
License v3.0** (`AGPL-3.0-only`). See [LICENSE](./LICENSE) for the
full text.

The AGPL is a strong copyleft license: anyone who distributes CountRoster — or
**runs a modified version as a network service** — must make the complete
corresponding source available under the same license. Copyright in the project
is held by Chinmay Manjunath, who may also offer CountRoster under separate
terms: commercial licences, or app-store builds such as a future iOS app,
whose store terms the AGPL doesn't allow. [LICENSING.md](./LICENSING.md)
explains the model, the permissive-dependencies rule, and the name and logo.

> **Note for operators (AGPL §13):** if you run a modified CountRoster server
> that other people interact with over a network, you must offer those users the
> corresponding source of your modified version.

## Contributing

Contributions are welcome — see [CONTRIBUTING.md](./CONTRIBUTING.md). By
contributing you agree to the [Contributor License Agreement](./CLA.md), which
lets the project be offered under both the AGPL and other terms. Sign it once
when the bot asks on your first pull request, and sign off your commits with
`git commit -s`.
