package core

import "testing"

// wantSlice is one expected category slice, compared field by field.
type wantSlice struct {
	fieldID, key, label string
	total               float64
	count               int
}

func assertSlices(t *testing.T, got []FieldBreakdownSlice, want []wantSlice) {
	t.Helper()
	if len(got) != len(want) {
		t.Fatalf("got %d slices, want %d: %+v", len(got), len(want), got)
	}
	for i, w := range want {
		g := got[i]
		if g.FieldID != w.fieldID || g.Key != w.key || g.Label != w.label ||
			g.Total != w.total || g.Count != w.count || g.Color != nil {
			t.Errorf("slice %d = %+v, want %+v", i, g, w)
		}
	}
}

// flagFields gives a tracker one flag field per name, returning them in order.
func flagFields(t *testing.T, a *testApp, trackerID string, names ...string) []*TrackerField {
	t.Helper()
	inputs := make([]any, len(names))
	for i, n := range names {
		inputs[i] = obj("name", n, "kind", "flag")
	}
	return mustSetFields(t, a, trackerID, inputs)
}

func TestDerivedCategoriesBucketOf(t *testing.T) {
	cats := derivedCategories{byField: map[string]int{"a1": 0, "b1": 0, "a2": 1}}
	cases := []struct {
		ids  string
		want int
	}{
		{"", bucketUncategorized},
		{"a1", 0},
		{"a2", 1},
		// Two fields of one category are still that one category.
		{"a1,b1", 0},
		{"a1,a2", bucketMultiple},
		{"a2,b1", bucketMultiple},
		// A flag that is nobody's category doesn't count toward anything.
		{"zz", bucketUncategorized},
		{"zz,a2", 1},
	}
	for _, c := range cases {
		if got := cats.bucketOf(c.ids); got != c.want {
			t.Errorf("bucketOf(%q) = %d, want %d", c.ids, got, c.want)
		}
	}
}

func TestCategoryBreakdownDerivedMergesFlagsByName(t *testing.T) {
	a := newTestApp(t)
	amex := mustCreate(t, a, obj("name", "Amex", "kind", "number"))
	bofa := mustCreate(t, a, obj("name", "BofA", "kind", "number"))
	af := flagFields(t, a, amex.ID, "Groceries", "Gas")
	// Same categories under different spelling and order, plus one of its own.
	bf := flagFields(t, a, bofa.ID, "Travel", " gas", "GROCERIES")

	mustLog(t, a, amex.ID, obj("value", 100, "fields", obj(af[0].ID, true)))
	mustLog(t, a, amex.ID, obj("value", 10, "fields", obj(af[1].ID, true)))
	mustLog(t, a, amex.ID, obj("value", 5, "fields", obj(af[0].ID, true, af[1].ID, true)))
	mustLog(t, a, amex.ID, obj("value", 3, "fields", obj(af[0].ID, false))) // an explicit No
	mustLog(t, a, bofa.ID, obj("value", 40, "fields", obj(bf[2].ID, true)))
	mustLog(t, a, bofa.ID, obj("value", 7, "fields", obj(bf[0].ID, true)))
	mustLog(t, a, bofa.ID, obj("value", 2))

	total := mustCreate(t, a, obj("name", "Spending", "kind", "number",
		"links", []any{
			obj("source_id", amex.ID, "coefficient", 1),
			obj("source_id", bofa.ID, "coefficient", 2),
		}))

	slices, err := a.Stats.CategoryBreakdown(total.ID, TimeRange{})
	if err != nil {
		t.Fatal(err)
	}
	// Categories in the order the sources introduce them, keyed and labelled
	// by the first field carrying the name; BofA's entries count double.
	assertSlices(t, slices, []wantSlice{
		{af[0].ID, af[0].ID, "Groceries", 180, 2},
		{af[1].ID, af[1].ID, "Gas", 10, 1},
		{bf[0].ID, bf[0].ID, "Travel", 14, 1},
		{"", CategoryMultipleKey, "Multiple", 5, 1},
		{"", "", "Uncategorized", 7, 2},
	})

	// The buckets partition the source entries, so they add up to the
	// derived tracker's own total.
	sum := 0.0
	for _, s := range slices {
		sum += s.Total
	}
	entries, err := a.Entries.ForTracker(total.ID, TimeRange{})
	if err != nil {
		t.Fatal(err)
	}
	derived := 0.0
	for _, e := range entries {
		derived += e.Value
	}
	if sum != derived || sum != 216 {
		t.Errorf("slices sum to %v, derived total is %v, want 216", sum, derived)
	}
}

func TestCategoryBreakdownDerivedRangeAndEdges(t *testing.T) {
	a := newTestApp(t)
	src := mustCreate(t, a, obj("name", "Card", "kind", "number"))
	f := flagFields(t, a, src.ID, "Groceries", "Gas")
	mustLog(t, a, src.ID, obj("value", 100,
		"occurred_at", "2026-05-24T09:00:00.000-07:00", "fields", obj(f[0].ID, true)))
	mustLog(t, a, src.ID, obj("value", 40,
		"occurred_at", "2026-05-25T09:00:00.000-07:00", "fields", obj(f[1].ID, true)))
	// A source with no flags at all contributes only uncategorized entries.
	plain := mustCreate(t, a, obj("name", "Cash", "kind", "number"))
	mustLog(t, a, plain.ID, obj("value", 8, "occurred_at", "2026-05-25T10:00:00.000-07:00"))

	derived := mustCreate(t, a, obj("name", "All", "kind", "number",
		"links", []any{
			obj("source_id", src.ID, "coefficient", 1),
			obj("source_id", plain.ID, "coefficient", 1),
		}))

	slices, err := a.Stats.CategoryBreakdown(derived.ID, TimeRange{
		Start: "2026-05-25T00:00:00.000-07:00",
		End:   "2026-05-26T00:00:00.000-07:00",
	})
	if err != nil {
		t.Fatal(err)
	}
	// Every category holds its place even at zero.
	assertSlices(t, slices, []wantSlice{
		{f[0].ID, f[0].ID, "Groceries", 0, 0},
		{f[1].ID, f[1].ID, "Gas", 40, 1},
		{"", "", "Uncategorized", 8, 1},
	})

	// Sources without flags: nothing to split by.
	bare := mustCreate(t, a, obj("name", "Bare", "kind", "number",
		"links", []any{obj("source_id", plain.ID, "coefficient", 1)}))
	none, err := a.Stats.CategoryBreakdown(bare.ID, TimeRange{})
	if err != nil {
		t.Fatal(err)
	}
	if none == nil || len(none) != 0 {
		t.Errorf("expected an empty breakdown, got %+v", none)
	}
}

func TestCategoryBreakdownDerivedSnapshotIsEmpty(t *testing.T) {
	a := newTestApp(t)
	acct := mustCreate(t, a, obj("name", "Checking", "kind", "number", "is_snapshot", 1))
	f := flagFields(t, a, acct.ID, "Reconciled", "Estimated")
	mustLog(t, a, acct.ID, obj("value", 500, "fields", obj(f[0].ID, true)))
	worth := mustCreate(t, a, obj("name", "Net worth", "kind", "number", "is_snapshot", 1,
		"links", []any{obj("source_id", acct.ID, "coefficient", 1)}))

	// Levels don't sum across readings, so there is no whole to partition.
	slices, err := a.Stats.CategoryBreakdown(worth.ID, TimeRange{})
	if err != nil {
		t.Fatal(err)
	}
	if slices == nil || len(slices) != 0 {
		t.Errorf("expected an empty breakdown, got %+v", slices)
	}
}
