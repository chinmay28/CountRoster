/**
 * Migration 012 — the Cashbacks server to import card transactions from.
 *
 * Its address and its API token, entered on the Settings page so that an
 * import is a range of days and a button.
 *
 * A single row, fixed at id 1. Like the cloud backup tables, this one is
 * deliberately **not** part of the backup bundle (see backup/tables.ts) — the
 * token is a credential, and an export must not carry one.
 */
export const M012_CASHBACKS_SETTINGS = {
  version: 12,
  name: '012_cashbacks_settings',
  up: /* sql */ `
    CREATE TABLE IF NOT EXISTS cashbacks_settings (
      id         INTEGER PRIMARY KEY CHECK (id = 1),
      url        TEXT NOT NULL,
      token      TEXT NOT NULL,
      updated_at TEXT
    );
  `,
} as const;
