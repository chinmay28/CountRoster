# @countroster/web

The CountRoster web client — a mobile-friendly, installable **PWA** that talks to
the [`@countroster/server`](../server) backend over a REST API. All data lives on
the server, so every device that points at the same server sees the same data.

- **Vite + React**, browser (history) routing. The server serves `index.html` for
  any non-API route (SPA fallback), so deep links and refreshes work.
- **API client** (`src/api/client.ts`): `createApiClient()` returns an object whose
  `trackers / entries / notes / groups / stats` services mirror the
  interfaces in `@countroster/core` — each method is a `fetch` against `/api`. The
  React pages call `core.trackers.list()` etc. and don't know they're hitting HTTP.
- **PWA** via [`vite-plugin-pwa`](https://vite-pwa-org.netlify.app): web app
  manifest + service worker for installability and an app-like standalone window.
  The service worker precaches the app shell but **never** caches `/api` — data is
  always live.
- **Charts** via [Observable Plot](https://observablehq.com/plot/): a `PlotFigure`
  wrapper renders Plot specs into React, sized to its container (ResizeObserver) so
  charts fit a phone. Plot is **code-split** — it loads only when you open a tracker
  detail, keeping the home screen's first paint light.
- **No local database.** The old sqlite-wasm/OPFS adapter is gone; the only state
  here is UI state.
- **Cloud backup settings** (`src/api/cloud.ts`, `src/components/CloudBackupSettings.tsx`):
  the Settings page can connect a Dropbox / Google Drive account, browse it for a
  destination folder, and set a backup frequency. These endpoints sit *outside*
  `createApiClient` on purpose — `ApiCore` mirrors the domain service interfaces
  so an in-memory core can stand in during component tests, and cloud backup has
  no domain half. On a server built without cloud support the routes 404 and the
  section renders nothing.

## Commands

```bash
npm run dev        --workspace @countroster/web   # vite dev server, proxies /api → http://localhost:8787
npm run build      --workspace @countroster/web   # tsc --noEmit && vite build → dist/ (app shell + SW + manifest)
npm run preview    --workspace @countroster/web   # serve the production build (also proxies /api)
npm run test       --workspace @countroster/web   # vitest (jsdom)
npm run typecheck  --workspace @countroster/web
```

> `@countroster/core` must be built first (`npm run build --workspace @countroster/core`)
> so its `dist/` exists — the client imports the package's (type-only) compiled output.
>
> The dev server proxies `/api` to `http://localhost:8787` by default; override with
> `VITE_API_TARGET`. Start the backend (`npm run dev --workspace @countroster/server`)
> alongside it.

## Using it on a phone

Point your phone at the running web app (the dev server over your LAN/Tailscale, or
a deployed instance — see [DEPLOYMENT.md](../../DEPLOYMENT.md)) and use the browser's
**Add to Home Screen** / **Install** affordance. It launches in a standalone window
with no browser chrome, respects notch safe-areas, and behaves like a native app.
Because the data is on the server, there's nothing to migrate when you reinstall —
just open it again.

## Layout

```
src/
  main.tsx            # entry + browser router
  api/
    client.ts         # ApiCore HTTP client mirroring the core service interfaces + backup helpers
  app/
    CoreContext.tsx   # provides the API client; runs a /api/health check for the offline banner
    AppLayout.tsx     # chrome + connectivity banner
    useAsync.ts       # small async-loader hook (reload() after mutations)
  pages/              # Home, TrackerDetail, TrackerForm, QuickLog, Data (backup/restore), NotFound
  components/         # TrackerCard, EntryList, NotesSection, Quick*Panel
  lib/                # value/date formatting, today-range helpers
  test/               # MemoryAdapter-backed test core (interchangeable with the API client) + setup
```

## What's implemented

Tracker list / create / edit / archive, tap-to-log and custom/backdated logging,
entry edit & delete (paginated, searchable by an entry's note), and editable
journal notes with per-note edit history. A tracker's "Reset every" can also be
"Not applicable — snapshot stat" for point-in-time levels like net worth: the
latest reading is the headline, stats show the all-time high/low, and trends
draw a zoomable level line through the raw readings instead of period buckets.
A *derived* tracker can be a snapshot stat too — it combines its sources'
levels best-effort (a source that skipped a period carries its last reading
forward), and its composition donut can step back through past months to show
how the split looked then.

The form's **Also show as** menu adds a display-only second unit: a weight
kept in grams reads "7 lb 6.17 oz" in small text under the headline number, on
the home card, the detail page and the quick-log screen. Nothing about what
gets stored changes, so it's safe to add to a tracker with years of entries.
The menu suggests conversions for the unit already typed (grams → pounds +
ounces, km → miles, ml → fluid ounces, …); "Something else…" takes any unit
and the multiplier into it. Joining a unit with its subdivision — `lb+16oz`,
`ft+12in` — reads both at once.

The form's **Period windows** section says where a tracker's periods begin,
for trackers whose life doesn't follow the calendar: a day can run 7:00 AM →
6:59 AM (so a 3 AM log still counts for "yesterday"), a week from Sunday, a
month the 8th → the 7th, a year from April. Every total, chart bucket, target
window and streak the tracker reports uses those boundaries; the defaults are
plain calendar periods.

Visualizations & organization:

- **Trends** — per tracker: a bucketed bar chart (day/week/month/year) with a
  day-streak card and a target-progress bar — or, for snapshot stats, a
  time-axis line of readings with zoom in/out and an all-time high/low card.
- **Transactions** (`/transactions`) — a credit-card import inbox: upload a
  transactions CSV (Empower Personal Dashboard's export, Chase's or US Bank's
  credit-card export, or any CSV with Date, Description and Amount columns), and the server
  deduplicates rows, cleans up merchant names, and suggests a tracker per
  transaction (learned from your past confirmations, falling back to the CSV's
  category — for US Bank, derived from each row's Merchant Category Code).
  Review, rename or dismiss rows, then file them: each confirmed transaction
  becomes an entry in its tracker with a note carrying the transaction name.
  **Import from Cashbacks** pulls the same rows from a
  [Cashbacks](https://github.com/chinmay28/cashbacks) server instead of a
  file. Its address and API token are saved once under **Settings →
  Cashbacks** (`/api/cashbacks`); the page then asks only for a range of days
  (`POST /api/transactions/import/cashbacks`, which fetches Cashbacks'
  `GET /api/v1/transactions/export` for those days). Nothing is pulled until
  you press the button, and days already imported are skipped. The token is
  kept on the server (`cashbacks_settings`), is never returned by the API and
  is left out of backups. Needs Cashbacks v2027.1.36 or later. With the
  Android app running on the phone itself, give the address as an IP: the
  engine resolves no names here.
- **Quick log** (`/trackers/:id/quick`) — a dedicated full-screen logging page for
  one tracker, reached from the "Quick log" button on its detail page. It renders
  outside the app chrome (no header, tab bar or footer) so it can be bookmarked
  or added to the Home Screen as a one-tap entry button for that tracker. The
  server serves this URL a shell carrying the tracker's identity, so the icon is
  named and tinted for it: on iOS with no manifest link at all (Safari then
  installs the page being viewed, its behavior since long before manifests), and
  elsewhere pointing at `GET /trackers/:id/app.webmanifest`, whose `start_url` is
  the quick screen. The
  control follows the tracker's kind: counts and yes/no habits get a single big
  tap target that logs the default value, while everything typed — amounts that
  vary (money, durations) and snapshot readings alike — gets the on-screen
  keypad. A snapshot starts blank like any other value (a reading is measured,
  not nudged off the last one) with the readings before it listed underneath,
  and once a number is typed the keypad names the move away from the last one
  ("last 179.2 lb · −2.8").
  Nothing asks for confirmation — a five-second undo bar takes the entry (and any
  note logged with it) back. A "Now" chip *becomes* a picker for backdating the
  feed you're logging an hour late — in place, since a row opening above the
  keypad would push the log button out from under the thumb reaching for it; a
  chosen time sticks until ✕ hands the field back to now, and the
  undo bar names it so a backdate can't apply silently to the next entry.
  Under the progress bar sits what the previous period had reached by this same
  hour ("180 ml by now yesterday"), because a part-finished day is only high or
  low against the one before it. Adding one to the Home Screen gives an icon named
  after the tracker that launches straight onto its log button: the page swaps in
  a per-tracker web app manifest (`GET /trackers/:id/app.webmanifest`, generated
  by the server from the tracker's name and color) whose `start_url` is the quick
  screen — the app's own manifest says `start_url: "/"`, and browsers install what
  the manifest declares rather than the page you added.
- **Groups** (`/groups`) — organize trackers into groups; the home screen renders
  them under group headings.
- **Data** (`/data`) — backup export (bundle / raw SQLite) and restore.

## License

`AGPL-3.0-only`, like the rest of CountRoster — see [`LICENSE`](../../LICENSE).
Contributions are taken under the [CLA](../../CLA.md); see
[`CONTRIBUTING.md`](../../CONTRIBUTING.md).
