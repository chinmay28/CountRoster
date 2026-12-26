// Composition root
export { createApp, type CountRosterCore, type CreateAppOptions } from './createApp.js';

// Storage contract (platform shells implement this)
export type { Storage, SqlParam } from './storage/adapter.js';

// Time (so platforms can supply their own clock if needed)
export { systemClock, fixedClock, toLocalISO, type Clock } from './time.js';

// Schema types
export type {
  Tracker,
  TrackerKind,
  TrackerOption,
  TrackerLink,
  TrackerField,
  TrackerFieldKind,
  TrackerFieldOption,
  EntryFieldValue,
  ResetPeriod,
  WeekStart,
  Entry,
  Note,
  NoteEdit,
  TrackerGroup,
  CardTransaction,
  CategoryRule,
  TransactionStatus,
} from './schema/tables.js';

// Input shapes
export {
  trackerInputSchema,
  trackerPatchSchema,
  trackerLinkInputSchema,
  trackerFieldKindSchema,
  trackerFieldOptionInputSchema,
  trackerFieldInputSchema,
  trackerFieldsInputSchema,
  entryFieldAnswersSchema,
  entryLogInputSchema,
  entryLogManyItemSchema,
  entryLogManyInputSchema,
  entryDeleteManyInputSchema,
  entryPatchSchema,
  noteInputSchema,
  notePatchSchema,
  groupInputSchema,
  groupPatchSchema,
  transactionImportItemSchema,
  transactionImportSchema,
  transactionPatchSchema,
  transactionConfirmSchema,
  type TrackerInput,
  type TrackerPatch,
  type TrackerLinkInput,
  type TrackerFieldOptionInput,
  type TrackerFieldInput,
  type TrackerFieldsInput,
  type EntryFieldAnswers,
  type EntryLogInput,
  type EntryLogManyItem,
  type EntryLogManyInput,
  type EntryDeleteManyInput,
  type EntryPatch,
  type NoteInput,
  type NotePatch,
  type GroupInput,
  type GroupPatch,
  type TransactionImportItem,
  type TransactionImportInput,
  type TransactionPatch,
  type TransactionConfirmInput,
} from './schema/validators.js';

// The secondary-unit spec (shared with the client, which renders it)
export {
  parseSecondaryUnit,
  isSecondaryUnit,
  MAX_SECONDARY_UNIT_LENGTH,
  MAX_SECONDARY_UNIT_PARTS,
  type SecondaryUnitPart,
} from './schema/units.js';

// Services
export {
  type TrackerService,
  TrackerNotFoundError,
  TrackerInUseError,
} from './domain/trackers.js';
export { DerivedTrackerError } from './domain/derived.js';
export {
  type FieldService,
  FieldNotFoundError,
  FieldValueError,
  MAX_FIELD_TEXT_LENGTH,
} from './domain/fields.js';
export {
  type EntryService,
  type TimeRange,
  EntryNotFoundError,
} from './domain/entries.js';
export {
  type NoteService,
  NoteNotFoundError,
} from './domain/notes.js';
export {
  type GroupService,
  GroupNotFoundError,
} from './domain/groups.js';
export {
  type TransactionService,
  type TransactionImportResult,
  type TransactionConfirmResult,
  type TransactionListStatus,
  TransactionNotFoundError,
  sanitizeMerchantName,
  merchantKey,
} from './domain/transactions.js';
export type {
  StatsService,
  StatBucket,
  TargetProgress,
  CompositionSlice,
  FieldBreakdownSlice,
} from './aggregations/stats.js';
export { CATEGORY_MULTIPLE_KEY } from './aggregations/stats.js';

// Aggregation primitives
export type { Bucket, BucketPeriod, PeriodWindow } from './aggregations/periods.js';
export {
  bucketStart,
  bucketEnd,
  bucketLabel,
} from './aggregations/periods.js';

// Backup
export type {
  BackupService,
  ImportOptions,
  ImportResult,
} from './backup/bundle.js';
export { manifestSchema, type Manifest } from './backup/manifest.js';

// Migrations
export type { MigrationRunner } from './migrations/runner.js';
export { LATEST_VERSION } from './schema/migrations/index.js';
