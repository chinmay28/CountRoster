import { useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { getCashbacksSettings } from '../api/client.ts';
import { useAsync } from '../app/useAsync.ts';

function isoDay(d: Date): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

/** The range offered at first: the first of this month to today. */
export function defaultRange(today: Date): { from: string; to: string } {
  return { from: isoDay(new Date(today.getFullYear(), today.getMonth(), 1)), to: isoDay(today) };
}

/**
 * Pulls card transactions from the Cashbacks server saved in Settings: a
 * range of days and a button. Nothing is fetched until the button is
 * pressed. With no server saved it points at Settings instead; on a server
 * too old to know Cashbacks it shows nothing.
 */
export function CashbacksImport({
  disabled,
  onImport,
  today = new Date(),
}: {
  disabled: boolean;
  /** Runs the import; the page reports how it went. */
  onImport: (range: { from: string; to: string }) => void;
  today?: Date;
}) {
  const settings = useAsync(() => getCashbacksSettings(), []);
  const [range] = useState(() => defaultRange(today));
  const [from, setFrom] = useState(range.from);
  const [to, setTo] = useState(range.to);

  if (!settings.data) return null;
  if (!settings.data.configured) {
    return (
      <p className="muted">
        To import from Cashbacks, <Link to="/data">set its server in Settings</Link>.
      </p>
    );
  }

  const ready = from !== '' && to !== '' && from <= to;
  function submit(e: FormEvent) {
    e.preventDefault();
    if (ready) onImport({ from, to });
  }

  return (
    <form className="txn__cashbacks" onSubmit={submit}>
      <p className="muted">
        Or import from Cashbacks ({settings.data.url}) for the days you pick. Days already
        imported are skipped.
      </p>
      <div className="txn__cashbacks-days">
        <label className="field">
          <span>From</span>
          <input type="date" value={from} max={to || undefined} onChange={(e) => setFrom(e.target.value)} />
        </label>
        <label className="field">
          <span>To</span>
          <input type="date" value={to} min={from || undefined} onChange={(e) => setTo(e.target.value)} />
        </label>
      </div>
      <div>
        <button type="submit" className="btn btn--primary" disabled={disabled || !ready}>
          Import from Cashbacks
        </button>
      </div>
    </form>
  );
}
