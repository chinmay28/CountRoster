import { useEffect, useState } from 'react';
import { nativeBridge, type AppModeInfo } from '../lib/platform.ts';
import { APP_VERSION } from '../version.ts';

/** Where the source lives. AGPL §13: people using a network copy can get it. */
export const SOURCE_URL = 'https://github.com/chinmay28/CountRoster';

/** Generated at build time by scripts/licenses.mjs. */
export const NOTICES_PATH = '/third-party-notices.txt';

/**
 * Licence and attribution. CountRoster is AGPL-3.0, so anyone using it —
 * including over a network — is owed a way to its source; and the permissive
 * licences of what it's built on require their notices to travel with it.
 */
export function AboutSection() {
  return (
    <section className="card data__section" aria-labelledby="about-heading">
      <h2 id="about-heading">About</h2>
      <p className="muted">
        CountRoster {APP_VERSION} is free software under the GNU Affero General Public
        License v3.0.
      </p>
      <div className="data__actions">
        <a className="btn" href={SOURCE_URL} target="_blank" rel="noreferrer">
          Source code
        </a>
        <a className="btn" href={NOTICES_PATH} target="_blank" rel="noreferrer">
          Open-source licences
        </a>
      </div>
      <AppModeControls />
    </section>
  );
}

/**
 * Inside the mobile app only: where it runs — its own engine ("On this
 * phone") or a server's web client — with the one-tap switch to the other and
 * a way to the app's first screen, where the server's address is changed.
 * The app owns every decision; this only shows its words and passes the taps
 * on. Absent in a browser, and in an app too old to answer.
 */
function AppModeControls() {
  const bridge = nativeBridge();
  const supported = bridge?.has('appMode') ?? false;
  const [mode, setMode] = useState<AppModeInfo | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!bridge || !supported) return;
    let cancelled = false;
    const load = () =>
      bridge.appMode().then(
        (info) => !cancelled && setMode(info),
        () => {},
      );
    void load();
    // Back from the app's first screen, the address may have changed.
    const onVisible = () => document.visibilityState === 'visible' && void load();
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      cancelled = true;
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [bridge, supported]);

  if (!bridge || !mode) return null;

  const run = (action: () => Promise<void>) => () => {
    setError(null);
    action().catch((err: unknown) => setError(err instanceof Error ? err.message : String(err)));
  };

  return (
    <div className="about__mode">
      <h3>Where CountRoster runs</h3>
      <p className="muted">{mode.current}</p>
      <div className="data__actions">
        {mode.switchTo && bridge.has('switchMode') && (
          <button type="button" className="btn btn--primary" onClick={run(bridge.switchMode)}>
            {mode.switchTo}
          </button>
        )}
        {bridge.has('openModeSetup') && (
          <button type="button" className="btn" onClick={run(bridge.openModeSetup)}>
            Change…
          </button>
        )}
      </div>
      {error && <p className="error">{error}</p>}
    </div>
  );
}
