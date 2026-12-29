package core

import (
	"sort"
	"strings"
	"time"

	"github.com/chinmay28/countroster/server/internal/storage"
	"github.com/chinmay28/countroster/server/internal/timeutil"
)

// StatsService ports aggregations/stats.ts.
type StatsService struct {
	st    storage.Storage
	clock timeutil.Clock
}

func (s *StatsService) getTracker(trackerID string) (*Tracker, error) {
	rows, err := s.st.Query(`SELECT * FROM trackers WHERE id = ?`, trackerID)
	if err != nil || len(rows) == 0 {
		return nil, err
	}
	return trackerFromRow(rows[0]), nil
}

// Bucket sums entry values into period buckets spanning [start, end).
func (s *StatsService) Bucket(trackerID, start, end string, period BucketPeriod) ([]StatBucket, error) {
	tracker, err := s.getTracker(trackerID)
	if err != nil {
		return nil, err
	}
	window := windowOf(tracker)
	isSnapshot := tracker != nil && tracker.IsSnapshot == 1

	source, err := effectiveEntrySource(s.st, trackerID)
	if err != nil {
		return nil, err
	}
	// Compare by absolute instant (julianday), not lexically: occurred_at is
	// stored with the server's local offset while the range bounds may arrive
	// in a different offset.
	params := append(append([]any{}, source.params...), start, end)
	entries, err := s.st.Query(
		`SELECT occurred_at, value FROM `+source.sql+`
        WHERE julianday(occurred_at) >= julianday(?)
          AND julianday(occurred_at) < julianday(?)
        ORDER BY occurred_at ASC`, params...)
	if err != nil {
		return nil, err
	}

	// Pre-build the empty buckets spanning the range so gaps show as zeroes.
	startInstant, ok := timeutil.ParseInstant(start)
	if !ok {
		return nil, &ValidationError{Issues: []Issue{{Code: "invalid_string", Path: []any{"start"}, Message: "Invalid datetime"}}}
	}
	rangeEnd, ok := timeutil.ParseInstant(end)
	if !ok {
		return nil, &ValidationError{Issues: []Issue{{Code: "invalid_string", Path: []any{"end"}, Message: "Invalid datetime"}}}
	}

	buckets := []StatBucket{}
	index := map[string]int{}
	cursor := bucketStart(startInstant, period, window)
	for cursor.Before(rangeEnd) {
		bEnd := bucketEnd(cursor, period, window)
		label := bucketLabel(cursor, period)
		buckets = append(buckets, StatBucket{
			Start: timeutil.ToUTCISO(cursor),
			End:   timeutil.ToUTCISO(bEnd),
			Label: label,
		})
		index[label] = len(buckets) - 1
		cursor = bEnd
	}

	for _, e := range entries {
		occurred, ok := timeutil.ParseInstant(asString(e.Get("occurred_at")))
		if !ok {
			continue
		}
		label := bucketLabel(bucketStart(occurred, period, window), period)
		if i, hit := index[label]; hit {
			value := asFloat(e.Get("value"))
			// Snapshots are levels, not amounts: the bucket takes the latest
			// reading (entries arrive in occurred_at order) instead of a sum.
			if isSnapshot {
				buckets[i].Value = value
			} else {
				buckets[i].Value += value
			}
			if buckets[i].Count == 0 || value < buckets[i].Min {
				buckets[i].Min = value
			}
			if buckets[i].Count == 0 || value > buckets[i].Max {
				buckets[i].Max = value
			}
			buckets[i].Count++
		}
	}

	if isSnapshot {
		// A level persists between readings, so a bucket without one holds
		// the last known level instead of dropping to zero (count stays 0).
		// Seed from the latest reading before the range so the leading
		// buckets carry too; before the first-ever reading there is nothing
		// to carry.
		priorParams := append(append([]any{}, source.params...), start)
		prior, err := s.st.Query(
			`SELECT value FROM `+source.sql+`
          WHERE julianday(occurred_at) < julianday(?)
          ORDER BY julianday(occurred_at) DESC, id DESC LIMIT 1`, priorParams...)
		if err != nil {
			return nil, err
		}
		var carry *float64
		if len(prior) > 0 {
			v := asFloat(prior[0].Get("value"))
			carry = &v
		}
		for i := range buckets {
			if buckets[i].Count > 0 {
				v := buckets[i].Value
				carry = &v
			} else if carry != nil {
				buckets[i].Value = *carry
			}
		}
	}

	// An empty bucket has no spread of its own; pin it to whatever value the
	// bucket ended up with (zero, or a carried snapshot level) so that
	// `min ≤ value ≤ max` holds for every row.
	for i := range buckets {
		if buckets[i].Count == 0 {
			buckets[i].Min = buckets[i].Value
			buckets[i].Max = buckets[i].Value
		}
	}

	return buckets, nil
}

