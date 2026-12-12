import { describe, it, expect, beforeEach, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {
  createMemoryRouter,
  RouterProvider,
} from 'react-router-dom';
import { CoreValueProvider } from './CoreContext.tsx';
import { AppLayout } from './AppLayout.tsx';
import { HomePage } from '../pages/HomePage.tsx';
import { TrackerDetailPage } from '../pages/TrackerDetailPage.tsx';
import { TrackerFormPage } from '../pages/TrackerFormPage.tsx';
import { NotFoundPage } from '../pages/NotFoundPage.tsx';
import { makeTestCore, type TestCore } from '../test/makeTestCore.ts';
import { toLocalISO } from '@countroster/core';
import { APP_VERSION } from '../version.ts';

function renderApp(test: TestCore, initialPath = '/') {
  const router = createMemoryRouter(
    [
      {
        path: '/',
        element: <AppLayout />,
        children: [
          { index: true, element: <HomePage /> },
          { path: 'trackers/new', element: <TrackerFormPage /> },
          { path: 'trackers/:id', element: <TrackerDetailPage /> },
          { path: 'trackers/:id/edit', element: <TrackerFormPage /> },
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
    { initialEntries: [initialPath] },
  );
  return render(
    <CoreValueProvider value={{ core: test.core, connected: true }}>
      <RouterProvider router={router} />
    </CoreValueProvider>,
  );
}

let test: TestCore;
beforeEach(async () => {
  test = await makeTestCore();
});

describe('HomePage', () => {
  it('shows the empty state when there are no trackers', async () => {
    renderApp(test);
    expect(await screen.findByText('No trackers yet')).toBeInTheDocument();
  });

  it('lists active trackers with today totals', async () => {
    const t = await test.createTracker({ name: 'Water' });
    await test.core.entries.log(t.id, { value: 3 });
    renderApp(test);
    expect(await screen.findByText('Water')).toBeInTheDocument();
    expect(await screen.findByText('3')).toBeInTheDocument();
  });
});

describe('mobile tab bar', () => {
  it('renders the bottom navigation and marks the current route active', async () => {
    renderApp(test);

    const tabBar = document.querySelector('.tab-bar') as HTMLElement;
    expect(tabBar).toBeInTheDocument();
    // All four primary destinations are present as tabs.
    for (const label of ['Home', 'Transactions', 'Groups', 'Settings']) {
      expect(within(tabBar).getByText(label)).toBeInTheDocument();
    }
    // On "/", the Home tab is the active one.
    const home = within(tabBar).getByText('Home').closest('a')!;
    expect(home.className).toContain('tab-bar__item--active');
  });
});

describe('quick log', () => {
  it('logs the default value when the value field is left blank', async () => {
    const user = userEvent.setup();
    await test.createTracker({ name: 'Pushups', default_value: 5 });
    renderApp(test);

    await screen.findByText('Pushups');
    const card = screen.getByText('Pushups').closest('.tracker-card')! as HTMLElement;
    // Open the log panel, then submit without typing a value (uses the default).
    await user.click(within(card).getByRole('button', { name: /log pushups/i }));
    await user.click(within(card).getByRole('button', { name: 'Log' }));

    await waitFor(() => expect(within(card).getByText('5')).toBeInTheDocument());
  });
});

describe('create tracker flow', () => {
  it('creates a tracker and navigates to its detail page', async () => {
    const user = userEvent.setup();
    renderApp(test, '/trackers/new');

    await user.type(await screen.findByLabelText('Name'), 'Coffee');
    await user.click(screen.getByRole('button', { name: /create tracker/i }));

    expect(await screen.findByRole('heading', { name: 'Coffee' })).toBeInTheDocument();
    const trackers = await test.core.trackers.list();
    expect(trackers.map((t) => t.name)).toContain('Coffee');
  });
});

describe('secondary units', () => {
  it('reads a home card total in the tracker\'s secondary unit', async () => {
    const t = await test.createTracker({
      name: 'Papu Weight',
      kind: 'number',
      is_snapshot: 1,
      unit: 'g',
      secondary_unit: 'lb+16oz',
      secondary_factor: 0.002204622621848776,
    });
    await test.core.entries.log(t.id, { value: 3350 });

    renderApp(test);

    const card = (await screen.findByText('Papu Weight')).closest('.tracker-card')!;
    await waitFor(() =>
      expect(within(card as HTMLElement).getByText('3350 g')).toBeInTheDocument(),
    );
    // The same weight, in the unit it's actually thought about in.
    expect(within(card as HTMLElement).getByText('7 lb 6.17 oz')).toBeInTheDocument();
  });

  it('saves a suggested conversion from the tracker form', async () => {
    const user = userEvent.setup();
    renderApp(test, '/trackers/new');

    await user.type(await screen.findByLabelText('Name'), 'Weight');
    // The menu only knows what to suggest once the primary unit is typed.
    await user.type(screen.getByLabelText('Unit (optional)'), 'g');
    await user.selectOptions(
      screen.getByLabelText('Also show as (optional)'),
      'pounds + ounces',
    );
    await user.click(screen.getByRole('button', { name: /create tracker/i }));

    await screen.findByRole('heading', { name: 'Weight' });
    const [created] = await test.core.trackers.list();
    expect(created).toMatchObject({
      unit: 'g',
      secondary_unit: 'lb+16oz',
    });
  });

  it('reopens the edit form on the conversion the tracker already has', async () => {
    const t = await test.createTracker({
      name: 'Weight',
      unit: 'g',
      secondary_unit: 'lb+16oz',
      secondary_factor: 0.002204622621848776,
    });
    renderApp(test, `/trackers/${t.id}/edit`);

    const select = await screen.findByLabelText('Also show as (optional)');
    expect((select as HTMLSelectElement).selectedOptions[0]!.textContent).toBe(
      'pounds + ounces',
    );
    // …and says what the reading will look like.
    expect(screen.getByText(/1000 g → 2 lb 3.27 oz/)).toBeInTheDocument();
  });

  it('refuses a hand-entered unit with no factor to convert by', async () => {
    const user = userEvent.setup();
    renderApp(test, '/trackers/new');

    await user.type(await screen.findByLabelText('Name'), 'Widgets');
    await user.selectOptions(screen.getByLabelText('Also show as (optional)'), 'custom');
    await user.type(screen.getByLabelText('Unit'), 'crates');
    await user.click(screen.getByRole('button', { name: /create tracker/i }));

    expect(
      await screen.findByText(/"crates" needs a conversion factor/),
    ).toBeInTheDocument();
    expect(await test.core.trackers.list()).toHaveLength(0);
  });
});

describe('period windows', () => {
  it('saves a custom day / month / year window from the tracker form', async () => {
    const user = userEvent.setup();
    renderApp(test, '/trackers/new');

    await user.type(await screen.findByLabelText('Name'), 'Rent');
    // Days run 7:00 AM -> 6:59 AM; months open on the 8th; years in April.
    // (A time input takes a whole value at once, not keystrokes.)
    fireEvent.change(screen.getByLabelText('Day starts at'), {
      target: { value: '07:00' },
    });
    await user.selectOptions(screen.getByLabelText('Week starts on'), '0');
    await user.selectOptions(screen.getByLabelText('Month starts on'), '8');
    await user.selectOptions(screen.getByLabelText('Year starts in'), '4');
    await user.click(screen.getByRole('button', { name: /create tracker/i }));

    await screen.findByRole('heading', { name: 'Rent' });
    const [created] = await test.core.trackers.list();
    expect(created).toMatchObject({
      day_start_minute: 420,
      week_start: 0,
      month_start_day: 8,
      year_start_month: 4,
    });
  });

  it('loads an existing window into the edit form and summarizes it', async () => {
    const t = await test.createTracker({
      name: 'Billing',
      month_start_day: 8,
      day_start_minute: 7 * 60,
    });
    renderApp(test, `/trackers/${t.id}/edit`);

    expect(await screen.findByLabelText('Day starts at')).toHaveValue('07:00');
    expect(screen.getByLabelText('Month starts on')).toHaveValue('8');
    // The disclosure summary spells the window out without opening it.
    expect(screen.getByText(/Months from the 8th/)).toBeInTheDocument();
  });

  it("scopes the home card total to the tracker's day window", async () => {
    // Put the day boundary at the minute that just passed, so "today" for
    // this tracker began moments ago while the calendar day began at
    // midnight — the two windows disagree about anything logged earlier.
    const now = new Date();
    const t = await test.createTracker({
      name: 'Water',
      kind: 'number',
      reset_period: 'daily',
      day_start_minute: now.getHours() * 60 + now.getMinutes(),
    });
    await test.core.entries.log(t.id, {
      value: 5,
      occurred_at: toLocalISO(new Date(now.getTime() - 2 * 60_000)),
    });
    await test.core.entries.log(t.id, { value: 2, occurred_at: toLocalISO(now) });

    renderApp(test);

    const card = (await screen.findByText('Water')).closest('.tracker-card')!;
    // Only the entry after the boundary counts; the earlier one closed out
    // with the previous day.
    await waitFor(() =>
      expect(within(card as HTMLElement).getByText('2')).toBeInTheDocument(),
    );
  });
});

describe('entry pagination and search', () => {
  it('shows 10 entries per page, newest first, with a pager', async () => {
    const user = userEvent.setup();
    const t = await test.createTracker({ name: 'Sips', kind: 'number' });
    // 12 entries at distinct instants so newest-first order is unambiguous.
    for (let i = 1; i <= 12; i++) {
      await test.core.entries.log(t.id, {
        value: i,
        occurred_at: `2026-05-${String(i).padStart(2, '0')}T10:00:00.000-07:00`,
      });
    }

    renderApp(test, `/trackers/${t.id}`);
    // The page opens on the current window; the whole timeline is its own tab.
    await user.click(await screen.findByRole('tab', { name: 'All entries' }));

    // Page 1 holds the 10 newest (values 12..3); the 2 oldest wait on page 2.
    expect(await screen.findByText('Page 1 of 2')).toBeInTheDocument();
    const list = () => document.querySelectorAll('.entry-list .entry');
    await waitFor(() => expect(list()).toHaveLength(10));
    const firstPage = [...list()].map((el) => el.querySelector('.entry__value')!.textContent);
    expect(firstPage[0]).toBe('12');
    expect(firstPage).not.toContain('2');

    // "Newer" is disabled on the first page; "Older" moves to the last two.
    expect(screen.getByRole('button', { name: 'Newer' })).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Older' }));
    await waitFor(() => expect(list()).toHaveLength(2));
    expect(screen.getByText('Page 2 of 2')).toBeInTheDocument();
    const lastPage = [...list()].map((el) => el.querySelector('.entry__value')!.textContent);
    expect(lastPage).toEqual(['2', '1']);
    expect(screen.getByRole('button', { name: 'Older' })).toBeDisabled();
  });

  it('filters entries by their linked note text', async () => {
    const user = userEvent.setup();
    const t = await test.createTracker({ name: 'Spend', kind: 'number' });
    for (let i = 1; i <= 11; i++) {
      const entry = await test.core.entries.log(t.id, {
        value: i,
        occurred_at: `2026-05-${String(i).padStart(2, '0')}T10:00:00.000-07:00`,
      });
      if (i === 2) {
        await test.core.notes.create({
          tracker_id: t.id,
          entry_id: entry.id,
          body: 'Groceries at the market',
        });
      }
    }

    renderApp(test, `/trackers/${t.id}`);
    // Searching spans the whole timeline, which is its own tab.
    await user.click(await screen.findByRole('tab', { name: 'All entries' }));
    await screen.findByText('Page 1 of 2');

    // Searching by the note surfaces only its entry — even from page 2.
    await user.type(
      screen.getByRole('searchbox', { name: /search entries by note/i }),
      'groceries',
    );
    const list = () => document.querySelectorAll('.entry-list .entry');
    await waitFor(() => expect(list()).toHaveLength(1));
    expect(list()[0]!.querySelector('.entry__value')!.textContent).toBe('2');
    expect(screen.getByText('Groceries at the market')).toBeInTheDocument();
    // A single page of results needs no pager.
    expect(screen.queryByText(/Page 1 of/)).not.toBeInTheDocument();

    // A query with no matching note shows the empty-search state.
    await user.clear(screen.getByRole('searchbox', { name: /search entries by note/i }));
    await user.type(
      screen.getByRole('searchbox', { name: /search entries by note/i }),
      'zzz',
    );
    expect(await screen.findByText(/No entries match/)).toBeInTheDocument();
  });
});

describe('deleting entries', () => {
  /** 12 entries on May 1..12; the even days carry a "Doordash" note. */
  async function seed() {
    const t = await test.createTracker({ name: 'Spend', kind: 'number' });
    for (let i = 1; i <= 12; i++) {
      const entry = await test.core.entries.log(t.id, {
        value: i,
        occurred_at: `2026-05-${String(i).padStart(2, '0')}T10:00:00.000-07:00`,
      });
      await test.core.notes.create({
        tracker_id: t.id,
        entry_id: entry.id,
        body: i % 2 === 0 ? 'Doordash' : 'Groceries',
      });
    }
    return t;
  }
  const rows = () => document.querySelectorAll('.entry-list .entry');
  const values = () =>
    [...rows()].map((el) => el.querySelector('.entry__value')!.textContent);

  it('keeps the tab, the search and the page after a delete', async () => {
    const user = userEvent.setup();
    const confirmSpy = vi.spyOn(window, 'confirm').mockReturnValue(true);
    try {
      const t = await seed();
      renderApp(test, `/trackers/${t.id}`);
      await user.click(await screen.findByRole('tab', { name: 'All entries' }));
      const search = () => screen.getByRole('searchbox', { name: /search entries by note/i });
      await user.type(search(), 'Doordash');
      await waitFor(() => expect(values()).toEqual(['12', '10', '8', '6', '4', '2']));

      await user.click(within(rows()[0] as HTMLElement).getByRole('button', { name: 'Delete' }));

      // One entry fewer — and nothing else about the view has moved.
      await waitFor(() => expect(values()).toEqual(['10', '8', '6', '4', '2']));
      expect(search()).toHaveValue('Doordash');
      expect(screen.getByRole('tab', { name: 'All entries' })).toHaveAttribute(
        'aria-selected',
        'true',
      );
      expect(await test.core.entries.forTracker(t.id)).toHaveLength(11);

      // Same for the page of an unfiltered list: 11 left, the oldest alone
      // on page 2.
      await user.clear(search());
      await user.click(screen.getByRole('button', { name: 'Older' }));
      await waitFor(() => expect(values()).toEqual(['1']));
      await user.click(within(rows()[0] as HTMLElement).getByRole('button', { name: 'Delete' }));
      // A page left empty by a delete falls back to the last real one.
      await waitFor(() => expect(rows()).toHaveLength(10));
      expect(values()[9]).toBe('2');
    } finally {
      confirmSpy.mockRestore();
    }
  });

  it('bulk-deletes every match of a search, across pages, after one confirm', async () => {
    const user = userEvent.setup();
    const confirmSpy = vi.spyOn(window, 'confirm').mockReturnValue(true);
    try {
      const t = await seed();
      renderApp(test, `/trackers/${t.id}`);
      await user.click(await screen.findByRole('tab', { name: 'All entries' }));
      const search = screen.getByRole('searchbox', { name: /search entries by note/i });
      await user.type(search, 'Groceries');
      await waitFor(() => expect(rows()).toHaveLength(6));

      await user.click(screen.getByRole('button', { name: 'Select' }));
      // Select mode swaps the per-row buttons for checkboxes.
      expect(screen.queryByRole('button', { name: 'Edit' })).not.toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Delete 0' })).toBeDisabled();

      await user.click(screen.getByRole('button', { name: 'Select all 6' }));
      expect(screen.getByText('6 selected')).toBeInTheDocument();
      // Unticking one row takes it out of the batch.
      await user.click(screen.getAllByRole('checkbox')[0]!);
      expect(screen.getByText('5 selected')).toBeInTheDocument();

      await user.click(screen.getByRole('button', { name: 'Delete 5' }));
      expect(confirmSpy).toHaveBeenCalledExactlyOnceWith('Delete 5 entries?');

      // The search still stands; only the unticked match (11) is left in it.
      await waitFor(() => expect(values()).toEqual(['11']));
      expect(search).toHaveValue('Groceries');
      expect(screen.getByRole('button', { name: 'Select' })).toBeInTheDocument();
      const left = await test.core.entries.forTracker(t.id);
      expect(left.map((e) => e.value)).toEqual([2, 4, 6, 8, 10, 11, 12]);
    } finally {
      confirmSpy.mockRestore();
    }
  });

  it('deletes nothing when the confirm is declined, and keeps the selection', async () => {
    const user = userEvent.setup();
    const confirmSpy = vi.spyOn(window, 'confirm').mockReturnValue(false);
    try {
      const t = await seed();
      renderApp(test, `/trackers/${t.id}`);
      await user.click(await screen.findByRole('tab', { name: 'All entries' }));
      await user.click(await screen.findByRole('button', { name: 'Select' }));
      await user.click(screen.getByRole('button', { name: 'Select all 12' }));
      await user.click(screen.getByRole('button', { name: 'Delete 12' }));

      expect(screen.getByText('12 selected')).toBeInTheDocument();
      expect(await test.core.entries.forTracker(t.id)).toHaveLength(12);

      await user.click(screen.getByRole('button', { name: 'Cancel' }));
      expect(screen.getAllByRole('button', { name: 'Edit' })).toHaveLength(10);
    } finally {
      confirmSpy.mockRestore();
    }
  });
});

describe('note editing with history', () => {
  it('edits a note and exposes the previous version in history', async () => {
    const user = userEvent.setup();
    const t = await test.createTracker({ name: 'Mood' });
    await test.core.notes.create({ tracker_id: t.id, body: 'Felt off today.' });

    renderApp(test, `/trackers/${t.id}`);

    expect(await screen.findByText('Felt off today.')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Edit' }));
    const textarea = screen.getByDisplayValue('Felt off today.');
    await user.clear(textarea);
    await user.type(textarea, 'Felt better after a walk.');
    await user.click(screen.getByRole('button', { name: 'Save' }));

    expect(await screen.findByText('Felt better after a walk.')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'History' }));
    expect(await screen.findByText('Felt off today.')).toBeInTheDocument();
  });
});

describe('app version in the header', () => {
  it('renders the running version under the wordmark', async () => {
    renderApp(test);

    // Assert the shape, never the literal: the patch number is the commit
    // count, so it changes with every commit.
    const version = await screen.findByText(/^v\d+\.\d+\.\d+$/);
    expect(version).toBe(document.querySelector('.app__brand-version'));
    expect(version.textContent).toBe(APP_VERSION);

    // It lives inside the brand link, which is also the hidden-mode tap target.
    expect(screen.getByRole('link', { name: /CountRoster/ })).toContainElement(version);
  });
});

describe('developer mark in the header', () => {
  it('renders the credit badge opposite the brand, and never as a link', async () => {
    renderApp(test);

    const mark = await screen.findByRole('button', { name: 'Show the developer badge' });
    expect(mark.querySelector('img')).toHaveAttribute('src', '/dev-badge.png');
    // A credit, not a destination — it must not navigate anywhere.
    expect(mark.closest('a')).toBeNull();
    // Nothing but the mark until it's tapped.
    expect(screen.queryByText('github.com/chinmay28')).toBeNull();
  });

  it('flashes the badge full screen and clears itself after three seconds', async () => {
    const user = userEvent.setup();
    renderApp(test);

    await user.click(await screen.findByRole('button', { name: 'Show the developer badge' }));
    // The full-resolution art, not the header thumbnail.
    const flash = await screen.findByRole('img', { name: /CM Hegday/ });
    expect(flash).toHaveAttribute('src', '/dev-badge-full.png');
    // The handle sits under the badge, and only ever there — the header mark
    // is too small to carry it.
    expect(screen.getByText('github.com/chinmay28')).toBeInTheDocument();

    // It goes away on its own — no dismissal needed. Real timers here: the
    // three seconds are the feature.
    await waitFor(() => expect(document.querySelector('.dev-flash')).toBeNull(), {
      timeout: 5000,
    });
  }, 10000);

  it('lets Escape end the flash early', async () => {
    const user = userEvent.setup();
    renderApp(test);

    await user.click(await screen.findByRole('button', { name: 'Show the developer badge' }));
    expect(document.querySelector('.dev-flash')).not.toBeNull();

    await user.keyboard('{Escape}');
    await waitFor(() => expect(document.querySelector('.dev-flash')).toBeNull());
  });
});
