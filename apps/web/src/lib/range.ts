import {
  toLocalISO,
  bucketStart,
  bucketEnd,
  type TimeRange,
  type BucketPeriod,
  type PeriodWindow,
  type ResetPeriod,
} from '@countroster/core';

/**
 * The [start, end) ISO range covering the day that contains `now` — the
 * tracker's own day, so a `window` with `day_start_minute: 420` runs 7:00 AM
 * to 6:59 AM. Used for "today's total" on the home screen.
 *
 * Boundaries come from core's bucketing rather than being recomputed here, and
 * are formatted with `toLocalISO` (local offset, never UTC "Z"). The core
 * compares them against stored `occurred_at` by absolute instant (via SQLite
 * `julianday`, which parses the offset), so a range expressed in this device's
 * timezone is correct even when the server logged entries in a different one —
 * see `EntryService.forTracker`.
 */
export function todayRange(
  now: Date = new Date(),
  window: PeriodWindow = {},
): Required<TimeRange> {
  return currentPeriodRange('day', window, now);
}

/** Sum the `value` field across rows. */
export function sumValues(rows: readonly { value: number }[]): number {
  return rows.reduce((acc, r) => acc + r.value, 0);
}

/** A row that carries a value and the instant it occurred. */
type ValuedEntry = { value: number; occurred_at: string };

/**
 * The entries whose `occurred_at` falls in `[start, end)`, compared as
 * absolute instants so an entry logged in another offset still lands in the
 * right window (see `todayRange`).
 */
export function filterInRange<T extends ValuedEntry>(
  entries: readonly T[],
  range: { start: string; end: string },
): T[] {
  const start = new Date(range.start).getTime();
  const end = new Date(range.end).getTime();
  return entries.filter((e) => {
    const t = new Date(e.occurred_at).getTime();
    return t >= start && t < end;
  });
}

/** Sum the values of entries whose `occurred_at` falls in `[start, end)`. */
export function sumInRange(
  entries: readonly ValuedEntry[],
  range: { start: string; end: string },
): number {
  return sumValues(filterInRange(entries, range));
}

/** Map a tracker's `reset_period` to the bucketing period it corresponds to. */
const RESET_TO_BUCKET: Record<Exclude<ResetPeriod, 'never'>, BucketPeriod> = {
  daily: 'day',
  weekly: 'week',
  monthly: 'month',
  yearly: 'year',
};

/**
 * The bucket period a tracker's reset window corresponds to — the breakdown
 * the tracker is really about. A tracker that never resets has no window of
 * its own; months are the readable default for both the per-period table and
 * the current-period view.
 */
export function periodForReset(resetPeriod: ResetPeriod): BucketPeriod {
  return resetPeriod === 'never' ? 'month' : RESET_TO_BUCKET[resetPeriod];
}

/** Short label for the window a tracker's total covers, e.g. "this week". */
export const RESET_PERIOD_LABEL: Record<ResetPeriod, string> = {
  never: 'all time',
  daily: 'today',
  weekly: 'this week',
  monthly: 'this month',
  yearly: 'this year',
};

/**
 * The [start, end) range covering the *current* reset period for a tracker —
 * the window whose total the home card should show (à la Tally's "resets
 * every…"). Returns `null` for `'never'`, meaning "no window: all-time total".
 *
 * Boundaries are aligned with core's bucketing (honoring the tracker's period
 * `window`) and formatted with the local offset; the core compares them by
 * instant. A `Tracker` can be passed as the window — the field names match.
 */
export function resetPeriodRange(
  resetPeriod: ResetPeriod,
  window: PeriodWindow = {},
  now: Date = new Date(),
): Required<TimeRange> | null {
  if (resetPeriod === 'never') return null;
  return currentPeriodRange(RESET_TO_BUCKET[resetPeriod], window, now);
}

/**
 * The [start, end) range covering the *current* bucket of the given period
 * (this week / month / year …), aligned to the same period `window` the core
 * uses and formatted with the local offset.
 */
export function currentPeriodRange(
  period: BucketPeriod,
  window: PeriodWindow = {},
  now: Date = new Date(),
): Required<TimeRange> {
  return offsetPeriodRange(period, window, 0, now);
}

/**
 * The [start, end) range covering a bucket `offset` steps *before* the current
 * one — `0` is the window in progress, `1` the one before it, and so on. Used
 * by the current-window entry table to step back a day / week / month / year
 * at a time without leaving the tab.
 *
 * Each step lands one millisecond before the bucket it is leaving and then
 * re-normalizes, so windows of uneven length (months, years, a day whose
 * `day_start_minute` shifts across a DST change) stay aligned with the same
 * boundaries the core buckets on.
 */
