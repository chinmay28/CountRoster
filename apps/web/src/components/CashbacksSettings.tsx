import { useEffect, useState, type FormEvent } from 'react';
import {
  forgetCashbacksSettings,
  getCashbacksSettings,
  saveCashbacksSettings,
} from '../api/client.ts';
import { useAsync } from '../app/useAsync.ts';

/**
 * The Settings section for the Cashbacks server that card transactions are
 * imported from: its address and its API token. The server keeps both; the
 * token is never sent back, so its field is empty when one is saved, and
 * leaving it empty keeps that one. On a server too old to know Cashbacks the
 * section is not shown.
 */
export function CashbacksSettings() {
  const saved = useAsync(() => getCashbacksSettings(), []);
  const [url, setUrl] = useState('');
  const [token, setToken] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (saved.data) setUrl(saved.data.url);
  }, [saved.data]);

  if (!saved.data) return null;
  const configured = saved.data.configured;

  async function run(action: () => Promise<string>) {
    setBusy(true);
    setError(null);
    setMessage(null);
    try {
      setMessage(await action());
      setToken('');
      saved.reload();
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  }

  function submit(e: FormEvent) {
    e.preventDefault();
    void run(async () => {
      await saveCashbacksSettings({ url: url.trim(), token: token.trim() });
      return 'Saved. Import from the Transactions page.';
    });
  }

  function forget() {
    void run(async () => {
      await forgetCashbacksSettings();
      setUrl('');
      return 'Forgotten.';
    });
  }

  return (
    <section className="card data__section">
      <h2>Cashbacks</h2>
      <p className="muted">
        The Cashbacks server to import card transactions from. The token is kept on this
        server, is never shown again, and is left out of backups.
      </p>
      <form className="txn__cashbacks-form" onSubmit={submit}>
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
            placeholder={configured ? 'saved; leave empty to keep it' : ''}
          />
        </label>
        <div className="data__actions">
          <button
            type="submit"
            className="btn btn--primary"
            disabled={busy || url.trim() === '' || (!configured && token.trim() === '')}
          >
            Save
          </button>
          {configured && (
            <button type="button" className="btn" disabled={busy} onClick={forget}>
              Forget
            </button>
          )}
        </div>
      </form>
      {message && <p className="data__ok" role="status">{message}</p>}
      {error && <p className="error">{error}</p>}
    </section>
  );
}
