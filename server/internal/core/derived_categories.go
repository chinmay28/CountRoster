package core

import (
	"strings"

	"github.com/chinmay28/countroster/server/internal/storage"
)

// derivedCategories is the category set of a derived tracker. A derived
// tracker defines no fields of its own, so its categories are its sources'
// Yes/No fields, matched by name: "Groceries" on one card's tracker and
// "groceries" on another's are the same category of their combined total.
type derivedCategories struct {
	// slices holds one zero-total slice per category, in the order the
	// categories are first met walking the sources in derivation order. A
	// category's key is the id of the first field that carries its name —
	// stable for as long as that field exists.
	slices []FieldBreakdownSlice
	// byField maps every source flag field to its category's index in slices.
	byField map[string]int
}

// categoryNameKey is what two field names must share to be one category:
// case and surrounding space don't tell categories apart.
func categoryNameKey(name string) string {
	return strings.ToLower(strings.TrimSpace(name))
}

// loadDerivedCategories reads the flag fields of a derived tracker's sources
// and merges the ones that share a name.
func loadDerivedCategories(st storage.Storage, trackerID string) (derivedCategories, error) {
	rows, err := st.Query(
		`SELECT f.id AS id, f.name AS name
       FROM tracker_links l
       JOIN tracker_fields f ON f.tracker_id = l.source_id
      WHERE l.tracker_id = ? AND f.kind = 'flag'
      ORDER BY l.sort_order ASC, l.created_at ASC, f.sort_order ASC, f.id ASC`,
		trackerID)
	if err != nil {
		return derivedCategories{}, err
	}
	cats := derivedCategories{slices: []FieldBreakdownSlice{}, byField: map[string]int{}}
	byName := map[string]int{}
	for _, r := range rows {
		id, name := asString(r.Get("id")), asString(r.Get("name"))
		i, seen := byName[categoryNameKey(name)]
		if !seen {
			i = len(cats.slices)
			byName[categoryNameKey(name)] = i
			cats.slices = append(cats.slices, FieldBreakdownSlice{FieldID: id, Key: id, Label: name})
		}
		cats.byField[id] = i
	}
	return cats, nil
}

// bucketOf places an entry by the flag fields it answered Yes to, given as
// the comma-joined ids the aggregation query reports: the index of its one
// category, or one of the two sentinels below.
func (c derivedCategories) bucketOf(yesFieldIDs string) int {
	bucket := bucketUncategorized
	for _, id := range strings.Split(yesFieldIDs, ",") {
		i, ok := c.byField[id]
		if !ok {
			continue
		}
		if bucket != bucketUncategorized && bucket != i {
			return bucketMultiple
		}
		bucket = i
	}
	return bucket
}

const (
	bucketUncategorized = -1
	bucketMultiple      = -2
)

// derivedCategoryBreakdown is CategoryBreakdown for a derived tracker: its
// total — every source entry, weighted by its link's coefficient — split
// across the categories its sources share by name.
//
// The contract is CategoryBreakdown's. The buckets partition the source
// entries, so they add up to the derived total; every category is reported
// even at zero; an entry that said Yes to several *different* categories is
// "Multiple", and one that said Yes to none — including every entry of a
// source that doesn't define the category at all — is "Uncategorized".
//
// A derived snapshot tracker combines levels, which don't sum across entries,
// so there is nothing to partition and the result is empty.
func (s *StatsService) derivedCategoryBreakdown(trackerID string, isSnapshot bool, r TimeRange) ([]FieldBreakdownSlice, error) {
	if isSnapshot {
		return []FieldBreakdownSlice{}, nil
	}
	cats, err := loadDerivedCategories(s.st, trackerID)
	if err != nil {
		return nil, err
	}
	out := cats.slices
	if len(out) == 0 {
		return out, nil
	}

	// julianday compares instants, since occurred_at carries a local offset.
	where := []string{"l.tracker_id = ?"}
	params := []any{trackerID}
	if r.Start != "" {
		where = append(where, "julianday(e.occurred_at) >= julianday(?)")
		params = append(params, r.Start)
	}
	if r.End != "" {
		where = append(where, "julianday(e.occurred_at) < julianday(?)")
		params = append(params, r.End)
	}
	// Entries are grouped by the exact set of flags they said Yes to — a
	// handful of rows however many entries there are — and the sets are folded
	// into categories here, where the name matching lives. The LEFT JOIN keeps
	// the entries that said Yes to none.
	agg, err := s.st.Query(
		`SELECT COALESCE(y.field_ids, '') AS field_ids,
            COALESCE(SUM(e.value * l.coefficient), 0) AS total,
            COUNT(e.id) AS count
       FROM tracker_links l
       JOIN entries e ON e.tracker_id = l.source_id
       LEFT JOIN (SELECT v.entry_id AS entry_id,
                         group_concat(v.field_id) AS field_ids
                    FROM entry_field_values v
                    JOIN tracker_fields f ON f.id = v.field_id
                   WHERE f.kind = 'flag' AND v.number_value <> 0
                   GROUP BY v.entry_id) y
         ON y.entry_id = e.id
      WHERE `+strings.Join(where, " AND ")+`
      GROUP BY field_ids`, params...)
	if err != nil {
		return nil, err
	}

	var multiple, none FieldBreakdownSlice
	for _, row := range agg {
		total, count := asFloat(row.Get("total")), asInt(row.Get("count"))
		target := &none
		switch i := cats.bucketOf(asString(row.Get("field_ids"))); i {
		case bucketUncategorized:
		case bucketMultiple:
			target = &multiple
		default:
			target = &out[i]
		}
		target.Total += total
		target.Count += count
	}
	if multiple.Count > 0 {
		multiple.Key, multiple.Label = CategoryMultipleKey, "Multiple"
		out = append(out, multiple)
	}
	if none.Count > 0 {
		none.Label = "Uncategorized"
		out = append(out, none)
	}
	return out, nil
}
