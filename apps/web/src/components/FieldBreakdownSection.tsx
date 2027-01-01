import { useMemo, useState } from 'react';
import type { FieldBreakdownSlice, Tracker, TrackerField } from '@countroster/core';
import { useCore } from '../app/CoreContext.tsx';
import { useAsync } from '../app/useAsync.ts';
import { formatValue } from '../lib/format.ts';
import { donutArcPath, percentShares } from '../lib/donut.ts';
import { resetPeriodOptions } from '../lib/range.ts';
import { chartableFields, hasCategories, sliceColor } from '../lib/fields.ts';

interface FieldBreakdownSectionProps {
  tracker: Tracker;
  fields: readonly TrackerField[];
  /**
   * The tracker's entries, oldest first. Their instants bound the period
   * dropdown the same way the composition card's does.
   */
  entries: readonly { occurred_at: string }[];
  /** Bumped on any write so the breakdown re-fetches with the entry list. */
  refreshKey?: number;
}

/** The view dropdown's value for "every Yes/No field, as categories". */
const CATEGORIES = 'categories';

/**
 * "Breakdown" card: a pie of what share of the tracker's total each category
 * accounts for.
 *
 * Two kinds of view share it. **Categories** — offered, and the default, once
 * a tracker has two or more Yes/No fields — reads those fields as the
 * categories themselves: a cashback tracker's dollars by card, with whatever
 * was filed under none of them in "Uncategorized". The per-field views split
 * the total across one field's answers instead: the milk tracker's
 * millilitres by bottle / formula / breast.
 *
 * A derived tracker has no fields of its own, so it gets the categories view
 * alone: its sources' Yes/No fields, matched by name, as the server reports
 * them — a household's spending by category across each card's tracker.
 */
