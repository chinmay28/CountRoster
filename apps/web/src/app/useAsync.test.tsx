import { describe, it, expect, vi, afterEach } from 'vitest';
import { act, render, screen } from '@testing-library/react';
import { useAsync, REFOCUS_RELOAD_MS } from './useAsync.ts';

/** Shows what a page would: a placeholder while loading, else the data. */
function Probe({ loader, dep = 0 }: { loader: () => Promise<string>; dep?: number }) {
  const { data, loading, error, reload } = useAsync(loader, [dep]);
  if (loading) return <p>Loading…</p>;
  if (error) return <p>Error: {error.message}</p>;
  return (
    <div>
      <p>{data}</p>
      <button onClick={reload}>reload</button>
      {/* Stands in for a half-filled form the refresh must not wipe. */}
      <input aria-label="draft" defaultValue="" />
    </div>
  );
}

function becomeVisible() {
  act(() => {
    document.dispatchEvent(new Event('visibilitychange'));
  });
}

afterEach(() => {
  vi.useRealTimers();
});

describe('useAsync refresh on focus', () => {
  it('reloads quietly when the page comes back, keeping what is on screen', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    let n = 0;
    let release: () => void = () => {};
    const loader = vi.fn(() => {
      n += 1;
      const value = `count ${n}`;
      if (n === 1) return Promise.resolve(value);
      return new Promise<string>((resolve) => {
        release = () => resolve(value);
      });
    });
    render(<Probe loader={loader} />);
    expect(await screen.findByText('count 1')).toBeInTheDocument();
    const draft = screen.getByLabelText('draft') as HTMLInputElement;
    draft.value = 'half typed';

    // Too soon after the last load: no refresh.
    becomeVisible();
    expect(loader).toHaveBeenCalledTimes(1);

    vi.advanceTimersByTime(REFOCUS_RELOAD_MS + 1);
    becomeVisible();
    expect(loader).toHaveBeenCalledTimes(2);
    // While it's in flight the page stays as it was — no "Loading…".
    expect(screen.queryByText('Loading…')).not.toBeInTheDocument();
    expect(screen.getByText('count 1')).toBeInTheDocument();

    await act(async () => release());
    expect(await screen.findByText('count 2')).toBeInTheDocument();
    expect((screen.getByLabelText('draft') as HTMLInputElement).value).toBe('half typed');
  });

  it('keeps the old data when a quiet refresh fails', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const loader = vi
      .fn<() => Promise<string>>()
      .mockResolvedValueOnce('count 1')
      .mockRejectedValueOnce(new Error('server unreachable'));
    render(<Probe loader={loader} />);
    expect(await screen.findByText('count 1')).toBeInTheDocument();

    vi.advanceTimersByTime(REFOCUS_RELOAD_MS + 1);
    becomeVisible();
    await act(async () => {});
    expect(loader).toHaveBeenCalledTimes(2);
    expect(screen.getByText('count 1')).toBeInTheDocument();
    expect(screen.queryByText(/Error/)).not.toBeInTheDocument();
  });
});

describe('useAsync reload', () => {
  it('keeps the page mounted while it reloads, so child state survives a write', async () => {
    let release: () => void = () => {};
    const loader = vi
      .fn<() => Promise<string>>()
      .mockResolvedValueOnce('count 1')
      .mockImplementationOnce(
        () => new Promise<string>((resolve) => (release = () => resolve('count 2'))),
      );
    render(<Probe loader={loader} />);
    expect(await screen.findByText('count 1')).toBeInTheDocument();
    (screen.getByLabelText('draft') as HTMLInputElement).value = 'doordash';

    act(() => screen.getByRole('button', { name: 'reload' }).click());
    expect(loader).toHaveBeenCalledTimes(2);
    expect(screen.queryByText('Loading…')).not.toBeInTheDocument();
    expect(screen.getByText('count 1')).toBeInTheDocument();

    await act(async () => release());
    expect(await screen.findByText('count 2')).toBeInTheDocument();
    expect((screen.getByLabelText('draft') as HTMLInputElement).value).toBe('doordash');
  });

  it('reports a failed reload — unlike a failed background refresh', async () => {
    const loader = vi
      .fn<() => Promise<string>>()
      .mockResolvedValueOnce('count 1')
      .mockRejectedValueOnce(new Error('server unreachable'));
    render(<Probe loader={loader} />);
    expect(await screen.findByText('count 1')).toBeInTheDocument();

    await act(async () => screen.getByRole('button', { name: 'reload' }).click());
    expect(await screen.findByText('Error: server unreachable')).toBeInTheDocument();
  });

  it('still shows the placeholder when the deps change to something else', async () => {
    let release: () => void = () => {};
    const loader = vi
      .fn<() => Promise<string>>()
      .mockResolvedValueOnce('tracker A')
      .mockImplementationOnce(
        () => new Promise<string>((resolve) => (release = () => resolve('tracker B'))),
      );
    const { rerender } = render(<Probe loader={loader} dep={1} />);
    expect(await screen.findByText('tracker A')).toBeInTheDocument();

    rerender(<Probe loader={loader} dep={2} />);
    expect(screen.getByText('Loading…')).toBeInTheDocument();
    await act(async () => release());
    expect(await screen.findByText('tracker B')).toBeInTheDocument();
  });
});