export function offsetPeriodRange(
  period: BucketPeriod,
  window: PeriodWindow = {},
  offset = 0,
  now: Date = new Date(),
): Required<TimeRange> {
  let start = bucketStart(now, period, window);
  for (let i = 0; i < offset; i++) {
    start = bucketStart(new Date(start.getTime() - 1), period, window);
  }
  return {
    start: toLocalISO(start),
    end: toLocalISO(bucketEnd(start, period, window)),
  };
}

/** The noun for one bucket of a period — "day", "week"… — for button labels. */
export const PERIOD_NOUN: Record<BucketPeriod, string> = {
  day: 'day',
  week: 'week',
  month: 'month',
  year: 'year',
};

/**
 * How a window reads inside a sentence: "today", "yesterday", "on May 18",
 * "this month", "in Apr 2026". The two most recent buckets keep their relative
 * names (that's how anyone would say them); older ones get a preposition, so
 * "205 ml of the 434 ml target" can be followed by either kind.
 */
export function windowProseLabel(
  start: string,
  period: BucketPeriod,
  window: PeriodWindow = {},
  now: Date = new Date(),
): string {
  const label = periodRowLabel(start, period, window, now);
  const [current, previous] = RELATIVE_LABELS[period];
  if (label === current || label === previous) return label.toLowerCase();
  if (label === '') return '';
  if (period === 'day') return `on ${label}`;
  // "Week of May 11" → "in the week of May 11": only the leading word is a
  // common noun, so lowercasing the whole label would eat the month's capital.
  if (period === 'week') return `in the ${label[0]!.toLowerCase()}${label.slice(1)}`;
  return `in ${label}`;
}

/** One windowed total in the summary breakdown. */
export interface WindowStat {
  /** Stable key: a `BucketPeriod`, `'all-time'`, or a snapshot extremum. */
  key: BucketPeriod | 'all-time' | 'all-time-high' | 'all-time-low';
  /** Human label, e.g. "this week". */
  label: string;
  value: number;
}

/** The standard windows, narrowest → broadest, that precede all-time. */
const STAT_WINDOWS: { key: BucketPeriod; label: string }[] = [
  { key: 'week', label: 'this week' },
  { key: 'month', label: 'this month' },
  { key: 'year', label: 'this year' },
];

/**
 * Break a tracker's total down across the standard windows — this week, this
 * month, this year, all-time — independent of its reset period.
 *
 * Adjacent windows holding the same total are collapsed: a narrower window is
 * dropped when it equals the next broader one, since it adds no information
 * (e.g. zero this month implies zero this week). All-time is always kept, so
 * at minimum a single all-time figure is returned.
 */
export function windowStats(
  entries: readonly ValuedEntry[],
  window: PeriodWindow = {},
  now: Date = new Date(),
): WindowStat[] {
  const ordered: WindowStat[] = [
    ...STAT_WINDOWS.map(({ key, label }) => ({
      key,
      label,
      value: sumInRange(entries, currentPeriodRange(key, window, now)),
    })),
    { key: 'all-time' as const, label: 'all-time', value: sumValues(entries) },
  ];
  return ordered.filter((stat, i) => {
    const broader = ordered[i + 1];
    return broader === undefined || stat.value !== broader.value;
  });
}

/** What the same stretch of the previous reset period had added up to. */
export interface PriorPeriodStat {
  /** How the previous period reads relative to now, e.g. "yesterday". */
  label: string;
  /** The total logged in it up to the same point it is now. */
  value: number;
}

/** The name the previous bucket of a period goes by, relative to the current. */
const PRIOR_PERIOD_LABEL: Record<BucketPeriod, string> = {
  day: 'yesterday',
  week: 'last week',
  month: 'last month',
  year: 'last year',
};

/**
 * The pace comparison for a tracker's running total: what the *previous* reset
 * period had accumulated by the same point that `now` sits at in the current
 * one. A day-resetting tracker at 5 PM answers "how much by 5 PM yesterday",
 * a weekly one "by this hour of last week", and so on.
 *
 * It's the number that makes a partial period mean something: 205 ml at
 * lunchtime is only high or low against where the same clock stood yesterday.
 *
 * Returns `null` when there is nothing to compare — a tracker that never
 * resets has no previous period, and one whose first entry landed inside the
 * current period would only ever compare against a zero it has never left.
 * Elapsed distance is measured in real time and clamped to the previous
 * period's own end, since months and years differ in length.
 */