// StreakFor computes the consecutive-day logging streak: current run and
// longest ever. "Day" is the tracker's own day window — with a 7:00 AM day
// start, a 3:00 AM entry extends the previous day's run.
func (s *StatsService) StreakFor(trackerID string) (Streak, error) {
	tracker, err := s.getTracker(trackerID)
	if err != nil {
		return Streak{}, err
	}
	window := windowOf(tracker)

	source, err := effectiveEntrySource(s.st, trackerID)
	if err != nil {
		return Streak{}, err
	}
	// The logical day of an entry is its *local* wall clock (occurred_at's
	// first 19 chars, before the offset) shifted back by the day start — a
	// SQLite date() modifier, so the shift can cross a day or month boundary.
	// The modifier's placeholder precedes the source's in the statement.
	params := append([]any{minuteModifier(window.DayStartMinute)}, source.params...)
	rows, err := s.st.Query(
		`SELECT DISTINCT date(substr(occurred_at, 1, 19), ?) AS occurred_at
         FROM `+source.sql+`
        ORDER BY occurred_at ASC`, params...)
	if err != nil {
		return Streak{}, err
	}
	days := make([]string, len(rows))
	present := map[string]bool{}
	for i, r := range rows {
		days[i] = asString(r.Get("occurred_at"))
		present[days[i]] = true
	}
	if len(days) == 0 {
		return Streak{}, nil
	}

	// Longest run of consecutive calendar days.
	longest, run := 1, 1
	for i := 1; i < len(days); i++ {
		if addDays(days[i-1], 1) == days[i] {
			run++
		} else {
			run = 1
		}
		if run > longest {
			longest = run
		}
	}

	// Current run: walk back from today (or yesterday, if today isn't logged
	// yet) — "today" being the day window currently open. Shift the clock in
	// *its own* offset, exactly as the query above shifts each entry's stored
	// wall clock, so the comparison never depends on the host's zone.
	today := shiftBackDays(s.clock.NowISO(), window.DayStartMinute)
	anchor := ""
	if present[today] {
		anchor = today
	} else if present[addDays(today, -1)] {
		anchor = addDays(today, -1)
	}

	current := 0
	if anchor != "" {
		day := anchor
		for present[day] {
			current++
			day = addDays(day, -1)
		}
	}

	return Streak{Current: current, Longest: longest}, nil
}

