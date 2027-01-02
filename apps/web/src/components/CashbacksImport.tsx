import { useState, type FormEvent } from 'react';
import type { CashbacksImportRequest } from '../api/client.ts';

const STORAGE_KEY = 'countroster.cashbacks';

/** The Cashbacks server last used, kept in this browser between visits. */
export function loadCashbacksServer(storage: Pick<Storage, 'getItem'> = localStorage): {
  url: string;
  token: string;
} {
  try {
    const got = JSON.parse(storage.getItem(STORAGE_KEY) ?? '{}') as Record<string, unknown>;
    return {
      url: typeof got.url === 'string' ? got.url : '',
      token: typeof got.token === 'string' ? got.token : '',
    };
  } catch {
    return { url: '', token: '' };
  }
}

function isoDay(d: Date): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

/** The range offered at first: the first of this month to today. */
export function defaultRange(today: Date): { from: string; to: string } {
  return { from: isoDay(new Date(today.getFullYear(), today.getMonth(), 1)), to: isoDay(today) };
}

/**
 * The form that pulls card transactions from a Cashbacks server: its
 * address, its token and a range of days. Nothing is fetched until the
 * button is pressed. The address and token are remembered in this browser
 * only; the CountRoster server stores neither.
 */
export function CashbacksImport({
  disabled,
  onImport,
  today = new Date(),
}: {
  disabled: boolean;
  /** Runs the import; the page reports how it went. */
  onImport: (req: CashbacksImportRequest) => void;
  today?: Date;
}) {
  const [server] = useState(() => loadCashbacksServer());
  const [url, setUrl] = useState(server.url);
  const [token, setToken] = useState(server.token);
  const [range] = useState(() => defaultRange(today));
  const [from, setFrom] = useState(range.from);
  const [to, setTo] = useState(range.to);

  const ready = url.trim() !== '' && token.trim() !== '' && from !== '' && to !== '' && from <= to;

  function submit(e: FormEvent) {
    e.preventDefault();
    if (!ready) return;
    const req = { url: url.trim(), token: token.trim(), from, to };
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify({ url: req.url, token: req.token }));
    } catch {
      /* private mode: the fields are typed again next time */
    }
    onImport(req);
  }

  return (
    <details className="txn__cashbacks" open={server.url !== ''}>
      <summary>Import from Cashbacks</summary>
      <form className="txn__cashbacks-form" onSubmit={submit}>
        <p className="muted">
          Pulls the card transactions Cashbacks holds for the days you pick. Days already
          imported are skipped. The address and token stay in this browser.
        </p>
        <label className="field">
          <span>Cashbacks address</span>
          <input
            type="url"
            inputMode="url"
            value={url}
            onChange={(e) => setUrl(e.target.value)}
            autoComplete="off"
            autoCapitalize="off"
            autoCorrect="off"
            spellCheck={false}
            placeholder="http://host:8484"
          />
        </label>
        <label className="field">
          <span>Cashbacks token</span>
          <input
            type="password"
            value={token}
            onChange={(e) => setToken(e.target.value)}
            autoComplete="off"
          />
        </label>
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
            Import these days
          </button>
        </div>
      </form>
    </details>
  );
}
