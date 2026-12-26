import { useEffect, useId, useLayoutEffect, useRef, useState } from 'react';
import type { TrackerField } from '@countroster/core';
import { fitRows, widestAnswers, type FieldAnswers } from '../lib/fields.ts';
import { EntryFieldsInput } from './EntryFieldsInput.tsx';

/** How many rows of answers the quick screen shows before folding the rest. */
const MAX_ROWS = 2;

interface QuickFieldsProps {
  fields: readonly TrackerField[];
  answers: FieldAnswers;
  onChange: (next: FieldAnswers) => void;
  disabled?: boolean;
  /** Tint for an answered chip — see EntryFieldsInput. */
  accent?: string;
}

/**
 * The quick-log screen's answers: at most two rows of them, then a "More"
 * button whose menu floats the rest over the control.
 *
 * The screen has one job — keep the log control under the thumb — and a
 * tracker with a dozen Yes/No fields would otherwise push it off the bottom a
 * row at a time. The fields that stay are the first ones in the tracker's own
 * order, so what's one tap away is whatever the user put first.
 *
 * Which fields fit is the browser's to say, since chips size to their text:
 * every field is laid out once, unseen, and the rows it wraps into decide the
 * cut (`fitRows`). That pass draws each Yes/No chip ticked — its widest state
 * — so answering a chip later can never push a neighbor onto a third row.
 */
export function QuickFields({ fields, answers, onChange, disabled, accent }: QuickFieldsProps) {
  const wrap = useRef<HTMLDivElement>(null);
  const more = useRef<HTMLDivElement>(null);
  const menuId = useId();
  // How many leading fields fit, and the fields and width that was measured
  // for. A different field list is unmeasured until the next layout pass.
  const fieldKey = fields.map((f) => `${f.id}:${f.name}`).join('|');
  const [fit, setFit] = useState<{ key: string; count: number } | null>(null);
  const [open, setOpen] = useState(false);
  const measuredWidth = useRef(0);

  const count = fit && fit.key === fieldKey ? fit.count : null;
  const measuring = count === null;

  // Runs before paint, so the measuring layout is never on screen.
  useLayoutEffect(() => {
    if (!measuring) return;
    const row = wrap.current?.querySelector('.entry-fields');
    const tops = row ? Array.from(row.children, (c) => (c as HTMLElement).offsetTop) : [];
    measuredWidth.current = wrap.current?.clientWidth ?? 0;
    setFit({ key: fieldKey, count: fitRows(tops, MAX_ROWS) });
  }, [measuring, fieldKey]);

  // A different width wraps differently (rotation, a resized window), and so
  // does the web font landing after the first paint.
  useEffect(() => {
    const el = wrap.current;
    const remeasure = () => setFit(null);
    let alive = true;
    void document.fonts?.ready.then(() => alive && remeasure());
    if (!el || typeof ResizeObserver === 'undefined') {
      return () => {
        alive = false;
      };
    }
    const ro = new ResizeObserver(() => {
      if (el.clientWidth !== measuredWidth.current) remeasure();
    });
    ro.observe(el);
    return () => {
      alive = false;
      ro.disconnect();
    };
  }, []);

  // The menu floats over the control, so a tap anywhere else puts it away —
  // without swallowing that tap: it may well be the keypad's first digit.
  useEffect(() => {
    if (!open) return;
    const onPointerDown = (e: PointerEvent) => {
      if (!more.current?.contains(e.target as Node)) setOpen(false);
    };
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setOpen(false);
    };
    document.addEventListener('pointerdown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('pointerdown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [open]);

  if (measuring) {
    return (
      <div className="quick__fields" ref={wrap} aria-hidden="true">
        <EntryFieldsInput
          fields={fields}
          answers={widestAnswers(fields)}
          onChange={() => {}}
          disabled
          compact
        />
      </div>
    );
  }

  const shown = fields.slice(0, count);
  const rest = fields.slice(count);
  // What the closed menu is holding: without it, an answer given in there
  // would ride along on the next entry unseen.
  const answered = rest.filter((f) => {
    const answer = answers[f.id];
    return answer != null && answer !== '';
  }).length;
  const shared = { answers, onChange, compact: true, ...(accent ? { accent } : {}) };

  return (
    <div className="quick__fields" ref={wrap}>
      <EntryFieldsInput fields={shown} disabled={disabled ?? false} {...shared} />
      {rest.length > 0 && (
        <div className="quick__more" ref={more}>
          <button
            type="button"
            className={`pill quick__more-toggle${answered > 0 ? ' quick__more-toggle--set' : ''}`}
            aria-haspopup="true"
            aria-expanded={open}
            aria-controls={open ? menuId : undefined}
            onClick={() => setOpen((was) => !was)}
          >
            More
            {answered > 0 && <span className="quick__more-count">{answered}</span>}
            <span aria-hidden="true">{open ? '▴' : '▾'}</span>
          </button>
          {open && (
            <div className="quick__more-menu" id={menuId} role="group" aria-label="More details">
              <EntryFieldsInput fields={rest} disabled={disabled ?? false} {...shared} />
            </div>
          )}
        </div>
      )}
    </div>
  );
}
