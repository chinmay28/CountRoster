# CountRoster on Android — user guide

Install `countroster-android.apk` from the latest release
(`https://github.com/chinmay28/countroster/releases/latest/download/countroster-android.apk`).

## The first screen

The first time it opens, CountRoster asks where your trackers are:

- **Connect to a server** — you run a CountRoster server (a Raspberry Pi, a
  desktop, a VPS). Pick `https` or `http`, type its address —
  `192.168.1.20` (port 8787 is assumed for a bare http address),
  `pi.local:8787`, or `counts.example.com` — and Continue. The phone shows
  the server's own web app, sharing one dataset with every other device that
  uses it.
- **Run on this phone** — CountRoster runs natively on the phone, offline.
  Trackers, entries, notes, groups and stats live in the app's private
  storage.

The choice is remembered; later launches go straight to it.

## Switching between them

Switching is one tap, and it never moves or deletes anything — each side
keeps its own data:

- **On this phone**: tap the green **● On this phone** badge in the header
  (or the ⋮ menu) and choose **Use a server · *your server***.
- **On a server**: tap **Use on this phone** in the bar above the page, which
  also always names the server you're on.
- **From the home screen**: long-press the CountRoster icon for **Switch to
  the server** / **Switch to this phone**.

If you haven't given a server address yet, *Use a server* asks for one first;
Back takes you to the phone app as you left it.

## Moving data between the phone and a server

Both sides read and write the same backup: a `.countroster.zip` bundle.

- Phone → server: on the phone, **Data → Download bundle**; on the server,
  **Data → Restore**.
- Server → phone: on the server, **Data → Download bundle**; on the phone,
  **Data → Choose a bundle… → Import bundle** (tick *Overwrite existing data*
  if the phone already has trackers).

The bundle carries everything — trackers (derived, hidden, snapshot), custom
fields and their answers, entries, notes and their edit history, groups —
and a checksum, so a damaged file is refused rather than half-restored.

## What the phone app does

The same screens as the web app: **Home** (each tracker's total for its reset
window, grouped, with a one-tap **+** to log a value, a time and a note),
a **tracker page** (the headline and this week / month / year / all-time,
target progress and streak, what a derived tracker is made of, breakdowns by
each custom field, logging with field answers, entries for this window — step
back a day/week/month at a time — or by period or all, and notes with their
full edit history), the **tracker form** (kinds, units and a second unit to
read them in, targets, reset windows or snapshot, when days/weeks/months/years
begin, derived trackers and their sources, custom fields), **Quick log** (a
big button or a keypad, with undo; *Add to home screen* on a tracker pins it),
**Groups**, and **Data** (export, restore, archived trackers, about). Hidden
trackers unlock the same way as on the web: tap the CountRoster name as many
times as this year's digits add up to.

### Not in the phone app yet

These work when connected to a server: importing card transactions
(Spending), automatic cloud backup to Dropbox / Google Drive, trend charts
(the *By period* table has the same numbers), logging several entries at
once, rearranging a tracker page's sections, and downloading the raw SQLite
file.

## Upgrading from the earlier app

Earlier versions ran a copy of the server inside the app, with *Sync* under
Data. On the first launch after upgrading, the first screen is preselected to
match what you used: *Run on this phone* if your data was on the phone,
*Connect to a server* (address filled in) if you had sync on. If the phone
still holds the earlier app's data, the phone app's **Data** page offers once
to **bring it over**; the old copy is kept either way. To be safe before
upgrading, export a bundle from the old app (**Data → Download bundle**).
