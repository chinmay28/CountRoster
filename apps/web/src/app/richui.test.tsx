import { describe, it, expect, beforeEach } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { CoreValueProvider } from './CoreContext.tsx';
import { AppLayout } from './AppLayout.tsx';
import { HomePage } from '../pages/HomePage.tsx';
import { TrackerDetailPage } from '../pages/TrackerDetailPage.tsx';
import { GroupsPage } from '../pages/GroupsPage.tsx';
import { NotFoundPage } from '../pages/NotFoundPage.tsx';
import { makeTestCore, type TestCore } from '../test/makeTestCore.ts';
import { lastNBuckets } from '../lib/range.ts';
import { toLocalISO } from '@countroster/core';

function renderApp(test: TestCore, initialPath = '/') {
  const router = createMemoryRouter(
    [
      {
        path: '/',
        element: <AppLayout />,
        children: [
          { index: true, element: <HomePage /> },
          { path: 'trackers/:id', element: <TrackerDetailPage /> },
          { path: 'groups', element: <GroupsPage /> },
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

describe('stats panel', () => {
  it('shows a streak and renders chart bars after logging', async () => {
    const t = await test.createTracker({ name: 'Water', kind: 'number' });
    await test.core.entries.log(t.id, { value: 4 });

    renderApp(test, `/trackers/${t.id}`);

    // Streak card reflects today's log.
    expect(await screen.findByText(/day streak/i)).toBeInTheDocument();
    // The bucket chart renders (role="img") rather than the empty-state text.
    const chart = await screen.findByRole('img', { name: /water totals by day/i });
    expect(chart).toBeInTheDocument();
  });

  it('orders the Month trend chart chronologically, not by data order', async () => {
    const t = await test.createTracker({ name: 'Sleep', kind: 'number' });
    // Logged newest-first, spanning the whole page (and so a year boundary,
    // where alphabetical or data order would show).
    const now = new Date();
    for (const monthsAgo of [0, 5, 11]) {
      await test.core.entries.log(t.id, {
        value: 7,
        occurred_at: toLocalISO(new Date(now.getFullYear(), now.getMonth() - monthsAgo, 15, 12)),
      });
    }

    // The expected x-axis labels are the core's chronological month buckets,
    // formatted the way the chart formats them. Computing them here (rather than
    // hardcoding month names) keeps the test correct whatever day it runs.
    const range = lastNBuckets('month', 12, t);
    const buckets = await test.core.stats.bucket(t.id, range, 'month');
    const expected = buckets.map((b) =>
      new Date(b.start).toLocaleDateString(undefined, { month: 'short' }),
    );
    expect(expected).toHaveLength(12);

    const { container } = renderApp(test, `/trackers/${t.id}`);

    // Switch the Trends panel to the Month period.
    await userEvent.click(await screen.findByRole('button', { name: 'Month' }));

    const chart = await screen.findByRole('img', { name: /sleep totals by month/i });
    await waitFor(() => {
      const labels = [
        ...chart.querySelectorAll('g[aria-label="x-axis tick label"] text'),
      ].map((n) => n.textContent ?? '');
      expect(labels).toEqual(expected);
    });
  });

  it('shows up to a year of months and pages back through older history', async () => {
    const user = userEvent.setup();
    const t = await test.createTracker({ name: 'Spend', kind: 'number' });
    const now = new Date();
    const midMonth = (monthsAgo: number) =>
      toLocalISO(new Date(now.getFullYear(), now.getMonth() - monthsAgo, 15, 12));
    // 14 months of history: the first page holds 12, the second the other 2.
    for (let m = 0; m <= 13; m++) {
      await test.core.entries.log(t.id, { value: m + 1, occurred_at: midMonth(m) });
    }
    renderApp(test, `/trackers/${t.id}`);
    await user.click(await screen.findByRole('button', { name: 'Month' }));

    const bars = async (n: number) => {
      await waitFor(async () => {
        const chart = await screen.findByRole('img', { name: /spend totals by month/i });
        expect(chart.querySelectorAll('g[aria-label="bar"] rect')).toHaveLength(n);
      });
    };
    await bars(12);
    const earlier = () => screen.getByRole('button', { name: 'Earlier months' });
    const later = () => screen.getByRole('button', { name: 'Later months' });
    expect(later()).toBeDisabled();

    // The older page starts where the data does — two bars, not twelve.
    await user.click(earlier());
    await bars(2);
    expect(earlier()).toBeDisabled();
    expect(screen.getByText(/mean per month/).textContent).toContain('range 13–14');

    await user.click(later());
    await bars(12);

    // Switching period starts again from the present.
    await user.click(earlier());
    await bars(2);
    await user.click(screen.getByRole('button', { name: 'Year' }));
    const years = await screen.findByRole('img', { name: /spend totals by year/i });
    // Two calendar years of data at most, all on the present page — so there
    // are bars, and nowhere to page to.
    await waitFor(() =>
      expect(years.querySelectorAll('g[aria-label="bar"] rect').length).toBeGreaterThan(0),
    );
    expect(screen.queryByRole('button', { name: 'Later years' })).not.toBeInTheDocument();
  });

  it('offers no paging when all of the history fits on one page', async () => {
    const t = await test.createTracker({ name: 'Water', kind: 'number' });
    await test.core.entries.log(t.id, { value: 4 });
    renderApp(test, `/trackers/${t.id}`);
    await screen.findByRole('img', { name: /water totals by day/i });
    expect(screen.queryByRole('button', { name: 'Earlier days' })).not.toBeInTheDocument();
  });

  it('repurposes the streak box for mean/median/range on coarser periods', async () => {
    const t = await test.createTracker({ name: 'Water', kind: 'number' });
    // Three months with one entry each (mid-month, well inside the bucket).
    // Relative to today: the Month view shows the last twelve months of the real
    // clock, so fixed dates would age out of it.
    const now = new Date();
    const midMonth = (monthsAgo: number) =>
      toLocalISO(new Date(now.getFullYear(), now.getMonth() - monthsAgo, 15, 12));
    await test.core.entries.log(t.id, { value: 10, occurred_at: midMonth(1) });
    await test.core.entries.log(t.id, { value: 20, occurred_at: midMonth(2) });
    await test.core.entries.log(t.id, { value: 30, occurred_at: midMonth(3) });

    renderApp(test, `/trackers/${t.id}`);

    // Default (Day) period shows the streak.
    expect(await screen.findByText(/day streak/i)).toBeInTheDocument();

    // Switching to Month replaces the streak with mean/median/range:
    // values [10, 20, 30] → mean 20, median 20, range 10–30.
    await userEvent.click(await screen.findByRole('button', { name: 'Month' }));
    expect(await screen.findByText(/mean per month/i)).toBeInTheDocument();
    expect(screen.getByText(/median 20/i)).toBeInTheDocument();
    expect(screen.getByText(/range 10.30/i)).toBeInTheDocument();
    expect(screen.queryByText(/day streak/i)).not.toBeInTheDocument();
  });

  it('shows target progress when the tracker has a target', async () => {
    const t = await test.createTracker({
      name: 'Steps',
      kind: 'number',
      target: 10,
      reset_period: 'daily',
    });
    await test.core.entries.log(t.id, { value: 5 });

    renderApp(test, `/trackers/${t.id}`);
    expect(await screen.findByText(/this period · 50%/i)).toBeInTheDocument();
  });
});

describe('groups', () => {
  it('creates a group and adds a tracker to it', async () => {
    const user = userEvent.setup();
    await test.createTracker({ name: 'Pushups' });

    renderApp(test, '/groups');

    await user.type(await screen.findByLabelText('Group name'), 'Fitness');
    await user.click(screen.getByRole('button', { name: /add group/i }));

    // Group heading appears.
    expect(await screen.findByRole('heading', { name: 'Fitness' })).toBeInTheDocument();

    // Add the tracker via the group's select.
    const select = await screen.findByLabelText(/add tracker to fitness/i);
    await user.selectOptions(select, screen.getByRole('option', { name: 'Pushups' }));
    const card = (select.closest('.group-card') as HTMLElement) ?? document.body;
    await user.click(within(card).getByRole('button', { name: 'Add' }));

    await waitFor(() =>
      expect(within(card).getByText('Pushups')).toBeInTheDocument(),
    );

    const groups = await test.core.groups.list();
    const members = await test.core.groups.trackersIn(groups[0]!.id);
    expect(members.map((m) => m.name)).toEqual(['Pushups']);
  });

  it('shows grouped trackers under their heading on home', async () => {
    const t = await test.createTracker({ name: 'Reading' });
    const g = await test.core.groups.create({ name: 'Habits', sort_order: 0 });
    await test.core.groups.addTracker(g.id, t.id);

    renderApp(test, '/');
    expect(await screen.findByText('Habits')).toBeInTheDocument();
    expect(await screen.findByText('Reading')).toBeInTheDocument();
  });
});