// TargetProgressFor reports progress toward the tracker's target within its
// current reset period (or as of `at`).
func (s *StatsService) TargetProgressFor(trackerID, at string) (TargetProgress, error) {
	tracker, err := s.getTracker(trackerID)
	if err != nil {
		return TargetProgress{}, err
	}
	if tracker == nil {
		return TargetProgress{Target: nil, Current: 0, Ratio: nil}, nil
	}

	target := tracker.Target
	instantStr := at
	if instantStr == "" {
		instantStr = s.clock.NowISO()
	}
	instant, ok := timeutil.ParseInstant(instantStr)
	if !ok {
		return TargetProgress{}, &ValidationError{Issues: []Issue{{Code: "invalid_string", Path: []any{"at"}, Message: "Invalid datetime"}}}
	}

	source, err := effectiveEntrySource(s.st, trackerID)
	if err != nil {
		return TargetProgress{}, err
	}

	// A snapshot tracker's "current" is its most recent reading — there is no
	// window to sum over.
	if tracker.IsSnapshot == 1 {
		rows, err := s.st.Query(
			`SELECT value FROM `+source.sql+`
          ORDER BY occurred_at DESC, id DESC LIMIT 1`, source.params...)
		if err != nil {
			return TargetProgress{}, err
		}
		current := 0.0
		if len(rows) > 0 {
			current = asFloat(rows[0].Get("value"))
		}
		return TargetProgress{Target: target, Current: current, Ratio: ratioFor(target, current)}, nil
	}

	params := append([]any{}, source.params...)
	whereSQL := ""
	if tracker.ResetPeriod != "never" {
		period := resetToPeriod[tracker.ResetPeriod]
		// Instant-based bounds: the window edges are UTC ("Z") strings while
		// occurred_at carries a local offset, so lexical compare would
		// misplace entries near the window edges.
		whereSQL = " WHERE julianday(occurred_at) >= julianday(?)" +
			" AND julianday(occurred_at) < julianday(?)"
		window := windowOf(tracker)
		params = append(params,
			timeutil.ToUTCISO(bucketStart(instant, period, window)),
			timeutil.ToUTCISO(bucketEnd(instant, period, window)))
	}
	rows, err := s.st.Query(
		`SELECT SUM(value) AS total FROM `+source.sql+whereSQL, params...)
	if err != nil {
		return TargetProgress{}, err
	}
	current := 0.0
	if len(rows) > 0 && rows[0].Get("total") != nil {
		current = asFloat(rows[0].Get("total"))
	}
	return TargetProgress{Target: target, Current: current, Ratio: ratioFor(target, current)}, nil
}

// Composition reports how a derived tracker's total splits across its source
// operands, one slice per link in derivation order. Empty for an ordinary
// tracker.
func (s *StatsService) Composition(trackerID string, r TimeRange) ([]CompositionSlice, error) {
	tracker, err := s.getTracker(trackerID)
	if err != nil {
		return nil, err
	}
	if tracker != nil && tracker.IsSnapshot == 1 {
		return s.snapshotComposition(trackerID, r)
	}

	// One row per link: the source's identity plus its weighted entry sum.
	// LEFT JOIN keeps sources with no entries in range (a 0-total slice,
	// count 0), which is why the range filter lives in the ON clause — in a
	// WHERE it would drop those rows.
	on := []string{"e.tracker_id = l.source_id"}
	var params []any
	if r.Start != "" {
		on = append(on, "julianday(e.occurred_at) >= julianday(?)")
		params = append(params, r.Start)
	}
	if r.End != "" {
		on = append(on, "julianday(e.occurred_at) < julianday(?)")
		params = append(params, r.End)
	}
	params = append(params, trackerID)
	rows, err := s.st.Query(
		`SELECT l.source_id AS source_id,
              s.name AS name,
              s.color AS color,
              l.coefficient AS coefficient,
              COALESCE(l.coefficient * SUM(e.value), 0) AS total,
              COUNT(e.id) AS count
         FROM tracker_links l
         JOIN trackers s ON s.id = l.source_id
         LEFT JOIN entries e ON `+strings.Join(on, " AND ")+`
        WHERE l.tracker_id = ?
        GROUP BY l.id
        ORDER BY l.sort_order ASC, l.created_at ASC`, params...)
	if err != nil {
		return nil, err
	}
	return slicesFromRows(rows), nil
}