export function priorPeriodToDate(
  entries: readonly ValuedEntry[],
  resetPeriod: ResetPeriod,
  window: PeriodWindow = {},
  now: Date = new Date(),
): PriorPeriodStat | null {
  if (resetPeriod === 'never') return null;
  const period = RESET_TO_BUCKET[resetPeriod];
  const start = bucketStart(now, period, window);
  if (!entries.some((e) => new Date(e.occurred_at).getTime() < start.getTime())) {
    return null;
  }
  // Step into the previous bucket, then normalize to its start.
  const priorStart = bucketStart(new Date(start.getTime() - 1), period, window);
  const priorEnd = bucketEnd(priorStart, period, window);
  const cutoff = Math.min(
    priorStart.getTime() + (now.getTime() - start.getTime()),
    priorEnd.getTime(),
  );
  return {
    label: PRIOR_PERIOD_LABEL[period],
    value: sumInRange(entries, {
      start: toLocalISO(priorStart),
      end: toLocalISO(new Date(cutoff)),
    }),
  };
}

/**
 * The current value of a snapshot tracker: its most recent reading. Entries
 * arrive from the core ordered by occurred_at ascending, so that's the last
 * one. Returns 0 when nothing has been logged yet.
 */
export function latestValue(entries: readonly ValuedEntry[]): number {
  return entries.length > 0 ? entries[entries.length - 1]!.value : 0;
}

/**
 * The summary breakdown for a snapshot tracker: instead of windowed totals
 * (which don't apply to point-in-time levels), report the all-time high and
 * all-time low readings. Empty when nothing has been logged.
 */
export function snapshotStats(entries: readonly ValuedEntry[]): WindowStat[] {
  if (entries.length === 0) return [];
  let min = entries[0]!.value;
  let max = entries[0]!.value;
  for (const e of entries) {
    if (e.value < min) min = e.value;
    if (e.value > max) max = e.value;
  }
  return [
    { key: 'all-time-high', label: 'all-time high', value: max },
    { key: 'all-time-low', label: 'all-time low', value: min },
  ];
}

/** One pickable window in the composition period dropdown. */
export interface PeriodOption {
  /** Bucket start in local-offset ISO — doubles as the `<option>` value. */
  value: string;
  /** Human label: "This year", "Last month", "Apr 2026", "Week of May 11"… */
  label: string;
  range: Required<TimeRange>;
}

/** Relative names for the two most recent buckets of each period. */
const RELATIVE_LABELS: Record<BucketPeriod, readonly [string, string]> = {
  day: ['Today', 'Yesterday'],
  week: ['This week', 'Last week'],
  month: ['This month', 'Last month'],
  year: ['This year', 'Last year'],
};

/**
 * The pickable reset windows for a tracker's composition breakdown: the
 * current bucket of its reset period, the previous one, and every earlier
 * bucket back to the one containing `earliest` (its first entry) — newest
 * first, capped at `max` so a years-old daily tracker can't flood the menu.
 * Empty for `'never'` (no reset window) or when nothing has been logged.
 */
export function resetPeriodOptions(
  resetPeriod: ResetPeriod,
  window: PeriodWindow = {},
  earliest?: string,
  now: Date = new Date(),
  max = 120,
): PeriodOption[] {
  if (resetPeriod === 'never' || !earliest) return [];
  const earliestMs = new Date(earliest).getTime();
  if (Number.isNaN(earliestMs)) return [];

  const period = RESET_TO_BUCKET[resetPeriod];
  const [current, previous] = RELATIVE_LABELS[period];
  const options: PeriodOption[] = [];
  let start = bucketStart(now, period, window);
  while (options.length < max) {
    const end = bucketEnd(start, period, window);
    options.push({
      value: toLocalISO(start),
      label:
        options.length === 0
          ? current
          : options.length === 1
            ? previous
            : bucketDateLabel(start, period, now),
      range: { start: toLocalISO(start), end: toLocalISO(end) },
    });
    if (start.getTime() <= earliestMs) break;
    // Step into the previous bucket, then normalize to its start.
    start = bucketStart(new Date(start.getTime() - 1), period, window);
  }
  return options;
}

/**
 * The name of the *in-progress* bucket of a period — "Today", "This week",
 * "This month", "This year". Used for the tab that scopes the entry list to
 * the tracker's current reset window.
 */
export function currentPeriodLabel(period: BucketPeriod): string {
  return RELATIVE_LABELS[period][0];
}

