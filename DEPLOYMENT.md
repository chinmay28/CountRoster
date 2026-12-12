# countroster — Deployment Guide

> ## ⚠️ Superseded: this app is now client-server
>
> CountRoster pivoted from local-first (per-device SQLite, App Store / Play Store
> native apps) to a **client-server** model: one backend owns the data, and a PWA
> client serves desktop + mobile. **Deploy the server and the PWA** (next
> section). Everything after it — the Apple Developer / EAS / TestFlight / Play
> Console pipeline — describes the original native plan and is kept only for
> historical reference. You no longer need a paid developer account, EAS, or a
> static-host-only deploy.
>
> ## 0. Deploying CountRoster (server + PWA)
>
> The deployable unit is **one static Go binary** that serves both the REST API
> and the built PWA from the same origin. Node is needed only at build time (to
> compile the web client with Vite); the running service has no JS runtime.
>
> ```bash
> npm ci
> npm run build --workspace @countroster/core      # TS types the web build imports
> npm run build --workspace @countroster/web         # → apps/web/dist (the PWA)
> cp -r apps/web/dist/. server/cmd/countroster/webdist/   # embed the PWA in the binary
> (cd server && CGO_ENABLED=0 go build -trimpath \
>    -ldflags "-s -w -X github.com/chinmay28/countroster/server/internal/version.Patch=$(node ../scripts/version.mjs --patch)" \
>    -o bin/countroster ./cmd/countroster)            # → one static binary
>
> ./server/bin/countroster serve \
>   --db /var/lib/countroster/db.sqlite --port 8787   # API + PWA on one origin
> ```
>
> Configure the server with `countroster serve` flags — `--db`, `--port`,
> `--host`, `--web-dist`. Each overrides its env-var fallback
> (`COUNTROSTER_DB`, `PORT`, `HOST`, `WEB_DIST`), which in turn overrides the
> default (**flag > env > default**). `countroster serve -h` lists them.
>
> - **Persistence is the SQLite file** at `--db` (env `COUNTROSTER_DB`). Back it up (or use the
>   in-app Settings page → bundle / raw SQLite export). Put it on a durable volume.
> - **No auth** — run it on a trusted network. Expose it over **Tailscale** (a
>   tailnet IP / MagicDNS `*.ts.net` name, already in the dev/preview allowlist),
>   a VPN, or a reverse proxy that adds its own access control. Do **not** put it
>   on the open internet unauthenticated.
> - **License obligation (AGPL §13).** CountRoster is `AGPL-3.0-only`. If you
>   deploy a **modified** version that other people use over a network, you must
>   offer those users the complete corresponding source of your modified version
>   (for example, a "Source" link to your fork). Running an *unmodified* build for
>   yourself or your household carries no extra obligation. See [`LICENSE`](./LICENSE).
> - **HTTPS / PWA install:** browsers only allow "Add to Home Screen" / service
>   workers on a secure context (`https://` or `http://localhost`). Tailscale
>   Serve, a reverse proxy with a cert (Caddy/nginx + Let's Encrypt), or a tunnel
>   gives you HTTPS.
>   On Android, Chrome's install sheet saying **"This app cannot be installed"**
>   (offering only "Create shortcut") over a plain `http://<lan-ip>` address is
>   this — open the server through its `https://` name instead.
> - **Process management:** run under systemd / a container; restart on boot.
>   The binary serves the PWA from (in order) `--web-dist` (env `WEB_DIST`),
>   the assets embedded at build time, or `apps/web/dist` relative to the
>   working directory.
> - **Version stamping needs full git history.** The version is
>   `vYEAR.MONTH.PATCH` — a calendar version whose patch number is the
>   repository's commit count — the header and `countroster version` both report
>   it, and `/api/health` returns it. The `-X` flag above is what puts it there;
>   `scripts/version.mjs` is the single place it's assembled (year/month from
>   `server/internal/version/version.go`, patch from `git rev-list --count HEAD`).
>
>   **Don't build from a shallow clone.** A `--depth 1` checkout answers that
>   count with `1` — not an error, just a build that quietly calls itself
>   `v2026.8.1`. `version.mjs` detects shallowness and reports patch **0** instead,
>   so you get a visibly-unstamped `v2026.8.0` rather than a plausible lie, but the
>   real fix is to give the build the history: `--filter=blob:none` instead of
>   `--depth 1` when cloning (full commit graph, only the blobs the checkout
>   needs), or `fetch-depth: 0` on GitHub Actions. A tree with no `.git` at all
>   — a source tarball, a `COPY` that excludes it — also reports patch 0.
>   `scripts/quickstart.sh` handles all of this, including deepening a shallow
>   checkout left behind by an older install.
> - **A reasonable container** is `FROM scratch` **plus CA certificates** —
>   automatic cloud backup makes outbound TLS calls to Dropbox / Google, and a
>   scratch image with no trust store fails them with `x509: certificate signed
>   by unknown authority`. Copy them in (`COPY --from=builder
>   /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/`) or base on
>   `gcr.io/distroless/static`. Run the builds above in a builder stage, then
>   `COPY server/bin/countroster /` and
>   `CMD ["/countroster", "serve", "--db", "/data/countroster.sqlite"]` with the
>   SQLite file on a mounted volume.
>
> ### 0.1 Automatic cloud backup (optional)
>
> The Settings page can have the server export a bundle on a schedule — hourly,
> daily, weekly or monthly — and upload it to a folder the user picks in their
> **Dropbox** or **Google Drive**. It's off until you set it up, and it uploads
> exactly the `.countroster.zip` the download button produces, so anything it
> writes restores through the same Restore box.
>
> **Set up from the Settings page — no shell needed.** Everything below is entered
> in the app itself (Settings → Automatic cloud backup → Set up), including the
> redirect URI, which the page shows with a Copy button. The `--dropbox-client-id`
> / `--google-client-id` flags still work and act as the fallback when nothing
> has been entered, but they exist for automated deployments; a phone has no
> command line, and it shouldn't need one.
>
> **You register the OAuth app, not us.** CountRoster is self-hosted: your
> server lives at an address nobody can predict, and OAuth providers require
> every redirect URI to be registered in advance — so a single shipped
> registration can't cover arbitrary self-hosted origins the way it covers a
> store app's fixed `com.app://` scheme. Hence one app, registered by you. The
> provider sees *your* app asking for access to *your* Drive.
>
> **Dropbox**
>
> 1. Create an app at <https://www.dropbox.com/developers/apps> — *Scoped
>    access* → *Full Dropbox* (or *App folder* if you'd rather it be confined).
> 2. On the **Permissions** tab enable `account_info.read`,
>    `files.metadata.read` and `files.content.write`, then submit.
> 3. On **Settings**, add the redirect URI
>    `https://<your origin>/api/cloud/backup/callback`.
> 4. Paste the app key into Settings → Automatic cloud backup → Dropbox → Set up.
>    The app secret is optional — leave it blank and the PKCE-only flow is used.
>
> **Google Drive**
>
> 1. In the Google Cloud console create a project and enable the **Drive API**.
> 2. Configure the OAuth consent screen. A personal project stays in *Testing*,
>    where you add your own account under *Test users* — that's all a household
>    deployment needs, and it avoids Google's verification review.
> 3. Create an **OAuth client ID** of type *Web application* with the authorized
>    redirect URI `https://<your origin>/api/cloud/backup/callback`.
> 4. Paste the client id **and secret** into Settings → Automatic cloud backup →
>    Google Drive → Set up. Google's web clients require the secret, and the
>    form marks it required for exactly that reason.
>
> The requested scope is full `drive` access. The narrower `drive.file` only
> reaches files the app itself created, which can't browse your existing folders
> or write into one — and choosing an existing folder is the point of the
> feature.
>
> **No https? Use the paste-a-code sign-in (Dropbox).** Both providers require
> an https redirect URI — `localhost` is the only exception — so a server
> reached at `http://192.168.1.7:8787` has nowhere for a redirect to land.
> Dropbox can authorize with **no redirect URI at all**: it shows you a code,
> you paste it back into the Settings page, done. Nothing to register, and the
> flow keeps PKCE and offline access, so scheduled backups still work. The
> page picks this automatically when the origin can't host a redirect, and
> offers it as an alternative when it can.
>
> Google Drive has no equivalent — it withdrew out-of-band authorization
> (`urn:ietf:wg:oauth:2.0:oob`) in 2022 — so Drive needs a real https origin.
> The page says so on the Drive row rather than letting you bounce off
> Google's error page.
>
> **Getting the redirect URI right.** It has to match what you registered,
> character for character — which is why the setup form shows the exact string
> to copy rather than making you assemble it. The server builds it from the
> origin the request arrived on, honoring `X-Forwarded-Proto` /
> `X-Forwarded-Host` so a TLS-terminating proxy works. If your proxy sets
> neither, pin it: `--public-url https://roster.example`
> (env `COUNTROSTER_PUBLIC_URL`).
>
> Note that both providers require an **https** redirect URI (localhost is the
> only exception), so a plain-http LAN deployment can't complete the flow —
> another reason to front the server with Tailscale Serve or a reverse proxy,
> as the PWA install already wants.
>
> **What's stored, and where it isn't.** The client id and secret live in
> `cloud_provider_credentials`; the access and refresh tokens live in the
> `cloud_backup_settings` row of your SQLite file. They are never returned
> by the API — the settings endpoint is redacted — and they are deliberately
> **excluded from the backup bundle** — both tables — so an exported
> `.countroster.zip` is never also a credential file, and restoring one taken on another machine
> can't repoint this server at that machine's cloud account. Treat the SQLite
> file itself as secret-bearing, and remember there's still no auth in front of
> the API: anyone who can reach the server can trigger a backup or disconnect
> the account.
>
> **Failures are visible, not silent.** A run that fails records the provider's
> own message on the settings row; the Settings page shows it, and the server logs
> one line per run. The schedule keeps its interval rather than retrying
> tightly — the usual causes (revoked access, a deleted folder) need a human.
>
> ### Quick start on Linux (Ubuntu / Debian / Raspberry Pi) — systemd
>
> For a bare-metal Pi or VM, [`scripts/quickstart.sh`](./scripts/quickstart.sh)
> installs CountRoster as a **systemd service** in one command:
>
> ```bash
> curl -fsSL https://raw.githubusercontent.com/chinmay28/countroster/main/scripts/quickstart.sh | sudo bash
> ```
>
> Or install the **prebuilt binary from the latest release** instead of building
> from source — no Node, no Go, no clone, seconds instead of minutes on a Pi:
>
> ```bash
> curl -fsSL …/scripts/quickstart.sh | sudo COUNTROSTER_INSTALL=release bash
> ```
>
> | | `COUNTROSTER_INSTALL=source` (default) | `COUNTROSTER_INSTALL=release` |
> |---|---|---|
> | Where the binary comes from | cloned to `/opt/countroster/src` and compiled there | downloaded to `/opt/countroster/bin/countroster` from a GitHub release |
> | Build-time prerequisites | Node 22 + Go (installed automatically) | none — `curl` and `sha256sum` |
> | Architectures | any Go can target | only what the release publishes (**`linux/arm64`** today) |
> | Which version | `COUNTROSTER_REF` (branch/tag/commit, default `main`) | `COUNTROSTER_RELEASE` (`latest` or a tag such as `v1.1.98`) |
> | Integrity check | the source you cloned | the release's `.sha256`, verified before the swap; a mismatch aborts |
> | Rollback if unhealthy | previous commit, rebuilt | previous binary, kept as `countroster.prev` |
>
> Both produce the same artifact — one static binary with the PWA embedded, run
> by the same hardened unit against the same data directory — so re-running with
> the other `COUNTROSTER_INSTALL` switches between them. The release assets are
> built and published by
> [`.github/workflows/release.yml`](./.github/workflows/release.yml) when a commit
> that names its own version in `CHANGELOG.md` lands on `main` (or a `v*` tag or
> `release/v*` branch is pushed); the release body comes from
> [`CHANGELOG.md`](./CHANGELOG.md).
>
> What it does (idempotent — re-run to upgrade):
>
> - Installs Node 22 (via NodeSource) and Go (from go.dev) if suitable ones
>   aren't already present, plus `git`/`curl`. Both are **build-time only** —
>   the running service is a single static binary. (Release mode skips all of
>   this: there is nothing to build.)
> - Creates a dedicated unprivileged `countroster` system user (no login shell).
>   - Clones to `/opt/countroster/src`, builds core → web → static Go binary
>   (with the PWA embedded), and installs the unit at
>   `/etc/systemd/system/countroster.service` (reference copy:
>   [`deploy/countroster.service`](./deploy/countroster.service)). The unit is
>   hardened (`ProtectSystem=strict`, `ProtectHome=true`, `NoNewPrivileges=true`,
>   `ReadWritePaths=/var/lib/countroster`).
> - Enables it for boot and starts it, serving the API + PWA on
>   `http://<host>:8787`.
>
> **Non-disruptive upgrades, no data loss** — the design guarantee:
>
> | Concern | How the installer handles it |
> |---|---|
> | Data lives apart from code | DB at `/var/lib/countroster/countroster.sqlite`; the source tree at `/opt/countroster/src` can be rebuilt/replaced freely. |
> | Consistent backup | On upgrade it **stops the service first**, then snapshots the DB (`+ -wal/-shm`) to `…/backups/countroster-<timestamp>.sqlite` (keeps the newest `BACKUP_KEEP`, default 10). |
> | No downtime on a bad build | The new version is compiled while the old one keeps serving; a build failure never touches the running service. |
> | Self-healing bad release | After restart it polls `/api/health`; if unhealthy it **rolls back** — to the previous commit (source) or the previous binary (release) — **restores the pre-upgrade snapshot**, and restarts — even across the Node→Go implementation boundary. |
> | Schema changes | Applied by the server's append-only, idempotent migration runner on startup (additive; older data stays readable — see §8). The Go server opens the **same SQLite file** the TypeScript server wrote; no data migration is involved. |
>
> Override defaults with env vars: `PORT`, `HOST`, `COUNTROSTER_INSTALL`
> (`source`/`release`), `COUNTROSTER_REF`, `COUNTROSTER_RELEASE`,
> `COUNTROSTER_REPO`, `COUNTROSTER_DATA_DIR`, `COUNTROSTER_PREFIX`,
> `COUNTROSTER_USER`, `INSTALL_NODE` (`auto`/`never`), `INSTALL_GO`
> (`auto`/`never`), `BACKUP_KEEP`. E.g. pin a tag on port 9090:
>
> ```bash
> curl -fsSL …/scripts/quickstart.sh | sudo PORT=9090 COUNTROSTER_REF=v0.2.0 bash
>
> # or the prebuilt binary from a specific release:
> curl -fsSL …/scripts/quickstart.sh \
>   | sudo PORT=9090 COUNTROSTER_INSTALL=release COUNTROSTER_RELEASE=v1.1.98 bash
> ```
>
> Manage it with the usual systemd verbs:
>
> ```bash
> systemctl status  countroster
> systemctl restart countroster
> journalctl -u countroster -f
> ```
>
> **Uninstall** with the same one-liner and a flag (pass the same env vars as
> the install if you overrode `COUNTROSTER_PREFIX`, `COUNTROSTER_DATA_DIR` or
> `COUNTROSTER_USER`):
>
> ```bash
> curl -fsSL https://raw.githubusercontent.com/chinmay28/countroster/main/scripts/quickstart.sh | sudo bash -s -- --uninstall
> ```
>
> It stops and disables `countroster.service`, deletes the unit, and removes
> `/opt/countroster/src` and `/opt/countroster/bin` (and the prefix itself if
> that leaves it empty). A checkout that was built in place is left alone. It
> **keeps the data**: `/var/lib/countroster` (database + backups) and the
> `countroster` user stay, and the last lines print
> `sudo rm -rf /var/lib/countroster && sudo userdel countroster` for when you
> really mean it. Node and Go are left installed; they're build-time tools
> that may predate CountRoster. Running it again, or on a machine without an
> install, does nothing and succeeds.
>
> Still **no auth** — keep it on a trusted network. For HTTPS + "Add to Home
> Screen", front it with Tailscale Serve or a reverse proxy (Caddy/nginx).
>
> ---
>
> ## Historical: the original native deployment plan (local-first)
>
> The remainder of this document predates the client-server pivot. It assumed the
> architecture from [`DESIGN.md`](./DESIGN.md) — local-first, no backend, SQLite
> on every device — and three store apps: **iOS** to the App Store, **Android** to
> the Play Store, and a static **web app**. None of it is the current path; keep
> it only as reference if native store distribution is ever revived.

## 1. What's actually being deployed

Because the app is local-first, the deployment story is unusually simple:

- **No server to host, no database to provision, no auth provider to wire up.**
- **No environment variables for production secrets** — there are no secrets.
- **No backwards-compatible API contracts to maintain** across app versions —
  the only on-the-wire format is the backup file, versioned by `schema_version`
  in `manifest.json` (see DESIGN §6.4, §8).

What does get deployed:

| Artifact            | Goes to                  | Cadence             |
|---------------------|--------------------------|---------------------|
| iOS `.ipa`          | App Store Connect → App Store | Per release |
| Android `.aab`      | Google Play Console → Play Store | Per release |
| Web static bundle   | Static host (Vercel / Cloudflare / etc.) | Per push to `main` |
| EAS Update payload  | Expo's CDN (optional)    | JS-only patches between native releases |

## 2. Costs at a glance

| Item                              | Cost (2026)                | Type             |
|-----------------------------------|----------------------------|------------------|
| Apple Developer Program           | $99/year                   | Recurring        |
| Google Play Console               | $25                        | One-time         |
| EAS Build Free tier               | $0 — 15 iOS + 15 Android builds/month | Free up to limit |
| EAS Build Starter (if needed)     | $19/month                  | Optional         |
| Web hosting (Vercel/Cloudflare/Netlify free tier) | $0     | Free for personal-scale traffic |
| Custom domain                     | ~$10-15/year               | Optional         |

For a one-developer personal project shipping at a normal cadence, total
recurring cost lands at about **$110/year** ($99 Apple + ~$15 domain). One-time
$25 to Google. Web hosting and EAS Build stay free.

> Verify current pricing at kickoff — the EAS tiers in particular shift
> frequently. Last checked May 2026: 15 iOS + 15 Android builds/month free,
> Starter at $19/mo unlocks priority queues and the 2-hour build timeout.

## 3. Prerequisites

### Accounts

- **Apple Developer account** (Organization or Individual). Individual is fine
  for a personal project. Pay $99/year. Sign up at developer.apple.com.
- **Google Play Console account.** $25 one-time. Sign up at play.google.com/console.
  Personal accounts are subject to the 12-tester closed-testing rule (see §5.4).
- **Expo account** for EAS Build / Submit / Update. Free.
- **Hosting account** for the web app (Vercel, Cloudflare, or whatever you pick).

### Toolchain

- Node 22+ (we already require this for `node:sqlite`).
- `eas-cli` installed globally: `npm install -g eas-cli`.
- A macOS machine is **not required** — EAS Build runs iOS builds remotely on
  Apple silicon machines. You will need a Mac for some niche workflows
  (running iOS Simulator locally, attaching Xcode for debugging native crashes,
  taking App Store screenshots through the Simulator). Most day-to-day work is
  Mac-free.
- A real iPhone and a real Android device for testing. The simulators help but
  some bugs only show up on hardware.

### Project identifiers — pick before you build anything

You will need these across all three platforms; pick once, never change:

- **Bundle ID / Application ID:** reverse-DNS style, e.g. `com.countroster.app`.
- **App name:** the user-visible name. This project ships as **CountRoster** —
  the original "Tally" iOS app is trademarked by Kodeon, Inc., and we picked
  a distinct name to avoid confusion. If you change this, do it before
  registering the Bundle ID with Apple or the Application ID with Google.
- **Display short name** (for the home screen).
- **Color scheme** for adaptive icons / splash.

## 4. iOS deployment

> **Want it on your iPhone without a paid account first?** The web shell can run
> on a device via a Capacitor WKWebView + Xcode free provisioning (free Apple ID,
> no Developer Program). That path — plus how app updates and a later free/paid
> Developer-account upgrade preserve your data — is documented in
> [apps/web/README.md](apps/web/README.md#run-on-an-iphone-via-xcode-no-apple-developer-account).
> The sections below cover the full native (Expo/EAS) App Store pipeline.

### 4.1 One-time setup

1. **Enroll in Apple Developer Program** (~24-48h for individual accounts to be
   approved; longer for organizations).

2. **Register your Bundle ID** in App Store Connect → Certificates, Identifiers
   & Profiles → Identifiers. Use the same Bundle ID you'll put in
   `apps/mobile/app.json`.

3. **Create the app record** in App Store Connect → My Apps → "+". Fill in name,
   primary language, Bundle ID, SKU. Save before continuing — you can't upload
   builds without an app record.

4. **Initialize EAS** in `apps/mobile`:

   ```bash
   cd apps/mobile
   eas login
   eas build:configure
   ```

   This writes `eas.json` with `development`, `preview`, and `production`
   build profiles.

5. **Let EAS manage your credentials** when prompted:

   ```bash
   eas credentials
   ```

   Choose "Generate new keychain entries" the first time. EAS will create and
   securely store your distribution certificate and provisioning profile. You
   never touch a `.p12` file by hand if you don't want to.

### 4.2 Production builds

```bash
eas build --platform ios --profile production
```

This kicks off a remote build on EAS's macOS infrastructure. Roughly 15-30
minutes; longer if the queue is busy on the free tier. Output: a signed `.ipa`
artifact downloadable from your EAS dashboard.

### 4.3 Submit to TestFlight (always do this first)

```bash
eas submit --platform ios --latest
```

`eas submit` uploads the `.ipa` to App Store Connect. After processing
(~10-30 min) the build appears in TestFlight. Add yourself as an internal tester
and install via the TestFlight app on your phone. Live with it for a few days
before promoting.

### 4.4 Promote to App Store

In App Store Connect:

1. Open the app record → "+ Version or Platform" → enter the version string
   (e.g. `0.1.0`).
2. Pick the TestFlight build you just uploaded.
3. Fill in metadata: screenshots (6.7" and 6.1" iPhone required), description,
   keywords, support URL, privacy URL, age rating.
4. **App Privacy section** — declare "Data Not Collected" since the app stores
   no data off-device. This is one of the rare apps where that answer is
   genuinely true and you should say so explicitly.
5. **Export Compliance** — when asked about encryption, the standard answer for
   a SQLite-only local app with HTTPS-only network use (the EAS Update channel)
   is that you qualify for the exemption.
6. Submit for review.

App Review for new apps typically takes 24-48 hours in 2026. First submissions
are scrutinized more closely; expect possible rejection for missing privacy
disclosures or screenshots that don't match what the reviewer sees. Iterate.

### 4.5 Ongoing releases

For each release:

```bash
eas build --platform ios --profile production --auto-submit
```

`--auto-submit` chains `build` and `submit`. Then in App Store Connect, attach
the new build to a new version record and submit for review.

JS-only patches (no native code change) can ship without a build:

```bash
eas update --branch production --message "Fix typo in settings screen"
```

The update reaches users the next time they open the app. Native code changes
require a fresh App Store submission.

## 5. Android deployment

### 5.1 One-time setup

1. **Sign up for Google Play Console**, pay $25.

2. **Identity verification.** Personal accounts now require verifying your real
   name and (in many regions) a government ID. This can take a few days.

3. **Initialize EAS** if you haven't already from §4.1.

4. **Generate the Android signing key** through EAS:

   ```bash
   eas credentials
   ```

   Pick Android → "Generate new keystore". EAS holds the keystore in their
   secure storage; download a local copy and back it up off-EAS too — losing
   this keystore means you can never publish updates to the same app and have
   to ship as a new app.

5. **Create the Play Console app record.** App name, default language,
   free/paid (Free), declarations.

6. **Set up the Service Account for `eas submit`** so EAS can push builds
   directly to the Play Console:
   - Play Console → Settings → API access → "Create new service account".
   - Follow the prompts to create a Google Cloud service account.
   - Download the JSON key. Save as `apps/mobile/play-service-account.json`.
   - Add to `eas.json` under the Android submit config.
   - **Do not commit this JSON.** Add it to `.gitignore`.

### 5.2 Production builds

```bash
eas build --platform android --profile production
```

Output: a signed `.aab` (Android App Bundle, Google's required format since
August 2021).

### 5.3 The 12-tester closed-test gate (personal accounts)

**Important:** if you opened your Play Console as a personal account on or after
November 13, 2023, you must run a Closed Test with **12 testers opted in for
14 consecutive days** before Google will unlock production access. Organization
accounts are exempt; older personal accounts are grandfathered.

The path is:

1. **Internal Testing** — up to 100 testers, builds available in seconds. Use
   this for yourself and friends.
2. **Closed Testing** — invite at least 12 people (real Android devices, not
   emulators) via a tester list or email. They must opt in and the app must
   remain installed for 14 continuous days.
3. After 14 days, Play Console unlocks "Apply for production access". Submit
   the application with the questionnaire about your app and testing process.
4. Once approved → **Production** track.

If you don't have 12 willing friends with Android phones, this gate can be
genuinely painful. Options:

- Recruit through r/AndroidAppTesting or similar communities (free, slow).
- Use a tester-matching service (~$15-30, fast but quality varies).
- Open a Google Play **Organization** account instead, which skips the
  requirement. Costs the same $25.

### 5.4 Submitting and releasing

For Internal/Closed/Open/Production tracks:

```bash
eas submit --platform android --latest --track internal
eas submit --platform android --latest --track production
```

In the Play Console, attach the uploaded build to a release on the target
track, write release notes, and roll out. Production rollouts can be
percentage-staged (start at 5%, watch crash rates, ramp up).

Review on Android is typically faster than iOS (hours, not days) once your
account has produced a production release.

### 5.5 Ongoing releases

```bash
eas build --platform android --profile production --auto-submit
```

JS-only patches via `eas update` work identically to iOS.

## 6. Web app deployment

### 6.1 Why this is the easy one

The web app is a fully static bundle: HTML + JS + CSS + the `sqlite-wasm`
binary. No server-side rendering with database calls, no API routes, no
runtime secrets. Build once, upload to any static host, done.

### 6.2 HTTPS is non-negotiable

The web app uses two browser APIs that require a secure context:

- **OPFS (Origin Private File System)** — for persisting the SQLite database
  across page loads.
- **File System Access API** — for letting users pick where backups land.

Both require HTTPS. `http://localhost` works for development; nothing else
does. Every hosting option below provides automatic HTTPS by default.

### 6.3 Build

> **As-built note.** The web shell is **Vite + React** (not Next.js as this doc
> originally sketched). The deployable static bundle is `apps/web/dist/`, and the
> storage adapter uses sqlite-wasm's **OPFS SAHPool VFS**, which does **not**
> require cross-origin isolation. So the `Cross-Origin-Embedder-Policy` /
> `Cross-Origin-Opener-Policy` headers and the `_headers` / `vercel.json` snippets
> below are **no longer required** — keep them only as optional hardening. Output
> directory is `dist/`, not `out/`.
>
> To run the same bundle on an iPhone via Xcode (Capacitor WKWebView, free
> provisioning), see [`apps/web/README.md`](apps/web/README.md).

```bash
npm install
npm run build --workspace @countroster/core   # core dist/ (the web app imports it)
npm run build --workspace @countroster/web
# → produces apps/web/dist/  (the deployable static bundle)
```

Historically these headers were needed for the older OPFS VFS that relied on
`SharedArrayBuffer`; with the SAHPool VFS they are optional:

```
Cross-Origin-Embedder-Policy: require-corp
Cross-Origin-Opener-Policy:   same-origin
```

### 6.4 Hosting options

| Host                | Free tier good for personal use? | HTTPS auto | Custom headers | One-command deploy |
|---------------------|----------------------------------|------------|----------------|--------------------|
| **Vercel**          | Yes                              | Yes        | `vercel.json`  | `vercel deploy --prod` |
| **Cloudflare Pages**| Yes (very generous)              | Yes        | `_headers` file | `wrangler pages deploy` |
| **Netlify**         | Yes                              | Yes        | `_headers` file | `netlify deploy --prod` |
| **GitHub Pages**    | Yes                              | Yes        | Limited        | git push + Action      |
| **Self-host (Caddy)** | Free if you have a VPS         | Yes (Let's Encrypt) | Yes | scp + reload  |

For a local-first app, **Cloudflare Pages is hard to beat** — generous free
limits, fast global CDN, easy custom-header configuration, and your data never
leaves the user's device anyway, so the host's policies barely matter.

### 6.5 Deploying to Cloudflare Pages

1. Push the repo to GitHub.
2. In the Cloudflare dashboard: Pages → Create a project → Connect to Git.
3. Pick the repo. Build settings:
   - Build command: `npm install && npm run build --workspace @countroster/core && npm run build --workspace @countroster/web`
   - Build output directory: `apps/web/dist`
   - Node version: `22`
4. *(Optional hardening)* Add a `_headers` file in `apps/web/public/`. Not
   required for persistence (the SAHPool VFS needs no cross-origin isolation),
   but harmless:

   ```
   /*
     X-Frame-Options: DENY
     X-Content-Type-Options: nosniff
     Referrer-Policy: strict-origin-when-cross-origin
   ```

5. First deploy runs automatically. Subsequent pushes to `main` redeploy.

### 6.6 Deploying to Vercel

```bash
cd apps/web
npm install -g vercel
vercel deploy --prod
```

Add a `vercel.json` next to `apps/web/package.json`:

```json
{
  "headers": [
    {
      "source": "/(.*)",
      "headers": [
        { "key": "Cross-Origin-Embedder-Policy", "value": "require-corp" },
        { "key": "Cross-Origin-Opener-Policy", "value": "same-origin" }
      ]
    }
  ]
}
```

### 6.7 Custom domain

Whichever host you pick, point your domain at it via DNS (usually a CNAME).
Cloudflare and Vercel both provision the TLS cert automatically. Propagation
takes a few minutes.

### 6.8 Making it installable (PWA)

The web app is also a perfect PWA candidate. Add `apps/web/public/manifest.json`:

```json
{
  "name": "CountRoster",
  "short_name": "CountRoster",
  "start_url": "/",
  "display": "standalone",
  "background_color": "#ffffff",
  "theme_color": "#888888",
  "icons": [
    { "src": "/icon-192.png", "sizes": "192x192", "type": "image/png" },
    { "src": "/icon-512.png", "sizes": "512x512", "type": "image/png" }
  ]
}
```

And a minimal service worker (mainly so the browser exposes the "Install"
affordance). Once installed via the browser's "Install app" prompt, the web app
runs in its own window with no browser chrome — close enough to a native
desktop app for most uses.

## 7. CI/CD

A reasonable GitHub Actions setup:

- **On every PR:** `npm test`, `npm run typecheck`, `npm run build` across the
  monorepo.
- **On push to `main`:** auto-deploy `apps/web` (Cloudflare Pages and Vercel do
  this themselves through their Git integration — no Action needed).
- **On a git tag matching `v*`:** trigger EAS Build for both platforms.

Sketch of the tag workflow (`.github/workflows/release.yml`):

```yaml
name: release
on:
  push:
    tags: ['v*']
jobs:
  mobile:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-node@v4
        with: { node-version: '22' }
      - run: npm ci
      - uses: expo/expo-github-action@v8
        with:
          eas-version: latest
          token: ${{ secrets.EXPO_TOKEN }}
      - run: cd apps/mobile && eas build --non-interactive --platform all --profile production --auto-submit
```

`EXPO_TOKEN` is a personal access token from your Expo account, stored as a
GitHub repo secret.

## 8. Updates strategy

You have three update paths, in increasing order of friction:

1. **EAS Update (JS-only patches).** Ship a fix in minutes. No store review.
   Cannot change native code, native dependencies, or app permissions. Use for
   typo fixes, UI tweaks, bug fixes in pure TS.

2. **App Store / Play Store release** for anything touching native code or
   dependencies, new permissions, or schema migrations that change the SQLite
   file format. Build → upload → review → release. iOS: 24-48h review; Android:
   hours.

3. **Web deploy.** Push to `main`, host redeploys in a few minutes, users get
   the update on their next page load.

When a release crosses all three, ship the web app first (lowest risk, easiest
rollback), then push the mobile build to TestFlight / Internal Testing, then
promote once you've lived with it for a day or two.

### Schema migrations across versions

Because every platform runs the same `@countroster/core` migration runner against its
local SQLite, the rules are:

- A user who skips one or more versions still ends up on the right schema —
  migrations are applied in order on first run of the new build.
- A backup taken on an older app version restores fine onto a newer app —
  migrations run on the imported DB before it's adopted (see DESIGN §8.3).
- A backup taken on a newer app version onto an older app is **refused** with a
  clear error. This is by design — the older app doesn't know how to read the
  newer schema.

Keep migrations strictly additive (`CREATE TABLE`, `ADD COLUMN`) until you've
shipped enough versions to be confident. Destructive migrations (`DROP COLUMN`,
type changes) are fine eventually but the floor for safe reasoning is "older
apps can still read newer data, possibly losing the new columns" — which only
holds if you don't reuse column names.

## 9. Open decisions before first ship

Things to settle before you spend money on developer accounts and produce art:

| Decision               | Why it matters                                       |
|------------------------|------------------------------------------------------|
| Bundle ID / App ID     | Cannot change after first store submission. Current placeholder: `com.countroster.app`. |
| Icon + splash assets   | Required for both stores; sized variants needed.     |
| Privacy policy URL     | Mandatory for both stores even if you collect nothing. |
| Support URL            | Mandatory for both stores. A GitHub Issues link works. |
| Apple Developer entity | Individual vs Organization affects branding and the App Store seller name. |
| Google Play entity     | Personal account triggers the 12-tester gate; Organization does not. |
| Pricing / free / IAP   | Drives store metadata and entitlements.              |

Privacy policy and support URL can be lightweight: a simple page on the same
domain as the web app. The privacy policy can honestly say "this app stores no
data on our servers; all data is stored on your device. Backup files are
written only to locations you choose."

## 10. Things I'm explicitly not covering here

- **In-app purchases / subscriptions.** Not in scope per DESIGN §2 (non-goals).
- **Crash reporting** beyond Expo's built-in. Adding Sentry is easy when needed.
- **Analytics.** None — also a DESIGN non-goal.
- **Watch app, widgets.** Not in scope (your call).
- **Enterprise / MDM distribution.** Out of scope for a personal app.
- **Alternative app stores** (F-Droid, AltStore, EU sideloading). Worth a look
  later if Play / App Store policies become a problem; not needed for v1.