// snapshotComposition: levels don't sum over a range, so each slice is
// `coefficient × the source's latest reading` strictly before the range's
// end (as of now when unbounded). The range's start only scopes count.
func (s *StatsService) snapshotComposition(trackerID string, r TimeRange) ([]CompositionSlice, error) {
	levelWhere := []string{"e.tracker_id = l.source_id"}
	countWhere := []string{"e.tracker_id = l.source_id"}
	var params []any
	if r.End != "" {
		levelWhere = append(levelWhere, "julianday(e.occurred_at) < julianday(?)")
		params = append(params, r.End)
	}
	if r.Start != "" {
		countWhere = append(countWhere, "julianday(e.occurred_at) >= julianday(?)")
		params = append(params, r.Start)
	}
	if r.End != "" {
		countWhere = append(countWhere, "julianday(e.occurred_at) < julianday(?)")
		params = append(params, r.End)
	}
	params = append(params, trackerID)
	rows, err := s.st.Query(
		`SELECT l.source_id AS source_id,
              s.name AS name,
              s.color AS color,
              l.coefficient AS coefficient,
              COALESCE(l.coefficient * (
                SELECT e.value FROM entries e
                 WHERE `+strings.Join(levelWhere, " AND ")+`
                 ORDER BY julianday(e.occurred_at) DESC, e.id DESC LIMIT 1
              ), 0) AS total,
              (SELECT COUNT(*) FROM entries e
                WHERE `+strings.Join(countWhere, " AND ")+`) AS count
         FROM tracker_links l
         JOIN trackers s ON s.id = l.source_id
        WHERE l.tracker_id = ?
        ORDER BY l.sort_order ASC, l.created_at ASC`, params...)
	if err != nil {
		return nil, err
	}
	return slicesFromRows(rows), nil
}

// FieldBreakdown splits a tracker's total across the answers recorded for one
// of its custom fields — the milk tracker's millilitres by "bottle / formula /
// breast", or by whether the diaper was wet.
//
// Every option is reported even when nothing was logged against it, so a
// legend doesn't reshuffle as the range moves. Entries that left the field
// blank land in their own "Not set" bucket rather than being folded into an
// answer they never gave. A `number` field has no buckets to speak of and is
// rejected.
func (s *StatsService) FieldBreakdown(trackerID, fieldID string, r TimeRange) ([]FieldBreakdownSlice, error) {
	rows, err := s.st.Query(
		`SELECT id, kind FROM tracker_fields WHERE id = ? AND tracker_id = ?`,
		fieldID, trackerID)
	if err != nil {
		return nil, err
	}
	if len(rows) == 0 {
		return nil, &NotFoundError{Kind: "Tracker field", ID: fieldID}
	}
	kind := asString(rows[0].Get("kind"))
	if kind == "number" {
		return nil, &ValidationError{Issues: []Issue{{
			Code:    "invalid_enum_value",
			Path:    []any{"field_id"},
			Message: "A number field has no distinct answers to break down; chart it instead.",
		}}}
	}

	// LEFT JOIN so entries with no answer survive into the "Not set" group;
	// julianday compares instants, since occurred_at carries a local offset.
	where := []string{"e.tracker_id = ?"}
	params := []any{fieldID, trackerID}
	if r.Start != "" {
		where = append(where, "julianday(e.occurred_at) >= julianday(?)")
		params = append(params, r.Start)
	}
	if r.End != "" {
		where = append(where, "julianday(e.occurred_at) < julianday(?)")
		params = append(params, r.End)
	}
	agg, err := s.st.Query(
		`SELECT v.option_id AS option_id,
            v.number_value AS number_value,
            v.text_value AS text_value,
            COALESCE(SUM(e.value), 0) AS total,
            COUNT(e.id) AS count
       FROM entries e
       LEFT JOIN entry_field_values v
         ON v.entry_id = e.id AND v.field_id = ?
      WHERE `+strings.Join(where, " AND ")+`
      GROUP BY v.option_id, v.number_value, v.text_value`, params...)
	if err != nil {
		return nil, err
	}

	type bucket struct {
		total float64
		count int
	}
	byKey := map[string]bucket{}
	unset := bucket{}
	for _, row := range agg {
		b := bucket{total: asFloat(row.Get("total")), count: asInt(row.Get("count"))}
		var key string
		switch {
		case row.Get("option_id") != nil:
			key = asString(row.Get("option_id"))
		case row.Get("number_value") != nil:
			key = jsFlagKey(asFloat(row.Get("number_value")))
		case row.Get("text_value") != nil:
			key = asString(row.Get("text_value"))
		default:
			unset.total += b.total
			unset.count += b.count
			continue
		}
		prev := byKey[key]
		byKey[key] = bucket{total: prev.total + b.total, count: prev.count + b.count}
	}

	out := []FieldBreakdownSlice{}
	appendSlice := func(key, label string, color *string) {
		b := byKey[key]
		out = append(out, FieldBreakdownSlice{
			FieldID: fieldID, Key: key, Label: label, Color: color,
			Total: b.total, Count: b.count,
		})
		delete(byKey, key)
	}

	switch kind {
	case "choice":
		optionRows, err := s.st.Query(
			`SELECT id, label, color FROM tracker_field_options WHERE field_id = ?
        ORDER BY sort_order ASC, id ASC`, fieldID)
		if err != nil {
			return nil, err
		}
		for _, o := range optionRows {
			appendSlice(asString(o.Get("id")), asString(o.Get("label")), asNullString(o.Get("color")))
		}
	case "flag":
		appendSlice("1", "Yes", nil)
		appendSlice("0", "No", nil)
	case "text":
		// Free text has no declared set of answers, so the data is the legend:
		// biggest contributor first, ties broken alphabetically for stability.
		keys := make([]string, 0, len(byKey))
		for k := range byKey {
			keys = append(keys, k)
		}
		sort.Slice(keys, func(i, j int) bool {
			if byKey[keys[i]].total != byKey[keys[j]].total {
				return byKey[keys[i]].total > byKey[keys[j]].total
			}
			return keys[i] < keys[j]
		})
		for _, k := range keys {
			appendSlice(k, k, nil)
		}
	}

	if unset.count > 0 {
		out = append(out, FieldBreakdownSlice{
			FieldID: fieldID, Key: "", Label: "Not set", Color: nil,
			Total: unset.total, Count: unset.count,
		})
	}
	return out, nil
}