/**
 * Human label for one row of the per-period table: "Today" / "Yesterday" /
 * "This week" for the two most recent buckets, a date otherwise ("Apr 2026",
 * "Week of May 11"). `start` is a bucket's start instant as the stats service
 * reports it (UTC ISO); it's matched against the local bucket boundaries the
 * same period `window` produces, so the two agree on where a period begins.
 */
export function periodRowLabel(
  start: string,
  period: BucketPeriod,
  window: PeriodWindow = {},
  now: Date = new Date(),
): string {
  const startDate = new Date(start);
  if (Number.isNaN(startDate.getTime())) return '';
  const [current, previous] = RELATIVE_LABELS[period];
  const currentStart = bucketStart(now, period, window);
  if (startDate.getTime() === currentStart.getTime()) return current;
  const previousStart = bucketStart(
    new Date(currentStart.getTime() - 1),
    period,
    window,
  );
  if (startDate.getTime() === previousStart.getTime()) return previous;
  return bucketDateLabel(startDate, period, now);
}

/** Date-based label for a bucket beyond "this"/"last", e.g. "Apr 2026". */
function bucketDateLabel(start: Date, period: BucketPeriod, now: Date): string {
  const yearOpt =
    start.getFullYear() === now.getFullYear() ? {} : { year: 'numeric' as const };
  switch (period) {
    case 'year':
      return String(start.getFullYear());
    case 'month':
      return start.toLocaleDateString(undefined, { month: 'short', year: 'numeric' });
    case 'week':
      return `Week of ${start.toLocaleDateString(undefined, {
        month: 'short',
        day: 'numeric',
        ...yearOpt,
      })}`;
    case 'day':
      return start.toLocaleDateString(undefined, {
        month: 'short',
        day: 'numeric',
        ...yearOpt,
      });
  }
}

/**
 * The [start, end) ISO range covering the most recent `count` buckets of the
 * given `period`, up to and including the in-progress one. Boundaries are
 * aligned to the same period `window` the core uses so the server's buckets
 * line up exactly with what we requested.
 */
export function lastNBuckets(
  period: BucketPeriod,
  count: number,
  window: PeriodWindow = {},
  now: Date = new Date(),
): Required<TimeRange> {
  const end = bucketEnd(now, period, window);
  let start = bucketStart(now, period, window);
  for (let i = 1; i < count; i++) {
    // Step into the previous bucket, then normalize to its start.
    start = bucketStart(new Date(start.getTime() - 1), period, window);
  }
  return { start: toLocalISO(start), end: toLocalISO(end) };
}

/**
 * One page of a chart's history: the [start, end) range covering `count`
 * consecutive buckets, `pagesBack` whole pages before the page that ends with
 * the in-progress bucket. Page 0 is exactly `lastNBuckets(period, count)`;
 * page 1 is the `count` buckets before that, and so on — pages never overlap
 * and never skip a bucket, so stepping back walks the whole history.
 */
export function bucketPage(
  period: BucketPeriod,
  count: number,
  pagesBack = 0,
  window: PeriodWindow = {},
  now: Date = new Date(),
): Required<TimeRange> {
  let last = bucketStart(now, period, window);
  for (let i = 0; i < pagesBack * count; i++) {
    last = bucketStart(new Date(last.getTime() - 1), period, window);
  }
  return lastNBuckets(period, count, window, last);
}

/**
 * Caption for a run of buckets, from the first bucket's start to the last
 * one's: "Jan 2026 – Dec 2026", "Nov 29 – Dec 12, 2026", "2017 – 2026". A
 * single bucket is named once.
 */
export function bucketSpanLabel(
  firstStart: string,
  lastStart: string,
  period: BucketPeriod,
): string {
  const a = new Date(firstStart);
  const b = new Date(lastStart);
  if (Number.isNaN(a.getTime()) || Number.isNaN(b.getTime())) return '';
  const fmt = (d: Date, withYear: boolean): string => {
    switch (period) {
      case 'year':
        return String(d.getFullYear());
      case 'month':
        return d.toLocaleDateString(undefined, { month: 'short', year: 'numeric' });
      default:
        return d.toLocaleDateString(undefined, {
          month: 'short',
          day: 'numeric',
          ...(withYear ? { year: 'numeric' as const } : {}),
        });
    }
  };
  if (a.getTime() === b.getTime()) return fmt(b, true);
  // Days and weeks name the year once when both ends share it.
  return `${fmt(a, a.getFullYear() !== b.getFullYear())} – ${fmt(b, true)}`;
}
