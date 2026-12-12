import { describe, it, expect, afterEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { AboutSection, NOTICES_PATH, SOURCE_URL } from '../components/AboutSection.tsx';

afterEach(() => {
  delete window.CountRosterNative;
  delete window.__countrosterNativeReply;
});

/** A stand-in app: answers `appMode` with [info], records every method asked. */
function installApp(capabilities: string[], info: { current: string; switchTo: string | null }) {
  const asked: string[] = [];
  window.CountRosterNative = {
    capabilities: () => JSON.stringify(capabilities),
    postMessage: (json) => {
      const { id, method } = JSON.parse(json) as { id: number; method: string };
      asked.push(method);
      const value = method === 'appMode' ? JSON.stringify(info) : true;
      setTimeout(() => window.__countrosterNativeReply?.(id, true, value), 0);
    },
  };
  return asked;
}

describe('AboutSection', () => {
  it('links the source (AGPL) and the third-party notices', () => {
    render(<AboutSection />);
    expect(screen.getByText(/GNU Affero General Public License v3\.0/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Source code' })).toHaveAttribute('href', SOURCE_URL);
    expect(screen.getByRole('link', { name: 'Open-source licences' })).toHaveAttribute('href', NOTICES_PATH);
  });

  it('says nothing about app modes in a browser', () => {
    render(<AboutSection />);
    expect(screen.queryByText('Where CountRoster runs')).not.toBeInTheDocument();
  });

  it('says nothing in an app that predates the mode controls', async () => {
    installApp(['saveUrl', 'pinShortcut'], { current: 'On this phone', switchTo: null });
    render(<AboutSection />);
    await new Promise((r) => setTimeout(r, 10));
    expect(screen.queryByText('Where CountRoster runs')).not.toBeInTheDocument();
  });

  it('shows the app’s mode and passes the switch and the change on to it', async () => {
    const user = userEvent.setup();
    const asked = installApp(['appMode', 'switchMode', 'openModeSetup'], {
      current: 'On this phone',
      switchTo: 'Connect to a server',
    });
    render(<AboutSection />);
    expect(await screen.findByText('On this phone')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Connect to a server' }));
    await user.click(screen.getByRole('button', { name: 'Change…' }));
    await waitFor(() => expect(asked).toEqual(['appMode', 'switchMode', 'openModeSetup']));
  });

  it('offers no switch when the app has nowhere to switch to', async () => {
    installApp(['appMode', 'switchMode', 'openModeSetup'], {
      current: 'Server · pi.local',
      switchTo: null,
    });
    render(<AboutSection />);
    expect(await screen.findByText('Server · pi.local')).toBeInTheDocument();
    // Only "Change…" is left.
    expect(screen.getAllByRole('button').map((b) => b.textContent)).toEqual(['Change…']);
  });
});