// CategoryBreakdown splits a tracker's total across its Yes/No fields read as
// categories — a cashback tracker's dollars by which card earned them. It is
// the part-to-whole view FieldBreakdown can't give for flags: that one answers
// "how much had this flag set", one field at a time, while this one puts every
// flag in the same whole.
//
// The buckets partition the entries, so the totals add up to the tracker's
// own: an entry belongs to the one flag it answered Yes, to "Multiple" when it
// answered Yes to several (crediting it to each would count it twice), and to
// "Uncategorized" when it answered Yes to none — which is where an entry lands
// by default, since no field is ever mandatory. An explicit No is not a
// category.
//
// Every flag field is reported, in field order, even at zero, so a legend
// doesn't reshuffle as the range moves; "Multiple" and "Uncategorized" appear
// only when something landed in them. A tracker with no flag fields has no
// categories, and the result is empty.
//
// A derived tracker has no fields of its own; its categories are its sources'
// flag fields matched by name — see derivedCategoryBreakdown.
func (s *StatsService) CategoryBreakdown(trackerID string, r TimeRange) ([]FieldBreakdownSlice, error) {
	trackers, err := s.st.Query(
		`SELECT is_derived, is_snapshot FROM trackers WHERE id = ?`, trackerID)
	if err != nil {
		return nil, err
	}
	if len(trackers) == 0 {
		return nil, &NotFoundError{Kind: "Tracker", ID: trackerID}
	}
	if asInt(trackers[0].Get("is_derived")) == 1 {
		return s.derivedCategoryBreakdown(
			trackerID, asInt(trackers[0].Get("is_snapshot")) == 1, r)
	}
	flags, err := s.st.Query(
		`SELECT id, name FROM tracker_fields WHERE tracker_id = ? AND kind = 'flag'
      ORDER BY sort_order ASC, id ASC`, trackerID)
	if err != nil {
		return nil, err
	}
	out := []FieldBreakdownSlice{}
	if len(flags) == 0 {
		return out, nil
	}

	// julianday compares instants, since occurred_at carries a local offset.
	where := []string{"e.tracker_id = ?"}
	params := []any{trackerID, trackerID}
	if r.Start != "" {
		where = append(where, "julianday(e.occurred_at) >= julianday(?)")
		params = append(params, r.Start)
	}
	if r.End != "" {
		where = append(where, "julianday(e.occurred_at) < julianday(?)")
		params = append(params, r.End)
	}
	// One row per entry that said Yes to anything, carrying how many flags it
	// said Yes to; the LEFT JOIN keeps the entries that said Yes to none.
	agg, err := s.st.Query(
		`SELECT CASE WHEN y.n IS NULL THEN ''
                 WHEN y.n > 1 THEN ?
                 ELSE y.field_id END AS bucket,
            COALESCE(SUM(e.value), 0) AS total,
            COUNT(e.id) AS count
       FROM entries e
       LEFT JOIN (SELECT v.entry_id AS entry_id,
                         COUNT(*) AS n,
                         MIN(v.field_id) AS field_id
                    FROM entry_field_values v
                    JOIN tracker_fields f ON f.id = v.field_id
                   WHERE f.tracker_id = ? AND f.kind = 'flag'
                     AND v.number_value <> 0
                   GROUP BY v.entry_id) y
         ON y.entry_id = e.id
      WHERE `+strings.Join(where, " AND ")+`
      GROUP BY bucket`, append([]any{CategoryMultipleKey}, params...)...)
	if err != nil {
		return nil, err
	}

	type bucket struct {
		total float64
		count int
	}
	byKey := map[string]bucket{}
	for _, row := range agg {
		byKey[asString(row.Get("bucket"))] = bucket{
			total: asFloat(row.Get("total")), count: asInt(row.Get("count")),
		}
	}

	for _, f := range flags {
		id := asString(f.Get("id"))
		b := byKey[id]
		out = append(out, FieldBreakdownSlice{
			FieldID: id, Key: id, Label: asString(f.Get("name")),
			Total: b.total, Count: b.count,
		})
	}
	if b := byKey[CategoryMultipleKey]; b.count > 0 {
		out = append(out, FieldBreakdownSlice{
			Key: CategoryMultipleKey, Label: "Multiple", Total: b.total, Count: b.count,
		})
	}
	if b := byKey[""]; b.count > 0 {
		out = append(out, FieldBreakdownSlice{
			Key: "", Label: "Uncategorized", Total: b.total, Count: b.count,
		})
	}
	return out, nil
}

