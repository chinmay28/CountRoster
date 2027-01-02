import { describe, it, expect, vi, afterEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { CashbacksSettings } from '../components/CashbacksSettings.tsx';

/**
 * The Settings section for the Cashbacks server. It has no domain half: it
 * talks to /api/cashbacks directly, so the server is a stubbed fetch.
 */
function server(initial: { configured: boolean; url: string }, put: { status: number; body?: unknown } = { status: 200 }) {
  let saved = initial;
  const calls: { method: string; body: unknown }[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(async (_url: string, init?: RequestInit) => {
      const method = init?.method ?? 'GET';
      const body = init?.body ? (JSON.parse(String(init.body)) as { url: string; token: string }) : undefined;
      calls.push({ method, body });
      if (method === 'PUT') {
        if (put.status !== 200) return new Response(JSON.stringify(put.body), { status: put.status });
        saved = { configured: true, url: body!.url };
      }
      if (method === 'DELETE') {
        saved = { configured: false, url: '' };
        return new Response(null, { status: 204 });
      }
      return new Response(JSON.stringify(saved), { status: 200 });
    }),
  );
  return calls;
}

afterEach(() => vi.unstubAllGlobals());

describe('Cashbacks settings', () => {
  it('saves an address and a token, and never shows the token again', async () => {
    const user = userEvent.setup();
    const calls = server({ configured: false, url: '' });
    render(<CashbacksSettings />);

    const save = await screen.findByRole('button', { name: 'Save' });
    expect(save).toBeDisabled(); // nothing typed
    expect(screen.queryByRole('button', { name: 'Forget' })).not.toBeInTheDocument();

    await user.type(screen.getByLabelText('Cashbacks address'), ' http://cash.example:8484 ');
    expect(save).toBeDisabled(); // a first save needs a token
    await user.type(screen.getByLabelText('Cashbacks token'), 'a-token-of-some-length');
    await user.click(save);

    expect(await screen.findByText(/saved/i)).toBeInTheDocument();
    expect(calls.find((c) => c.method === 'PUT')?.body).toEqual({
      url: 'http://cash.example:8484',
      token: 'a-token-of-some-length',
    });
    expect(screen.getByLabelText('Cashbacks token')).toHaveValue('');
    expect(await screen.findByRole('button', { name: 'Forget' })).toBeInTheDocument();
  });

  it('changes the address without the token, and forgets the server', async () => {
    const user = userEvent.setup();
    const calls = server({ configured: true, url: 'http://cash.example:8484' });
    render(<CashbacksSettings />);

    const address = await screen.findByLabelText('Cashbacks address');
    expect(address).toHaveValue('http://cash.example:8484');
    await user.clear(address);
    await user.type(address, 'http://10.0.0.5:8484');
    await user.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText(/saved/i)).toBeInTheDocument();
    expect(calls.find((c) => c.method === 'PUT')?.body).toEqual({ url: 'http://10.0.0.5:8484', token: '' });

    await user.click(screen.getByRole('button', { name: 'Forget' }));
    expect(await screen.findByText('Forgotten.')).toBeInTheDocument();
    expect(screen.getByLabelText('Cashbacks address')).toHaveValue('');
    expect(calls.some((c) => c.method === 'DELETE')).toBe(true);
  });

  it("shows the server's reason when a save is refused", async () => {
    const user = userEvent.setup();
    server(
      { configured: false, url: '' },
      { status: 400, body: { error: 'The Cashbacks address must look like http://host:8484' } },
    );
    render(<CashbacksSettings />);
    await user.type(await screen.findByLabelText('Cashbacks address'), 'http://x');
    await user.type(screen.getByLabelText('Cashbacks token'), 'a-token-of-some-length');
    await user.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText(/must look like/i)).toBeInTheDocument();
  });

  it('shows nothing on a server that does not know Cashbacks', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response('not found', { status: 404 })));
    const { container } = render(<CashbacksSettings />);
    await new Promise((r) => setTimeout(r, 20));
    expect(container).toBeEmptyDOMElement();
  });
});
