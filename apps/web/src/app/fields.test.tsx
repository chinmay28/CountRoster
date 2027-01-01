import { describe, it, expect, beforeEach } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { CoreValueProvider } from './CoreContext.tsx';
import { AppLayout } from './AppLayout.tsx';
import { HomePage } from '../pages/HomePage.tsx';
import { TrackerDetailPage } from '../pages/TrackerDetailPage.tsx';
import { TrackerFormPage } from '../pages/TrackerFormPage.tsx';
import { QuickLogPage } from '../pages/QuickLogPage.tsx';
import { centerFontSize } from '../components/FieldBreakdownSection.tsx';
import { makeTestCore, type TestCore } from '../test/makeTestCore.ts';

function renderApp(test: TestCore, initialPath = '/') {
  const router = createMemoryRouter(
    [
      { path: '/trackers/:id/quick', element: <QuickLogPage /> },
      {
        path: '/',
        element: <AppLayout />,
        children: [
          { index: true, element: <HomePage /> },
          { path: 'trackers/new', element: <TrackerFormPage /> },
          { path: 'trackers/:id', element: <TrackerDetailPage /> },
          { path: 'trackers/:id/edit', element: <TrackerFormPage /> },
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

/** The tracker custom fields were added for: volume, plus how and what after. */
async function feedingTracker(test: TestCore) {
  const tracker = await test.createTracker({ name: 'Milk', kind: 'number', unit: 'ml' });
  const fields = await test.core.fields.replace(tracker.id, [
    {
      name: 'Feed type',
      kind: 'choice',
      options: [{ label: 'Bottle' }, { label: 'Formula' }, { label: 'Breast' }],
    },
    { name: 'Wet diaper', kind: 'flag' },
  ]);
  return { tracker, feedType: fields[0]!, wetDiaper: fields[1]! };
}

describe('tracker form — extra details', () => {
  it('creates a tracker with a choice field and its options', async () => {
    const user = userEvent.setup();
    renderApp(test, '/trackers/new');

    await user.type(await screen.findByLabelText('Name'), 'Milk');
    await user.click(screen.getByRole('button', { name: 'Add field' }));
    await user.type(screen.getByLabelText('Field name'), 'Feed type');
    await user.type(screen.getByLabelText('Option label'), 'Bottle');
    await user.click(screen.getByRole('button', { name: 'Add option' }));
    const labels = screen.getAllByLabelText('Option label');
    await user.type(labels[1]!, 'Breast');
    await user.click(screen.getByRole('button', { name: 'Create tracker' }));

    await waitFor(async () => {
      const [tracker] = await test.core.trackers.list();
      expect(tracker).toBeDefined();
      const fields = await test.core.fields.list(tracker!.id);
      expect(fields).toHaveLength(1);
      expect(fields[0]!.name).toBe('Feed type');
      expect(fields[0]!.options.map((o) => o.label)).toEqual(['Bottle', 'Breast']);
    });
  });

  it('renaming a field keeps the answers already filed against it', async () => {
    const user = userEvent.setup();
    const { tracker, feedType } = await feedingTracker(test);
    await test.core.entries.log(tracker.id, {
      value: 120,
      fields: { [feedType.id]: feedType.options[0]!.id },
    });

    renderApp(test, `/trackers/${tracker.id}/edit`);

    const nameInput = await screen.findByDisplayValue('Feed type');
    await user.clear(nameInput);
    await user.type(nameInput, 'How fed');
    await user.click(screen.getByRole('button', { name: 'Save changes' }));

    await waitFor(async () => {
      const fields = await test.core.fields.list(tracker.id);
      expect(fields[0]!.name).toBe('How fed');
      // Same row, so the entry still points at the option it was logged with.
      expect(fields[0]!.id).toBe(feedType.id);
    });
    const entries = await test.core.entries.forTracker(tracker.id);
    expect(entries[0]!.fields[0]!.option_id).toBe(feedType.options[0]!.id);
  });

  it('refuses to save a choice field with no options', async () => {
    const user = userEvent.setup();
    renderApp(test, '/trackers/new');

    await user.type(await screen.findByLabelText('Name'), 'Milk');
    await user.click(screen.getByRole('button', { name: 'Add field' }));
    await user.type(screen.getByLabelText('Field name'), 'Feed type');
    await user.click(screen.getByRole('button', { name: 'Create tracker' }));

    expect(await screen.findByText(/needs at least one option/i)).toBeInTheDocument();
  });
});

describe('logging with custom fields', () => {
  it('records the chosen answers on the detail page and shows them on the entry', async () => {
    const user = userEvent.setup();
    const { tracker, feedType, wetDiaper } = await feedingTracker(test);
    renderApp(test, `/trackers/${tracker.id}`);

    const form = await screen.findByRole('tabpanel', { name: 'Log an entry' });
    await user.type(within(form).getByLabelText('Value'), '120');
    await user.click(within(form).getByRole('button', { name: 'Bottle' }));
    // The flag's Yes/No sit in their own group, so scope the lookup to it.
    const diaperGroup = within(form).getByRole('group', { name: 'Wet diaper' });
    await user.click(within(diaperGroup).getByRole('button', { name: 'Yes' }));
    await user.click(within(form).getByRole('button', { name: 'Log entry' }));

    await waitFor(async () => {
      const entries = await test.core.entries.forTracker(tracker.id);
      expect(entries).toHaveLength(1);
      expect(entries[0]!.value).toBe(120);
      expect(entries[0]!.fields).toHaveLength(2);
      expect(entries[0]!.fields[0]!.option_id).toBe(feedType.options[0]!.id);
      expect(entries[0]!.fields[1]!.number_value).toBe(1);
    });

    // The entry row reads back the answers as chips. The page opens on the
    // current window's table, so switch to the timeline this test is about.
    // Scoped to the row — "Bottle" is also the label of the pill that logged it.
    await user.click(screen.getByRole('tab', { name: 'All entries' }));
    const row = (await screen.findByText('✓ Wet diaper')).closest('.entry') as HTMLElement;
    expect(within(row).getByText('Bottle')).toBeInTheDocument();
    expect(wetDiaper.kind).toBe('flag');
  });

  it('logs an entry that answers nothing, and lets an answer be cleared again', async () => {
    const user = userEvent.setup();
    const { tracker, feedType } = await feedingTracker(test);
    renderApp(test, `/trackers/${tracker.id}`);

    // No field touched: the form logs exactly as it did before fields existed.
    const form = await screen.findByRole('tabpanel', { name: 'Log an entry' });
    await user.type(within(form).getByLabelText('Value'), '120');
    await user.click(within(form).getByRole('button', { name: 'Log entry' }));

    await waitFor(async () => {
      const entries = await test.core.entries.forTracker(tracker.id);
      expect(entries).toHaveLength(1);
      expect(entries[0]!.fields).toEqual([]);
    });

    // Tapping a selected pill a second time takes the answer back off.
    const pill = within(
      await screen.findByRole('tabpanel', { name: 'Log an entry' }),
    ).getByRole('button', { name: 'Bottle' });
    await user.click(pill);
    expect(pill).toHaveAttribute('aria-pressed', 'true');
    await user.click(pill);
    expect(pill).toHaveAttribute('aria-pressed', 'false');

    await user.click(screen.getByRole('button', { name: 'Log entry' }));
    await waitFor(async () => {
      const entries = await test.core.entries.forTracker(tracker.id);
      expect(entries).toHaveLength(2);
      expect(entries[1]!.fields).toEqual([]);
    });
    expect(feedType.kind).toBe('choice');
  });

  it('carries the answers through a quick-log tap, then clears them', async () => {
    const user = userEvent.setup();
    const { tracker, feedType } = await feedingTracker(test);
    renderApp(test, `/trackers/${tracker.id}/quick`);

    await user.click(await screen.findByRole('button', { name: 'Breast' }));
    // A `number` tracker gets the keypad; type the volume on it.
    for (const digit of ['5', '0']) {
      await user.click(within(screen.getByRole('group', { name: 'Number keypad' })).getByRole('button', { name: digit }));
    }
    await user.click(screen.getByRole('button', { name: 'Log entry' }));

    await waitFor(async () => {
      const entries = await test.core.entries.forTracker(tracker.id);
      expect(entries).toHaveLength(1);
      expect(entries[0]!.fields[0]!.option_id).toBe(feedType.options[2]!.id);
    });

    // A sticky answer would silently attach itself to the next feed.
    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Breast' })).toHaveAttribute(
        'aria-pressed',
        'false',
      );
    });
  });

  /**
   * The quick screen folds a Yes/No field into one chip so the keypad and the
   * log button still fit under it. Three taps have to reach all three answers
   * — including back to blank, since no field is ever mandatory.
   */
  it('cycles a yes/no field through its three answers on the quick screen', async () => {
    const user = userEvent.setup();
    const { tracker, wetDiaper } = await feedingTracker(test);
    renderApp(test, `/trackers/${tracker.id}/quick`);

    const chip = () => screen.getByRole('button', { name: /^Wet diaper:/ });
    expect(await screen.findByRole('button', { name: 'Wet diaper: not answered' }))
      .toBeInTheDocument();

    await user.click(chip());
    expect(chip()).toHaveAccessibleName('Wet diaper: yes');
    await user.click(chip());
    expect(chip()).toHaveAccessibleName('Wet diaper: no');
    await user.click(chip());
    expect(chip()).toHaveAccessibleName('Wet diaper: not answered');

    // Land on "no" and log it: a blank field and a "no" are different answers,
    // and the one that reached the entry has to be the one on the chip.
    await user.click(chip());
    await user.click(chip());
    const keypad = screen.getByRole('group', { name: 'Number keypad' });
    await user.click(within(keypad).getByRole('button', { name: '5' }));
    await user.click(screen.getByRole('button', { name: 'Log entry' }));

    await waitFor(async () => {
      const entries = await test.core.entries.forTracker(tracker.id);
      expect(entries).toHaveLength(1);
      expect(entries[0]!.fields).toHaveLength(1);
      expect(entries[0]!.fields[0]!.field_id).toBe(wetDiaper.id);
      expect(entries[0]!.fields[0]!.number_value).toBe(0);
    });
    // And the chip resets, so "no" can't ride along on the next feed.
    await waitFor(() => expect(chip()).toHaveAccessibleName('Wet diaper: not answered'));
  });

  /**
   * A tracker with many Yes/No fields (a card per purchase, say) folds them
   * into one group of chips on the detail form instead of a Yes and a No pill
   * under every name.
   */
  it('folds many yes/no fields into one group of chips on the detail form', async () => {
    const user = userEvent.setup();
    const tracker = await test.createTracker({ name: 'Spend', kind: 'number' });
    const cards = await test.core.fields.replace(
      tracker.id,
      ['Amex', 'Bilt', 'Discover', 'Robinhood'].map((name) => ({ name, kind: 'flag' as const })),
    );
    renderApp(test, `/trackers/${tracker.id}`);

    const form = await screen.findByRole('tabpanel', { name: 'Log an entry' });
    const group = within(form).getByRole('group', { name: 'Yes / No details' });
    expect(within(group).getAllByRole('button')).toHaveLength(4);
    expect(within(form).queryByRole('button', { name: 'Yes' })).not.toBeInTheDocument();

    await user.click(within(group).getByRole('button', { name: 'Bilt: not answered' }));
    expect(within(group).getByRole('button', { name: 'Bilt: yes' })).toBeInTheDocument();
    expect(group).toHaveTextContent('1 answered');
    await user.click(within(form).getByRole('button', { name: 'Log entry' }));

    await waitFor(async () => {
      const entries = await test.core.entries.forTracker(tracker.id);
      expect(entries).toHaveLength(1);
      expect(entries[0]!.fields).toHaveLength(1);
      expect(entries[0]!.fields[0]!.field_id).toBe(cards[1]!.id);
      expect(entries[0]!.fields[0]!.number_value).toBe(1);
    });
  });

  it('edits an entry answer in place', async () => {
    const user = userEvent.setup();
    const { tracker, feedType } = await feedingTracker(test);
    await test.core.entries.log(tracker.id, {
      value: 120,
      fields: { [feedType.id]: feedType.options[0]!.id },
    });
    renderApp(test, `/trackers/${tracker.id}`);

    // Editing an entry lives on the timeline tab.
    await user.click(await screen.findByRole('tab', { name: 'All entries' }));
    await user.click(await screen.findByRole('button', { name: 'Edit' }));
    // Both the log form and the row's edit form show the field, so scope to
    // the row being edited.
    const editing = document.querySelector('.entry--editing') as HTMLElement;
    const group = within(editing).getByRole('group', { name: 'Feed type' });
    await user.click(within(group).getByRole('button', { name: 'Formula' }));
    await user.click(within(editing).getByRole('button', { name: 'Save' }));

    await waitFor(async () => {
      const entries = await test.core.entries.forTracker(tracker.id);
      expect(entries[0]!.fields[0]!.option_id).toBe(feedType.options[1]!.id);
    });
  });
});

describe('breakdown card', () => {
  it('splits the total across a field, listing empty options and blanks', async () => {
    const { tracker, feedType } = await feedingTracker(test);
    const [bottle, , breast] = feedType.options;
    await test.core.entries.log(tracker.id, { value: 120, fields: { [feedType.id]: bottle!.id } });
    await test.core.entries.log(tracker.id, { value: 80, fields: { [feedType.id]: bottle!.id } });
    await test.core.entries.log(tracker.id, { value: 50, fields: { [feedType.id]: breast!.id } });
    await test.core.entries.log(tracker.id, { value: 30 });

    renderApp(test, `/trackers/${tracker.id}`);

    const card = (await screen.findByText('Breakdown')).closest('section')!;
    const rows = within(card).getAllByRole('listitem').map((li) => li.textContent);
    expect(rows[0]).toContain('Bottle');
    expect(rows[0]).toContain('200');
    expect(rows[0]).toContain('2 entries');
    // An option nothing was logged against still holds its place in the legend.
    expect(rows[1]).toContain('Formula');
    expect(rows[1]).toContain('0 entries');
    expect(rows[2]).toContain('Breast');
    // Unanswered entries are their own bucket, not folded into an answer.
    expect(rows[3]).toContain('Not set');
    expect(rows[3]).toContain('1 entry');
  });

  it('reads several yes/no fields as categories, uncategorized by default', async () => {
    const user = userEvent.setup();
    const tracker = await test.createTracker({ name: 'Cashback', kind: 'number', unit: 'USD' });
    const [amex, bofa] = await test.core.fields.replace(tracker.id, [
      { name: 'Amex', kind: 'flag' },
      { name: 'BofA', kind: 'flag' },
      { name: 'Venture', kind: 'flag' },
    ]);
    await test.core.entries.log(tracker.id, { value: 20, fields: { [amex!.id]: true } });
    await test.core.entries.log(tracker.id, { value: 30, fields: { [bofa!.id]: true } });
    await test.core.entries.log(tracker.id, { value: 50 });

    renderApp(test, `/trackers/${tracker.id}`);

    const card = (await screen.findByText('Breakdown')).closest('section')!;
    // Categories is the default view, ahead of any single field's own split.
    expect(within(card).getByLabelText('Breakdown field')).toHaveValue('categories');
    await within(card).findByText('Uncategorized');
    const rows = within(card).getAllByRole('listitem').map((li) => li.textContent);
    // Largest first, uncategorized last, and nothing for the unused category.
    expect(rows).toHaveLength(3);
    expect(rows[0]).toContain('BofA');
    expect(rows[0]).toContain('30%');
    expect(rows[1]).toContain('Amex');
    expect(rows[1]).toContain('20%');
    expect(rows[2]).toContain('Uncategorized');
    expect(rows[2]).toContain('50%');
    expect(within(card).getByRole('img')).toHaveAccessibleName(
      'Cashback by category (all time): BofA 30%, Amex 20%, Uncategorized 50%',
    );

    // One field's own Yes / No split is still a pick away.
    await user.selectOptions(within(card).getByLabelText('Breakdown field'), amex!.id);
    await within(card).findByText('Not set');
    expect(within(card).getByText('Yes').closest('li')!.textContent).toContain('1 entry');
  });

  it('shows a category that nets negative as a negative share of the total', async () => {
    const tracker = await test.createTracker({ name: 'Spending', kind: 'number', unit: '$' });
    const [food, travel] = await test.core.fields.replace(tracker.id, [
      { name: 'Food', kind: 'flag' },
      { name: 'Travel', kind: 'flag' },
    ]);
    await test.core.entries.log(tracker.id, { value: 150, fields: { [food!.id]: true } });
    await test.core.entries.log(tracker.id, { value: -50, fields: { [travel!.id]: true } });

    renderApp(test, `/trackers/${tracker.id}`);

    const card = (await screen.findByText('Breakdown')).closest('section')!;
    const rows = (await within(card).findAllByRole('listitem')).map((li) => li.textContent);
    // Shares of the $100 net: 150% and -50%, which together are the whole.
    expect(rows[0]).toContain('Food');
    expect(rows[0]).toContain('150%');
    expect(rows[1]).toContain('Travel');
    expect(rows[1]).toContain('-50%');
  });

  it.each([
    { net: 'zero', refund: -20, total: 'Net total $0' },
    { net: 'negative', refund: -50, total: 'Net total -$30' },
  ])('keeps the entries in sight when they net to a $net total', async ({ refund, total }) => {
    const user = userEvent.setup();
    const tracker = await test.createTracker({ name: 'Spending', kind: 'number', unit: '$' });
    const [food, travel] = await test.core.fields.replace(tracker.id, [
      { name: 'Food', kind: 'flag' },
      { name: 'Travel', kind: 'flag' },
    ]);
    await test.core.entries.log(tracker.id, { value: 20, fields: { [food!.id]: true } });
    await test.core.entries.log(tracker.id, { value: refund, fields: { [travel!.id]: true } });

    renderApp(test, `/trackers/${tracker.id}`);

    const card = (await screen.findByText('Breakdown')).closest('section')!;
    await within(card).findByText('Travel', { selector: '.breakdown__name' });
    const rows = within(card).getAllByRole('listitem').map((li) => li.textContent);
    expect(rows).toHaveLength(2);
    expect(rows[0]).toMatch(/^Food.*20.* · 1 entry$/);
    expect(rows[1]).toMatch(new RegExp(`^Travel.*${-refund}.* · 1 entry$`));
    // No whole to take a share of: no pie, no percentages, and the net says why.
    expect(within(card).queryByRole('img')).toBeNull();
    expect(card).not.toHaveTextContent('%');
    expect(card).toHaveTextContent(total);
    expect(card).not.toHaveTextContent('Nothing logged');

    // A single field's own split follows the same rule.
    await user.selectOptions(within(card).getByLabelText('Breakdown field'), food!.id);
    await within(card).findByText('Not set');
    expect(within(card).getByText('Yes').closest('li')!).toHaveTextContent('1 entry');
  });

  it('says nothing was logged only when nothing was', async () => {
    const { tracker } = await feedingTracker(test);
    renderApp(test, `/trackers/${tracker.id}`);
    const card = (await screen.findByText('Breakdown')).closest('section')!;
    expect(card).toHaveTextContent('Nothing logged yet.');
    expect(within(card).queryByRole('listitem')).toBeNull();
  });

  it('shows the total to the cent, set smaller rather than cut short', async () => {
    const tracker = await test.createTracker({ name: 'Cashback', kind: 'number', unit: '$' });
    const [amex] = await test.core.fields.replace(tracker.id, [
      { name: 'Amex', kind: 'flag' },
      { name: 'BofA', kind: 'flag' },
    ]);
    await test.core.entries.log(tracker.id, { value: 186.75, fields: { [amex!.id]: true } });
    await test.core.entries.log(tracker.id, { value: 14341.33 });

    renderApp(test, `/trackers/${tracker.id}`);

    const card = (await screen.findByText('Breakdown')).closest('section')!;
    await within(card).findByText('Uncategorized');
    expect(within(card).getByText('$14,528.08')).toBeInTheDocument();

    // A short figure keeps the stylesheet's size; a long one shrinks to fit.
    expect(centerFontSize('$950')).toBe(18);
    expect(centerFontSize('$14,528.08')).toBeLessThan(18);
    expect(centerFontSize('$14,528.08') * 0.6 * '$14,528.08'.length).toBeLessThanOrEqual(88);
  });

  it('stays hidden for a tracker with no fields', async () => {
    const tracker = await test.createTracker({ name: 'Water', kind: 'count' });
    await test.core.entries.log(tracker.id, { value: 1 });
    renderApp(test, `/trackers/${tracker.id}`);

    await screen.findByRole('heading', { name: 'Water' });
    expect(screen.queryByText('Breakdown')).not.toBeInTheDocument();
  });
});