// jsFlagKey renders a flag's stored 0/1 as the string key the wire uses.
func jsFlagKey(n float64) string {
	if n != 0 {
		return "1"
	}
	return "0"
}

func slicesFromRows(rows []storage.Row) []CompositionSlice {
	out := make([]CompositionSlice, len(rows))
	for i, r := range rows {
		out[i] = CompositionSlice{
			SourceID:    asString(r.Get("source_id")),
			Name:        asString(r.Get("name")),
			Color:       asString(r.Get("color")),
			Coefficient: asFloat(r.Get("coefficient")),
			Total:       asFloat(r.Get("total")),
			Count:       asInt(r.Get("count")),
		}
	}
	return out
}

// ratioFor clamps current/target to [0, 1]; nil when there is no usable
// target.
func ratioFor(target *float64, current float64) *float64 {
	if target == nil || *target == 0 {
		return nil
	}
	r := current / *target
	if r < 0 {
		r = 0
	}
	if r > 1 {
		r = 1
	}
	return &r
}

var resetToPeriod = map[string]BucketPeriod{
	"daily":   PeriodDay,
	"weekly":  PeriodWeek,
	"monthly": PeriodMonth,
	"yearly":  PeriodYear,
}

// minuteModifier renders a SQLite datetime modifier that steps back n
// minutes, e.g. "-420 minutes".
func minuteModifier(n int) string {
	return "-" + itoa(n) + " minutes"
}

// shiftBackDays returns the YYYY-MM-DD an ISO timestamp falls on once its own
// wall clock is stepped back `minutes` — the Go twin of the SQL
// `date(substr(occurred_at, 1, 19), '-N minutes')` above.
func shiftBackDays(iso string, minutes int) string {
	t, ok := timeutil.ParseInstant(iso)
	if !ok {
		return iso[:min(len(iso), 10)]
	}
	// Add preserves the parsed offset, so Format reads the shifted wall clock.
	return t.Add(-time.Duration(minutes) * time.Minute).Format("2006-01-02")
}

// addDays adds delta days to a YYYY-MM-DD string, returning YYYY-MM-DD.
func addDays(day string, delta int) string {
	t, err := time.Parse("2006-01-02", day)
	if err != nil {
		return day
	}
	return t.AddDate(0, 0, delta).Format("2006-01-02")
}