export function FieldBreakdownSection({
  tracker,
  fields,
  entries,
  refreshKey = 0,
}: FieldBreakdownSectionProps) {
  const core = useCore();
  const chartable = useMemo(() => chartableFields(fields), [fields]);
  const categories = hasCategories(fields);
  // '' until the user picks: the default follows the field list rather than
  // pinning to a field that may have just been renamed away.
  const [view, setView] = useState('');
  const [selected, setSelected] = useState('all');
  // A server older than the category route answers 404. Remember that and
  // fall back to the per-field views, which it does have.
  const [categoriesFailed, setCategoriesFailed] = useState(false);

  const derived = tracker.is_derived === 1;
  const offerCategories = (categories || derived) && !categoriesFailed;
  const field = chartable.find((f) => f.id === view) ?? null;
  const byCategory = offerCategories && (view === CATEGORIES || !field);
  const active = byCategory ? null : (field ?? chartable[0] ?? null);

  const options = useMemo(() => {
    // A tracker that never resets still deserves a way to scope the
    // breakdown, so fall back to months rather than offering nothing. The
    // tracker itself carries the window shape (week/month/year starts).
    const windows = resetPeriodOptions(
      tracker.reset_period === 'never' ? 'monthly' : tracker.reset_period,
      tracker,
      entries[0]?.occurred_at,
    );
    // Only windows something was logged in — the rest are empty pies.
    const instants = entries.map((e) => new Date(e.occurred_at).getTime());
    return windows.filter((o) => {
      const start = new Date(o.range.start).getTime();
      const end = new Date(o.range.end).getTime();
      return instants.some((t) => t >= start && t < end);
    });
    // Depend on the window fields rather than the tracker object, so a
    // refetch that returns identical values doesn't rebuild the list.
  }, [
    tracker.reset_period,
    tracker.week_start,
    tracker.day_start_minute,
    tracker.month_start_day,
    tracker.year_start_month,
    entries,
  ]);
  const window = options.find((o) => o.value === selected);

  const { data: slices } = useAsync(async () => {
    if (byCategory) {
      try {
        return await core.stats.categoryBreakdown(tracker.id, window?.range);
      } catch {
        setCategoriesFailed(true);
        return [];
      }
    }
    return active ? core.stats.fieldBreakdown(tracker.id, active.id, window?.range) : [];
  }, [tracker.id, byCategory, active?.id, window?.range.start, window?.range.end, refreshKey]);

  const all = slices ?? [];
  // What a derived tracker's categories are is the server's to say, so the
  // card waits for the answer; it follows the same rule as a tracker's own
  // fields — one category alone is not a set of them.
  if (derived ? !byCategory || !hasCategorySlices(all) : chartable.length === 0) return null;
  if (!byCategory && !active) return null;

  // A color belongs to a slice's place in the full list, so it doesn't change
  // when the period does and another slice drops to zero.
  const colored = all.map((slice, i) => ({ slice, color: fillFor(slice, i) }));
  // Per field, every answer keeps its legend row even at zero. A dozen
  // categories nothing was filed under would only bury the ones that matter.
  // The ones that remain read largest first, with the two buckets that aren't
  // a category of their own — several at once, and none — kept at the end.
  const rows = byCategory
    ? colored
        .filter((r) => r.slice.count > 0)
        .sort(
          (a, b) =>
            Number(a.slice.field_id === '') - Number(b.slice.field_id === '') ||
            (a.slice.field_id === '' ? 0 : b.slice.total - a.slice.total),
        )
    : colored;
  const total = rows.reduce((sum, r) => sum + r.slice.total, 0);
  // Entries can cancel out: $20 spent and $20 refunded nets to nothing, but it
  // was still logged. Only a positive total is a whole to take shares of, so
  // otherwise the legend stands alone, without the pie or the percentages.
  // Shares are of that net total and keep their sign: a category that nets
  // negative reads as a negative percentage, the rest add to more than 100,
  // and the column as a whole sums to exactly 100.
  const logged = rows.some((r) => r.slice.count > 0);
  const hasWhole = total > 0;
  const shares = percentShares(rows.map((r) => r.slice.total));
  const subject = byCategory ? 'category' : active!.name.toLowerCase();
  const windowLabel = window ? centerLabel(window.label) : 'all time';

  return (
    <section className="detail__breakdown card">
      <div className="breakdown__head">
        <h2>Breakdown</h2>
        <div className="breakdown__selects">
          {chartable.length + (offerCategories ? 1 : 0) > 1 && (
            <select
              aria-label="Breakdown field"
              value={byCategory ? CATEGORIES : active!.id}
              onChange={(e) => setView(e.target.value)}
            >
              {offerCategories && <option value={CATEGORIES}>Categories</option>}
              {chartable.map((f) => (
                <option key={f.id} value={f.id}>
                  {f.name}
                </option>
              ))}
            </select>
          )}
          {options.length > 0 && (
            <select
              aria-label="Breakdown period"
              value={window ? selected : 'all'}
              onChange={(e) => setSelected(e.target.value)}
            >
              <option value="all">All time</option>
              {options.map((o) => (
                <option key={o.value} value={o.value}>
                  {o.label}
                </option>
              ))}
            </select>
          )}
        </div>
      </div>
      <p className="muted breakdown__subtitle">
        {tracker.name} by {subject}
        {window ? `, ${window.label.toLowerCase()}` : ''}.
      </p>

      {!logged ? (
        <p className="muted">
          {window ? 'Nothing logged in this period.' : 'Nothing logged yet.'}
        </p>
      ) : (
        <div className="breakdown__body">
          {hasWhole ? (
            <BreakdownPie
              tracker={tracker}
              rows={rows}
              shares={shares}
              total={total}
              subject={subject}
              windowLabel={windowLabel}
            />
          ) : (
            <p className="muted breakdown__net">
              Net total {formatValue(tracker, total)}, so there are no shares to chart.
            </p>
          )}
          <ul className="breakdown__legend">
            {rows.map(({ slice, color }, i) => (
              <li key={slice.key || 'unset'} className="breakdown__item">
                <span
                  className="breakdown__swatch"
                  style={{ background: color }}
                  aria-hidden="true"
                />
                <span className="breakdown__name">{slice.label}</span>
                <span className="muted breakdown__share">
                  {formatValue(tracker, slice.total)} · {hasWhole && `${shares[i]}% · `}
                  {slice.count} {slice.count === 1 ? 'entry' : 'entries'}
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </section>
  );
}

interface PieRow {
  slice: FieldBreakdownSlice;
  color: string;
}

/**
 * A slice's fill. The bucket for entries that named no category (or left the
 * field blank) is deliberately drab — it's the absence of an answer, not one
 * more category. "Multiple" is neutral for the same reason; it is the one
 * keyed slice that stands for no field, which is how it's told apart.
 */
function fillFor(slice: FieldBreakdownSlice, index: number): string {
  if (slice.key === '') return 'color-mix(in srgb, var(--muted) 45%, var(--surface))';
  if (slice.field_id === '') return 'var(--muted)';
  return sliceColor(slice.color, index);
}

/** Pie geometry (viewBox units) — the composition donut's, so the two match. */
const SIZE = 160;
const CENTER = SIZE / 2;
const R_OUTER = 76;
const R_INNER = 50;

function BreakdownPie({
  tracker,
  rows,
  shares,
  total,
  subject,
  windowLabel,
}: {
  tracker: Tracker;
  rows: PieRow[];
  shares: number[];
  total: number;
  subject: string;
  windowLabel: string;
}) {
  // Cumulative shares → one sector per slice with something in it. A negative
  // total (a refund outweighing its category) can't be drawn as a sector, so
  // it draws nothing and the legend carries its negative share. The sectors
  // are sized against each other; their labels are shares of the net total.
  const sum = rows.reduce((s, r) => s + Math.max(0, r.slice.total), 0);
  let cursor = 0;
  const arcs = rows.map((row, i) => {
    const start = cursor;
    cursor += Math.max(0, row.slice.total) / sum;
    return { row, start, end: cursor, percent: shares[i]! };
  });

  // The total is shown to the cent, exactly as the legend's rows are.
  const centerText = formatValue(tracker, total);

  return (
    <svg
      className="breakdown__pie"
      viewBox={`0 0 ${SIZE} ${SIZE}`}
      role="img"
      aria-label={`${tracker.name} by ${subject} (${windowLabel}): ${arcs
        .filter((a) => a.end > a.start)
        .map((a) => `${a.row.slice.label} ${a.percent}%`)
        .join(', ')}`}
    >
      {arcs.map(({ row, start, end, percent }) => {
        if (end - start <= 0) return null;
        const key = row.slice.key || 'unset';
        const label = `${row.slice.label}: ${formatValue(tracker, row.slice.total)} (${percent}%)`;
        // A slice that is the whole circle has coincident arc endpoints, so
        // its path degenerates — draw the full ring as a stroked circle.
        if (end - start >= 0.9999) {
          return (
            <circle
              key={key}
              cx={CENTER}
              cy={CENTER}
              r={(R_OUTER + R_INNER) / 2}
              fill="none"
              stroke={row.color}
              strokeWidth={R_OUTER - R_INNER}
            >
              <title>{label}</title>
            </circle>
          );
        }
        return (
          <path
            key={key}
            d={donutArcPath(start, end, CENTER, CENTER, R_OUTER, R_INNER)}
            fill={row.color}
            stroke="var(--surface)"
            strokeWidth={2}
          >
            <title>{label}</title>
          </path>
        );
      })}
      <text
        x={CENTER}
        y={CENTER - 2}
        textAnchor="middle"
        className="composition__donut-total"
        style={{ fontSize: centerFontSize(centerText) }}
      >
        {centerText}
      </text>
      <text x={CENTER} y={CENTER + 16} textAnchor="middle" className="composition__donut-label">
        {windowLabel}
      </text>
    </svg>
  );
}

/**
 * The font size (viewBox units) at which the total fits inside the ring. It
 * is never rounded or abbreviated to fit — "$14,528.08" keeps its cents — so
 * a long figure is set smaller instead of running over the slices.
 */
export function centerFontSize(text: string): number {
  /** The stylesheet's size for a figure short enough not to need this. */
  const FULL = 18;
  /** Width the hole offers at the text's height, clear of the ring. */
  const ROOM = 2 * R_INNER - 12;
  /** Average advance of a bold digit, as a fraction of the font size. */
  const ADVANCE = 0.6;
  return Math.min(FULL, Math.floor((ROOM / (Math.max(1, text.length) * ADVANCE)) * 10) / 10);
}

/**
 * Whether a category breakdown names enough categories to be worth a pie:
 * two or more, not counting the "Multiple" and "Uncategorized" buckets. Every
 * category is reported even at zero, so the answer doesn't depend on the range.
 */
export function hasCategorySlices(slices: readonly FieldBreakdownSlice[]): boolean {
  return slices.filter((s) => s.field_id !== '').length >= 2;
}

/** "This year" → "this year" under the number; date labels stay as-is. */
function centerLabel(label: string): string {
  return /^(This|Last|Today|Yesterday)/.test(label)
    ? label.charAt(0).toLowerCase() + label.slice(1)
    : label;
}
